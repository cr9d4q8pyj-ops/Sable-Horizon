package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitTelemetry;
import com.vicoleagues.sablehorizon.compat.RailClutch;
import com.vicoleagues.sablehorizon.compat.RailControl;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.RailProfile;
import com.vicoleagues.sablehorizon.navigation.RailSchedule;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;
import static com.vicoleagues.sablehorizon.compat.RailClutch.brake;

/** Server-side, per cockpit. Persist the consist and chosen axles, never an active driver or throttle. */
final class RailDrive extends RailControl {
    private static final int[] RPM = {0, 6, 10, 14};
    // Keep only weak references to the last live outputs. Even a broken coupler or removed
    // bogey must not strand a running motor on an unreachable member of the previous train.
    private record Output(WeakReference<PhysicsBogeyBlockEntity> wheel, WeakReference<CreativeMotorBlockEntity> motor) {}
    private final Map<BlockPos, Output> outputs = new LinkedHashMap<>();
    private BlockPos source;
    private long nextSurvey;
    private UUID driver;
    private WeakReference<AbstractContainerMenu> console;
    private final RailJunctions turns = new RailJunctions();
    private final RailService service = new RailService(turns);
    private int notch;
    private double ramp;
    private int commanded;
    private long rampTick=Long.MIN_VALUE;
    RailProfile profile(){return RailProfile.read(group.getCompound("SpeedProfile"));}
    double cruise(){return Math.min(profile().cruiseSpeed(),RailPower.top());}
    double segment(CompoundTag leg){return Math.min(profile().legSpeed(leg),RailPower.top());}
    private double legSpeed(){
        var service=group.getCompound(RailService.KEY);
        return segment(RailSchedule.rows(service).getCompound(service.getInt("Next")));
    }
    private long lastTick = Long.MIN_VALUE;
    private String status = "";
    private int missingPower;
    private boolean warned;

    private void halt() {
        if (group.hasUUID("Link")) {
            var link = group.getUUID("Link");
            for (var output : outputs.values()) {
                RailPower.set(output.motor.get(), link, 0);
                var b = output.wheel.get();
                if (b != null && !b.isRemoved() && ours(b))
                    signal(b, 0, source, brake(Math.abs(b.getMovementSpeed())));
            }
        }
        outputs.clear();
        nextSurvey = 0;
    }

    @Override public void reset() {
        halt();
        service.pause();
        turns.cancel();
        driver = null;
        console = null;
        notch = missingPower = commanded = 0;
        ramp=0;rampTick=Long.MIN_VALUE;
        status = "";
        lastTick = Long.MIN_VALUE;
    }
    @Override protected void restored() { service.clear(); }

    private static String address(BlockEntity entity) {
        var body = NavigationAccess.subAt((ServerLevel)entity.getLevel(), entity.getBlockPos());
        if (body == null) throw fault("connection");
        return RailConsist.key(body, entity.getBlockPos());
    }
    private static boolean matches(CompoundTag data, String key, UUID id) {
        return data.hasUUID(key) && data.getUUID(key).equals(id);
    }
    private boolean ours(BlockEntity b) {
        return group.hasUUID("Link") && matches(b.getPersistentData(), RailClutch.LINK, group.getUUID("Link"));
    }
    @Override public boolean selected(BlockEntity b) {
        return ours(b) && group.getCompound("Selection").contains(address(b));
    }
    boolean recoverable(){return !bound() && !dormant.isEmpty();}
    boolean activeGroup(){return bound() && !group.getBoolean("Standby");}
    String revision(){
        return (group.hasUUID("LayoutId")?group.getUUID("LayoutId").toString():group.getString("Standby"))
                +"/"+(group.hasUUID("Link")?group.getUUID("Link"):"-")
                +"/"+(group.getCompound(RailService.KEY).hasUUID("Revision")?group.getCompound(RailService.KEY).getUUID("Revision"):"-");
    }
    private boolean same(Train train) {
        if (!bound() || !group.getCompound("Layout").equals(train.signature())) return false;
        int count = 0;
        for (var b : train.bogeys().values()) {
            if (selected(b)) count++;
            else if (b.getPersistentData().hasUUID(RailClutch.LINK)) return false;
        }
        return count > 0 && count == group.getCompound("Selection").size();
    }

    private static void canEdit(ServerPlayer player, Train train) {
        if (!player.getAbilities().mayBuild || player.isSpectator() || !player.isAlive()
                || !NavigationAccess.inReach(player, train.root().getLevel(), train.cab().getBlockPos()))
            throw fault("owner");
        checkOwners(player,train);
    }
    private static void checkOwners(ServerPlayer player,Train train) {
        var data = NavigationData.get(train.root().getLevel());
        for (var b : train.bogeys().values()) {
            var body = NavigationAccess.subAt(train.root().getLevel(), b.getBlockPos());
            if (body == null) throw fault("connection");
            var binding = data.bindings.get(body.getUniqueId());
            if (binding != null) throw fault("bound_route");
            var tag = b.getPersistentData();
            if (tag.hasUUID(RailClutch.OWNER) && !matches(tag, RailClutch.OWNER, player.getUUID())
                    && !player.hasPermissions(2)) throw fault("owner");
        }
    }

    @Override public int apply(ServerPlayer player, Train train, Set<BlockPos> positions, boolean replace) {
        var actual=inspect(train.cab());
        if(!actual.signature().equals(train.signature()) || !actual.bogeys().equals(train.bogeys()))throw fault("changed");
        return assign(player,actual,positions,replace,null);
    }

    private int assign(ServerPlayer player,Train train,Set<BlockPos> positions,boolean replace,RailConsist.Layout takeover) {
        canEdit(player, train);
        if (!editable(player) || RailConsist.drive(train.cab())!=this) throw fault("owner");
        if (notch != 0 || speed(train) > .05) throw fault("moving");
        if (service.automatic() || service.recording() || driver!=null || turns.crossing())throw fault("cab_busy");
        if (train.bogeys().isEmpty()) throw fault("empty");
        if (bound() && !same(train) && !replace && !positions.isEmpty()) throw fault("changed");
        if (!train.bogeys().keySet().containsAll(positions)) throw fault("changed");
        var owner = group.hasUUID("Owner") ? group.getUUID("Owner") : player.getUUID();
        var id = group.hasUUID("Link") ? group.getUUID("Link") : UUID.randomUUID();
        var selected = new CompoundTag();
        for (var pos : positions) {
            var b = (PhysicsBogeyBlockEntity) train.bogeys().get(pos);
            if (!b.getOptions().enabled || b.hasNavigator()) throw fault("disabled");
            selected.putBoolean(address(b), true);
        }
        // Releasing a clutch on a running external shaft would immediately restore traction.
        for (var b : train.bogeys().values()) {
            if (!positions.contains(b.getBlockPos()) && b.getPersistentData().hasUUID(RailClutch.LINK)
                    && Math.abs(((PhysicsBogeyBlockEntity)b).getSpeed()) > .001) throw fault("live_shaft");
        }
        // Keep the route, recorded turns and per-leg choices independent of traction.
        var kept=group.getCompound(RailService.KEY).copy();
        var profile=group.getCompound("SpeedProfile").copy();
        var designation=group.getString("ServiceName");
        if(!bound() && !dormant.isEmpty() && (matches(dormant,"Owner",player.getUUID()) || player.hasPermissions(2))){
            kept=dormant.getCompound(RailService.KEY).copy();
            profile=dormant.getCompound("SpeedProfile").copy();
            designation=dormant.getString("ServiceName");
        }
        if(takeover!=null){
            RailDrive donor=null;
            String donorName="";
            int active=0;
            for(var cab:takeover.cabs()){
                var d=RailConsist.drive(cab);
                if(!d.editable(player))throw fault("owner");
                if(d.driver!=null || d.service.automatic() || d.service.recording() || d.turns.crossing()
                        || d.notch!=0 || ((com.vicoleagues.sablehorizon.cockpit.CockpitControl)cab).piloted())throw fault("cab_busy");
                if(d.activeGroup()){
                    donor=d;active++;
                    donorName=d.serviceName(com.vicoleagues.sablehorizon.navigation.NavigationService.vehicleName(takeover.from(cab).root()));
                }
            }
            if(active>1 && !activeGroup()) throw fault("choose_cab");
            // If two scheduled engines join, each keeps its own timetable. For an
            // empty rear cab, move the sole service rather than cloning it.
            boolean transfer=active==1 && donor!=this && kept.isEmpty();
            if(transfer) {
                kept=donor.group.getCompound(RailService.KEY).copy();
                designation=donorName;
                profile=donor.group.getCompound("SpeedProfile").copy();
                if(donor.group.hasUUID("Owner"))owner=donor.group.getUUID("Owner");
            }
            for(var cab:takeover.cabs()){
                var other=RailConsist.drive(cab);
                if(other==this || !other.activeGroup())continue;
                other.reset();
                other.service.clear();
                RailStop.invalidate(cab);
                if(transfer)other.group=new CompoundTag();
                else {
                    other.group.putBoolean("Standby",true);
                    other.group.remove("Selection");
                    other.group.remove("Link");
                    other.group.remove("Layout");
                    other.group.putUUID("LayoutId",UUID.randomUUID());
                }
                cab.setChanged();
            }
        }
        // All validation precedes the first edit. A new layout must be explicitly confirmed.
        RailStop.leave(train);
        service.clear();
        reset();
        for (var b : train.bogeys().values()) {
            var wheel = (PhysicsBogeyBlockEntity)b;
            var tag = b.getPersistentData();
            if (tag.hasUUID(RailClutch.LINK) && (ours(b) || replace)) {
                var prior = tag.getUUID(RailClutch.LINK);
                var motor = RailPower.motor(wheel);
                RailPower.set(motor, prior, 0);
                RailPower.forget(motor, prior);
            }
            if (positions.contains(b.getBlockPos())) {
                RailPower.select(wheel, id);
                tag.putUUID(RailClutch.LINK, id);
                tag.putUUID(RailClutch.OWNER, owner);
                signal(wheel, 0, train.cab().getBlockPos(), 15);
            } else if (ours(b) || replace && tag.hasUUID(RailClutch.LINK)) {
                tag.remove(RailClutch.LINK);
                tag.remove(RailClutch.OWNER);
                wheel.removeRemoteController(train.cab().getBlockPos());
            }
            b.setChanged();
        }
        group = new CompoundTag();
        dormant=new CompoundTag();
        if(selected.isEmpty() && (!kept.isEmpty() || !profile.isEmpty())) {
            dormant.putUUID("Owner",owner);
            if(!designation.isBlank())dormant.putString("ServiceName",designation);
            if(!kept.isEmpty())dormant.put(RailService.KEY,kept);
            if(!profile.isEmpty())dormant.put("SpeedProfile",profile);
        }
        if (!selected.isEmpty()) {
            group.putInt("Version", 1);
            group.putUUID("Owner", owner);
            group.putUUID("Link", id);
            group.put("Layout", train.signature().copy());
            group.put("Selection", selected);
            if(!designation.isBlank())group.putString("ServiceName",designation);
            group.putUUID("LayoutId",UUID.randomUUID());
            if(!kept.isEmpty()){
                group.put(RailService.KEY,kept);
                RailService.changed(train,kept);
            }
            if(!profile.isEmpty())group.put("SpeedProfile",profile);
        }
        status="";
        train.cab().setChanged();
        return selected.size();
    }

    @Override public void configure(ServerPlayer p,BlockEntity cab,String token,int action,int argument){
        if(!editable(p) || !p.getAbilities().mayBuild || p.isSpectator() || !p.isAlive()
                || !NavigationAccess.inReach(p,p.serverLevel(),cab.getBlockPos()) || cab.getLevel()!=p.serverLevel()
                || RailConsist.drive(cab)!=this)throw fault("owner");
        var sub=NavigationAccess.subAt(p.serverLevel(),cab.getBlockPos());
        if(sub==null)throw fault("assemble");
        var layout=RailConsist.discover(sub);
        if(!layout.revision().equals(token))throw fault("stale");
        var train=layout.from(cab);
        if(action==2 || action==3) {
            editService(p,cab);
            if(!stopped(train))throw fault("pause_first");
            if(action==3 && argument!=0)throw fault("input");
            if(action==2)group.put("SpeedProfile",RailProfile.unpack(argument).save());
            else group.remove("SpeedProfile");
            group.putUUID("LayoutId",UUID.randomUUID());
            service.policyChanged();
            cab.setChanged();
            nextSurvey=0;
            return;
        }
        if(action==4) {
            editService(p,cab);
            if(!stopped(train))throw fault("pause_first");
            var cars=order(train);
            if(argument<0 || argument>=cars.size())throw fault("input");
            var body=cars.get(argument);
            var linked=new java.util.LinkedHashSet<BlockPos>();
            var hit=new java.util.LinkedHashSet<BlockPos>();
            for(var b:train.bogeys().values()){
                if(NavigationAccess.subAt(p.serverLevel(),b.getBlockPos())==body)hit.add(b.getBlockPos());
                if(selected(b))linked.add(b.getBlockPos());
            }
            if(hit.isEmpty())throw fault("empty");
            if(linked.containsAll(hit))linked.removeAll(hit);else linked.addAll(hit);
            if(linked.isEmpty())throw fault("last_motor");
            assign(p,train,linked,true,null);
            return;
        }
        if(action==1 && argument==0) {
            var selected=new java.util.LinkedHashSet<BlockPos>();
            for(var be:train.bogeys().values()) {
                var wheel=(PhysicsBogeyBlockEntity)be;
                if(!tracked(wheel,true)||!tracked(wheel,false))throw fault("offline");
                if(be.getPersistentData().hasUUID(RailClutch.LINK))selected.add(be.getBlockPos());
            }
            if(selected.isEmpty())selected.addAll(train.bogeys().keySet());
            if(!train.bogeys().isEmpty()){
                var axis=axis(train.root(),cab.getBlockState().getValue(CockpitBlock.FACING).getOpposite());
                RailFormation.of(train,axis).lead(train,1);
            }
            assign(p,train,selected,true,layout);
            status="";
            return;
        }
        throw fault("input");
    }

    private static boolean tracked(PhysicsBogeyBlockEntity b, boolean front) {
        var axle = b.getAxle(front);
        return axle != null && axle.hasTrack() && axle.getTrackGraph() != null;
    }
    static double speed(Train train) {
        double peak = 0;
        for (var be : train.bogeys().values()) {
            double v = ((PhysicsBogeyBlockEntity)be).getMovementSpeed();
            if (!Double.isFinite(v)) throw fault("offline");
            peak = Math.max(peak, Math.abs(v));
        }
        return peak;
    }

    private static Vector3d axis(ServerSubLevel body, Direction side) {
        return body.logicalPose().orientation().transform(new Vector3d(side.getStepX(), 0, side.getStepZ()));
    }
    private static java.util.List<ServerSubLevel> order(Train train){
        var head=axis(train.root(),train.cab().getBlockState().getValue(CockpitBlock.FACING).getOpposite());
        return RailFormation.of(train,head).ordered();
    }
    void cars(Train train,RailConsist.Layout layout,CompoundTag out,boolean details){
        var level=train.root().getLevel();
        var list=new net.minecraft.nbt.ListTag();
        var bodies=order(train);
        var flags=new int[bodies.size()];
        int i=0;
        for(var body:bodies){
            var row=new CompoundTag();
            int cabs=0,count=0,chosen=0,engines=0,tracked=0;
            for(var cab:layout.cabs())if(NavigationAccess.subAt(level,cab.getBlockPos())==body)cabs++;
            for(var be:train.bogeys().values()){
                if(NavigationAccess.subAt(level,be.getBlockPos())!=body)continue;
                var b=(PhysicsBogeyBlockEntity)be;count++;
                if(tracked(b,true))tracked++;
                if(tracked(b,false))tracked++;
                if(selected(be)){
                    chosen++;
                    if(RailPower.ready(b,group.getUUID("Link")))engines++;
                }
            }
            flags[i++]=(body==train.root()?1:0) | (cabs>0?2:0) | (chosen>0?4:0)
                    | (engines>0?8:0) | (tracked<count*2?16:0);
            if(!details)continue;
            row.putString("Name",com.vicoleagues.sablehorizon.navigation.NavigationService.vehicleName(body));
            row.putInt("Bogeys",count);row.putInt("Selected",chosen);row.putInt("Powered",engines);
            row.putInt("Axles",tracked);row.putInt("Cabs",cabs);
            list.add(row);
        }
        if(details)out.put("RailMembers",list);
        out.putIntArray("CarFlags",flags);
    }
    private record Survey(Map<PhysicsBogeyBlockEntity, Integer> signs, Vector3d heading, int axles, int powered, double speed, String fault) {}

    private Survey survey(Train train) {
        var signs = new LinkedHashMap<PhysicsBogeyBlockEntity,Integer>();
        int axles = 0, powered = 0;
        String fault = "";
        // The blaze looks at the driver. The track ahead is behind the cab's face.
        var head = axis(train.root(), train.cab().getBlockState().getValue(CockpitBlock.FACING).getOpposite());
        var formation = RailFormation.of(train,head);
        for (var be : train.bogeys().values()) {
            var b = (PhysicsBogeyBlockEntity)be;
            if (tracked(b, true)) axles++;
            if (tracked(b, false)) axles++;
            if (!selected(b)) continue;
            if (!b.getOptions().enabled || b.hasNavigator()) fault = "disabled";
            var body = NavigationAccess.subAt(train.root().getLevel(), b.getBlockPos());
            if (body == null) throw fault("connection");
            double alignment = formation.heading(body).dot(axis(body, b.getFacing()));
            if (!(Math.abs(alignment) > .65)) fault = "alignment";
            int sign = (alignment < 0 ? -1 : 1) * b.getFacing().getAxisDirection().getStep()
                    * (b.getStressSign() < 0 ? -1 : 1);
            signs.put(b, sign);
            if (RailPower.ready(b, group.getUUID("Link"))) powered++;
        }
        if (train.bogeys().isEmpty()) fault = "empty";
        else if (!bound()) fault = "unbound";
        else if (!same(train)) fault = "changed";
        else if (axles != train.bogeys().size()*2) fault = "offline";
        else if (powered == 0 && fault.isEmpty()) fault = "power";
        return new Survey(signs, head, axles, powered, speed(train), fault);
    }

    private Train inspect(BlockEntity cab) {
        var root = NavigationAccess.subAt((ServerLevel)cab.getLevel(), cab.getBlockPos());
        if (root == null) throw fault("assemble");
        var train = RailConsist.scan(root);
        if (train.cab() != cab || group.getBoolean("Standby")) throw fault("standby");
        return train;
    }
    private boolean occupied(ServerPlayer p) {
        return driver != null && (!driver.equals(p.getUUID()) || console == null || console.get() != p.containerMenu);
    }
    @Override public void describe(ServerPlayer player, BlockEntity cab, CompoundTag out) {
        out.putBoolean("Editable", out.getBoolean("Editable") && editable(player));
        out.putInt("RailNotch", notch);
        out.putBoolean("RailCustom",group.contains("SpeedProfile"));
        turns.describe(out);
        out.putBoolean("RailClaimed",activeGroup());
        out.putBoolean("RailBusy", occupied(player));
        try {
            var root=NavigationAccess.subAt(player.serverLevel(),cab.getBlockPos());
            if(root==null)throw fault("assemble");
            var layout=RailConsist.discover(root);
            out.putString("LayoutId",layout.revision());
            out.putInt("RailCabs",layout.cabs().size());
            out.putInt("RailCars",layout.bodies().size());
            out.putInt("RailBogeys",layout.bogeys().size());
            out.putBoolean("RailOwnService",group.contains(RailService.KEY) || dormant.contains(RailService.KEY));
            out.putBoolean("RailSavedDraft",!dormant.isEmpty());
            out.putBoolean("RailCanClaim",!layout.bogeys().isEmpty() && editable(player)
                    && layout.cabs().stream().allMatch(b->RailConsist.drive(b).editable(player)));
            var first=layout.primary();
            if(cab!=first || group.getBoolean("Standby"))throw fault("standby");
            var train=layout.from(cab);
            out.putBoolean("RailMaster",activeGroup());
            out.putBoolean("RailStopped",stopped(train));
            cars(train,layout,out,true);
            if(group.contains(RailService.KEY))service.describe(player,group.getCompound(RailService.KEY),out);
            var state = survey(train);
            out.putInt("RailCars", train.cars());
            out.putInt("RailBogeys", train.bogeys().size());
            out.putInt("RailSelected", state.signs.size());
            out.putInt("RailPowered", state.powered);
            out.putInt("RailAxles", state.axles);
            out.putDouble("RailSpeed", state.speed);
            out.putDouble("RailLead", RailBraking.reserve(state.speed));
            out.putInt("RailProfile",profile().pack());
            RailEnvelope.standard(out);
            out.putInt("RailCommand",commanded);
            out.putDouble("RailCruise",cruise());
            out.putDouble("RailTop",RailPower.top());
            out.putBoolean("RailUnlimited",profile().unlimited());
            out.putDouble("RailLegSpeed",legSpeed());
            double base=cruise();
            double leg=notch<0?base:legSpeed();
            double section=turns.speedLimit(),curve=turns.envelope().cap(profile(),service.automatic());
            double target=Math.min(leg,Math.min(section,curve));
            String source=curve<=target?"curve":section<=target?"section":leg<base?"leg":profile().unlimited()?"traction":"cruise";
            if(service.automatic() && service.approachLimit()<=target){
                target=service.approachLimit();
                source=service.limiting();
            }
            out.putDouble("RailTarget",target);
            out.putString("RailLimiter",source);
            turns.envelope().describe(out,state.speed);
            var issue = state.fault.isEmpty() ? status : "sablehorizon.rail." + state.fault;
            out.putString("RailIssue", issue);
            out.putBoolean("RailReady", state.fault.isEmpty() && !occupied(player));
        } catch (IllegalStateException error) {
            out.putString("RailIssue", error.getMessage());
        }
    }

    private Train editService(ServerPlayer p, BlockEntity cab) {
        if(!editable(p) || !bound())throw fault(bound()?"owner":"unbound");
        if(occupied(p))throw fault("busy");
        var train=inspect(cab);
        canEdit(p,train);
        var state=survey(train);
        if(notch!=0 || state.speed>.045)throw fault("moving");
        if(!state.fault.isEmpty() && !state.fault.equals("power"))throw fault(state.fault);
        return train;
    }
    CompoundTag timetable(){
        return group.getCompound(RailService.KEY).copy();
    }
    boolean stopped(Train train) {
        return driver==null && notch==0 && !service.automatic() && !service.recording() && !service.held()
                && !turns.crossing() && speed(train)<=.045;
    }
    RailPath.Start leading(Train train) {
        var heading=axis(train.root(),train.cab().getBlockState().getValue(CockpitBlock.FACING).getOpposite());
        var lead=RailFormation.of(train,heading).lead(train,1);
        return RailPath.start(lead.axle(),lead.heading());
    }
    void install(ServerPlayer player,Train train,CompoundTag plan,RailProfile settings) {
        if(!activeGroup() || !editable(player) || !player.getAbilities().mayBuild || !player.isAlive()
                || player.isSpectator() || train.root().getLevel()!=player.serverLevel()
                || !player.serverLevel().mayInteract(player,train.cab().getBlockPos()))throw fault("owner");
        if(service.held())throw fault("dispatch_hold");
        if(!stopped(train))throw fault("pause_first");
        checkOwners(player,train);
        var state=survey(train);
        if(!state.fault.isEmpty() && !state.fault.equals("power"))throw fault(state.fault);
        if(!plan.getBoolean("Held"))RailStop.leave(train);
        service.clear();
        if(settings!=null)group.put("SpeedProfile",settings.save());
        group.put(RailService.KEY,plan);
        RailService.changed(train,plan);
        nextSurvey=0;
        status="";
    }

    boolean current(RailRun run) {
        return run.train!=null && !run.train.cab().isRemoved() && !run.train.root().isRemoved()
                && group.getCompound(RailService.KEY)==run.service && run.train.cab() instanceof com.vicoleagues.sablehorizon.cockpit.CockpitControl control
                && control.tuning().railway() && control.tuning().rail()==this;
    }
    CompoundTag radar(BlockEntity cab,CompoundTag out) {
        out.putBoolean("RailAuto",service.automatic());
        out.putDouble("RailCruise",cruise());
        out.putDouble("RailTop",RailPower.top());
        out.putBoolean("RailUnlimited",profile().unlimited());
        out.putDouble("RailLegSpeed",legSpeed());
        out.putInt("RailCommand",commanded);
        out.putBoolean("RailArrived",service.arrived());
        out.putBoolean("RailClaimed",activeGroup());
        var schedule=group.getCompound(RailService.KEY);
        out.putBoolean("Scheduled",!schedule.isEmpty());
        out.putInt("Priority",schedule.getInt("Priority"));
        out.putString("State",service.arrived()?"arrived":service.automatic()?"running":manual()?"manual":"parked");
        out.putString("Fault",status.isEmpty()?service.reason():status);
        var rows=com.vicoleagues.sablehorizon.navigation.RailSchedule.rows(schedule);
        var stop=rows.getCompound(schedule.getInt("Next"));
        if(stop.hasUUID("Station")){
            var id=schedule.hasUUID("Assigned")?schedule.getUUID("Assigned"):stop.getUUID("Station");
            var target=NavigationData.get((ServerLevel)cab.getLevel()).stations.get(id);
            if(target!=null)out.putString("Next",target.name());
        }
        return schedule;
    }
    boolean manual(){return driver!=null && notch!=0;}
    void checkRemote(ServerPlayer player,RailRun run) {
        if(!current(run) || !editable(player) || player.serverLevel()!=run.level)throw fault("owner");
        if(driver!=null || service.recording())throw fault("busy");
        var train=inspect(run.train.cab());
        if(!train.root().getUniqueId().equals(run.id))throw fault("changed");
        var state=survey(train);
        if(!state.fault.isEmpty())throw fault(state.fault);
    }
    void dispatchStart(RailRun run) {
        if(notch!=0 || speed(run.train)>.045)throw fault("moving");
        service.command(run.train,group,com.vicoleagues.sablehorizon.navigation.RailSchedule.START,run.service.getInt("Next"));
        nextSurvey=0;
        status="";
    }
    void policy(ServerPlayer player,BlockEntity cab,String revision,int index,int priority,boolean flexible) {
        var train=editService(player,cab);
        var schedule=group.getCompound(RailService.KEY);
        if(service.automatic() || service.recording())throw fault("pause_first");
        if(!schedule.hasUUID("Revision") || !schedule.getUUID("Revision").toString().equals(revision))throw fault("stale");
        var legs=com.vicoleagues.sablehorizon.navigation.RailSchedule.rows(schedule);
        if(index<0 || index>=legs.size() || priority<0 || priority>3)throw fault("input");
        var leg=legs.getCompound(index);
        if(flexible && RailService.target(train,leg).settings().platform().group().isEmpty())throw fault("group_invalid");
        if(flexible!=leg.getBoolean("AutoPlatform") && index==schedule.getInt("Next"))service.reassign();
        leg.putBoolean("AutoPlatform",flexible);
        schedule.putInt("Priority",priority);
        RailService.changed(train,schedule);
        service.policyChanged();
    }
    @Override public void schedule(ServerPlayer p,BlockEntity cab,net.minecraft.world.item.ItemStack stack) {
        var train=editService(p,cab);
        if(service.automatic() || service.recording())throw fault("pause_first");
        service.schedule(p,train,group,stack);
        nextSurvey=0;
        status="";
    }
    @Override public void command(ServerPlayer p,BlockEntity cab,int action,int row) {
        if(!editable(p) || !p.getAbilities().mayBuild || p.isSpectator() || !p.isAlive()
                || !NavigationAccess.inReach(p,p.serverLevel(),cab.getBlockPos()))throw fault("owner");
        if(action==com.vicoleagues.sablehorizon.navigation.RailSchedule.PAUSE) {
            reset(); tick(cab); return;
        }
        var train=editService(p,cab);
        service.command(train,group,action,row);
        nextSurvey=0;
        status="";
    }
    @Override public void drive(ServerPlayer player, BlockEntity cab, int requested) {
        drive(player,cab,requested,0);
    }

    @Override public void drive(ServerPlayer player, BlockEntity cab, int requested, int turn) {
        if (requested < -3 || requested > 3) throw fault("input");
        if (!editable(player) || player.isSpectator() || !player.getAbilities().mayBuild) throw fault("owner");
        if (requested == 0) {
            reset();
            tick(cab);
            return;
        }
        if (occupied(player)) throw fault("busy");
        var train = inspect(cab);
        canEdit(player, train);
        var state = survey(train);
        if (!state.fault.isEmpty()) throw fault(state.fault);
        if(service.automatic()) {
            // Same-direction manual takeover keeps the current motion. Reversing still requires a stop.
            service.pause();
            turns.cancel();
        }
        if ((notch == 0 || Integer.signum(notch) != Integer.signum(requested)) && state.speed > .06) {
            reset();
            tick(cab);
            throw fault("moving");
        }
        if(group.contains(RailService.KEY))service.manual(train,group.getCompound(RailService.KEY),requested);
        turns.request(turn);
        if (RailEnds.ahead(train, state.heading, requested, state.speed, turns, false)) {
            reset();
            status = "sablehorizon.rail.end";
            tick(cab);
            throw fault("end");
        }
        driver = player.getUUID();
        console = new WeakReference<>(player.containerMenu);
        notch = requested;
        status = "";
        lastTick = Long.MIN_VALUE;
        tick(cab);
    }
    @Override public boolean heldBy(AbstractContainerMenu menu) {
        return driver != null && console != null && console.get() == menu;
    }
    @Override public void release(AbstractContainerMenu menu) {
        if (heldBy(menu)) reset();
    }

    private static void signal(PhysicsBogeyBlockEntity b, int limit, BlockPos source, int brake) {
        long now = b.getLevel().getGameTime();
        for (boolean front : new boolean[]{true, false}) {
            if (b.getAxle(front) instanceof RailClutch clutch) clutch.horizon$signal(now, limit);
        }
        b.setRemoteBrakeOverride(source, brake);
    }
    private void actuate(Train train, Survey state) {
        var policy=profile();
        int gear=Math.abs(notch);
        boolean auto=service.automatic();
        int rpm=auto?service.rpm():RPM[gear];
        double factor=RailPower.factor(),perUnit=RailBraking.perUnit(factor);
        if(!auto && gear>0 && group.contains("SpeedProfile")) {
            double fraction=gear==1?.33:gear==2?.66:1;
            rpm=RailBraking.traction(cruise()*fraction,factor);
        }
        double cap=Math.min(turns.speedLimit(),turns.envelope().cap(policy,auto));
        if(!auto && notch>0)cap=Math.min(cap,legSpeed());
        if(!auto && notch<0 && group.contains("SpeedProfile"))cap=Math.min(cap,cruise());
        rpm=Math.min(rpm,RailBraking.traction(cap,factor));
        if(state.speed>cap+.35)rpm=0;
        // The ramp changes only the requested upper bound, once per server tick.
        // A closing signal or a lower limit always wins immediately.
        var now=train.root().getLevel().getGameTime();
        if(rpm==0 || policy.acceleration()==0)ramp=rpm;
        else {
            ramp=Math.min(rpm,Math.max(ramp,state.speed*perUnit)+(rampTick==now?0:policy.accelerationRate()*perUnit/20));
            rpm=Math.min(rpm,Math.max(1,(int)Math.floor(ramp)));
        }
        rampTick=now;
        commanded=rpm;
        int brake = rpm != 0 ? 0 : brake(state.speed);
        var link = group.getUUID("Link");
        source = train.cab().getBlockPos();
        for (var entry : state.signs.entrySet()) {
            var b = entry.getKey();
            int limit = b.isUnpowered() || b.getStressSign() == 0 ? 0
                    : Integer.signum(notch) * rpm * entry.getValue();
            var motor = RailPower.motor(b);
            var old = outputs.get(b.getBlockPos());
            if (old == null || b != old.wheel.get() || motor != old.motor.get()) {
                if (old != null) RailPower.set(old.motor.get(), link, 0);
                outputs.put(b.getBlockPos(), new Output(new WeakReference<>(b), new WeakReference<>(motor)));
            }
            RailPower.set(motor, link, limit);
            signal(b, limit, source, brake);
        }
    }

    // Parked trains keep Simurail's own short-lived brake override fresh. Inspecting the whole
    // consist again can wait half a second. Every new command still performs a full inspection.
    private boolean parked() {
        for (var output : outputs.values()) {
            var b = output.wheel.get();
            if (b == null || b.isRemoved() || !ours(b) || Math.abs(b.getMovementSpeed()) > .045) return false;
            signal(b, 0, source, 15);
        }
        return true;
    }

    RailDrive() {
        gauges = new CockpitTelemetry("RAIL_IDLE", 0, 0, 0, 0, false);
    }

    // Goggle updates contain only counts and a state. Do not send link keys, drivers or a
    // per-tick velocity stream to everyone watching a train.
    private void report(BlockEntity cab, String state, int count, int selected) {
        var next = new CockpitTelemetry(state, count, selected, 0, 0, false);
        if (next.equals(gauges)) return;
        gauges = next;
        var block = cab.getBlockState();
        cab.getLevel().sendBlockUpdated(cab.getBlockPos(), block, block, 2);
    }
    @Override public void tick(BlockEntity cab) {
        if (!(cab.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (lastTick == now) return;
        lastTick = now;
        try {
            if (!group.contains(RailService.KEY) && notch == 0 && !turns.crossing() && now < nextSurvey && parked()) return;
            if (group.getBoolean("Standby")) {
                report(cab,"RAIL_IDLE",0,0);
                return;
            }
            if (!bound()) {
                nextSurvey = now + 20;
                var body = NavigationAccess.subAt(level, cab.getBlockPos());
                int found = body == null ? 0 : RailConsist.discover(body).bogeys().size();
                report(cab, "RAIL_IDLE", found, 0);
                return;
            }
            if (driver != null) {
                var p = level.getServer().getPlayerList().getPlayer(driver);
                if (p == null || console == null || console.get() == null || p.containerMenu != console.get()
                        || !p.isAlive() || p.isSpectator() || !p.getAbilities().mayBuild
                        || !NavigationAccess.inReach(p, level, cab.getBlockPos())) reset();
            }
            var train = inspect(cab);
            var state = survey(train);
            var schedule=group.getCompound(RailService.KEY);
            RailStop.observe(train);
            if(!state.fault.isEmpty() && !state.fault.equals("power")) {
                RailStop.leave(train);
                service.clear();
            }
            if (state.powered==0)missingPower++;
            if (!state.fault.isEmpty() && notch != 0 && !(state.fault.equals("power") && missingPower <= 4)) {
                reset();
            }
            if (!schedule.isEmpty() && (state.fault.isEmpty() || state.fault.equals("power"))) {
                if(state.powered==0 && service.automatic() && missingPower>4)throw fault("power");
                boolean running=service.automatic();
                service.update(this,train,schedule,state.heading,state.speed,now);
                if(running)notch=service.rpm()==0?0:service.rpm()<=6?1:service.rpm()<=10?2:3;
                else if(notch>0 && service.stopManual(state.speed)) {
                    notch=0;status=service.reason();
                }
            }
            if (state.fault.isEmpty() || state.fault.equals("power"))
                turns.update(train, state.heading, notch, now);
            if(!schedule.isEmpty())service.remember(train,schedule);
            if (notch != 0 && RailEnds.ahead(train, state.heading, notch, state.speed, turns, service.automatic())) {
                reset();
                status = "sablehorizon.rail.end";
            }
            if (state.powered > 0) missingPower = 0;
            if (notch == 0 && !state.fault.isEmpty() && !outputs.isEmpty()) halt();
            nextSurvey = notch == 0 && state.speed <= .045 ? now + 10 : 0;
            actuate(train, state);
            String phase = !state.fault.isEmpty() ? "RAIL_FAULT"
                    : notch > 0 ? "RAIL_FORWARD" : notch < 0 ? "RAIL_REVERSE"
                    : state.speed > .045 ? "RAIL_BRAKING" : "RAIL_PARKED";
            report(cab, phase, train.bogeys().size(), state.signs.size());
        } catch (RuntimeException ex) {
            // With no fresh signal an axle closes its clutch and applies its own parking brake.
            reset();
            RailStop.invalidate(cab);
            if(service.recording())service.clear();
            nextSurvey = now + 10;
            report(cab, "RAIL_FAULT", 0, 0);
            if (ex instanceof IllegalStateException && ex.getMessage() != null && ex.getMessage().startsWith("sablehorizon.rail."))
                status = ex.getMessage();
            if (!(ex instanceof IllegalStateException) && !warned) {
                SableHorizon.LOG.warn("Rail cockpit stopped at {}", cab.getBlockPos(), ex);
                warned = true;
            }
        }
    }
}
