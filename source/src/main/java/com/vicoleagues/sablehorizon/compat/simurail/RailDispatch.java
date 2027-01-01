package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.Station;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;
import static com.vicoleagues.sablehorizon.navigation.DispatchOrder.*;
import static com.vicoleagues.sablehorizon.navigation.RailSchedule.rows;

/** Server-thread dispatcher. The menu is an observer, never the clock or the source
 * of claims. A request is conditional on the same live cab, service and leg. */
final class RailDispatch {
    private static final Map<ServerLevel,RailDispatch> BOARDS=new IdentityHashMap<>();
    private final Map<UUID,RailRun> trains=new LinkedHashMap<>();
    private record Leg(RailPlatform from,RailPlatform to) {}
    private final Map<Leg,Double> lengths=new HashMap<>();
    private long measuredAt=Long.MIN_VALUE;
    private long swept=Long.MIN_VALUE;
    long serial;
    static void clear(Object level){BOARDS.remove(level);}
    static void clearAll(){BOARDS.clear();}
    double metres(ServerLevel level,Station from,Station to) {
        // The chart is advisory only. The interlock always reads the live graph.
        long now=level.getGameTime();
        if(measuredAt==Long.MIN_VALUE || now<measuredAt || now-measuredAt>=100 || lengths.size()>256) {
            measuredAt=now;lengths.clear();
        }
        var leg=new Leg(from.settings().platform(),to.settings().platform());
        return lengths.computeIfAbsent(leg,key->{
            double along=RailBlocks.sectionDistance(level,key.from,key.to);
            return Double.isFinite(along) && along>0 ? along : Math.sqrt(key.from.track().distSqr(key.to.track()));
        });
    }
    private static RailDispatch get(ServerLevel level) {
        var board=BOARDS.computeIfAbsent(level,k->new RailDispatch());
        long now=level.getGameTime();
        if(board.swept!=now) {
            board.swept=now;
            board.trains.values().removeIf(run->run.seen<now-1 || run.seen>now || !run.drive.current(run));
        }
        return board;
    }
    static RailRun register(Train train,RailDrive drive,RailService service,RailJunctions turns,CompoundTag route) {
        var board=get(train.root().getLevel());
        var id=train.root().getUniqueId();
        var current=board.trains.get(id);
        if(current==null || current.drive!=drive || current.service!=route) {
            current=new RailRun(board,train,drive,service,turns,route);
            board.trains.put(id,current);
        }
        return current;
    }
    private boolean other(RailRun self,RailRun other,UUID station) {
        return other!=self && other.target!=null && other.target.id().equals(station) && other.drive.current(other);
    }
    boolean reserved(RailRun self,UUID station) {
        for(var other:trains.values())if(other(self,other,station) && other.committed)return true;
        return false;
    }
    int waiting(RailRun self,UUID station) {
        int n=0;
        for(var other:trains.values())if(other(self,other,station) && other.approach)n++;
        return n;
    }
    int rank(RailRun run) {
        int place=1;
        var cmp=DispatchQueue.order(run.seen);
        for(var other:trains.values())if(other(run,other,run.target.id())) {
            if(other.committed){place++;continue;}
            if(!other.approach || !other.running() || other.hold || other.backingUp)continue;
            // On one approach the physical front train must be able to clear first.
            if(other.probe!=null && run.probe!=null && !other.probe.nodes().isEmpty()
                    && !run.probe.nodes().isEmpty() && other.probe.nodes().getFirst().pos().equals(run.probe.nodes().getFirst().pos())
                    && Math.abs(other.distance-run.distance)>Math.max(run.length,other.length)) {
                if(other.distance<run.distance)place++;
            } else if(cmp.compare(other.request(),run.request())<0)place++;
        }
        return place;
    }
    // Compare real merge nodes, not train names, platform names or local X/Z conventions.
    // A departure must not acquire the exit while a through movement is being protected.
    boolean yieldAtMerge(RailRun run,RailJunctions.Probe exit) {
        for(var merge:exit.nodes()) {
            if(merge.distance()>140)break;
            if(merge.split())continue;
            if(RailBlocks.occupied(run.level,merge.pos(),run.target.settings().platform().direction(),5,run.train))
                return true;
            for(var fast:trains.values()) {
                if(fast!=run && fast.turns.holding(merge.pos()))return true;
                if(fast==run || !fast.running() || fast.probe==null || fast.controller.arrived()
                        || fast.hold && !fast.locked() || !fast.drive.current(fast))continue;
                for(var node:fast.probe.nodes()) {
                    if(!merge.pos().equals(node.pos()))continue;
                    if(node.locked() || node.distance()<=38)return true;
                    if(run.first || fast.hold || fast.backingUp || fast.probe.blockedAt()<node.distance())continue;
                    // Through movements have a running start. Do not let two stopped
                    // departures both yield to each other at the same convergence.
                    if(node.distance()<=merge.distance()+run.length+40 &&
                            (fast.first || fast.priority()>run.priority() || fast.speed>1 && node.distance()<=merge.distance()+28))
                        return true;
                }
            }
            break;
        }
        return false;
    }
    private static boolean rail(ServerLevel level,Station s) {
        return s!=null && s.dimension().equals(level.dimension().location().toString())
                && s.settings().mode()==TransportMode.RAIL && s.settings().platform()!=null;
    }
    private static String revision(MachineInfoBlockEntity info) {
        return info.station().id()+"/"+info.platformRevision();
    }
    private static boolean canRule(ServerPlayer player) {
        return player.getAbilities().mayBuild && !player.isSpectator() && player.hasPermissions(2);
    }
    private static boolean radar(BlockEntity desk) {
        return desk instanceof MachineInfoBlockEntity && desk.getBlockState().is(com.vicoleagues.sablehorizon.cockpit.CockpitContent.RADAR.get());
    }
    private static boolean valid(BlockEntity desk) {
        return desk!=null && !desk.isRemoved() && (radar(desk) || desk instanceof MachineInfoBlockEntity station && station.transportMode()==TransportMode.RAIL
                || desk instanceof CockpitControl cab && cab.tuning().railway());
    }
    static void board(ServerPlayer player,BlockEntity desk,CompoundTag out) {
        if(!valid(desk))throw fault("stale");
        var level=player.serverLevel();
        var table=get(level);
        long now=level.getGameTime();
        var data=new CompoundTag();
        data.putLong("Time",now);
        data.putBoolean("CanRule",canRule(player));
        if(radar(desk))data.putString("Local",out.getString("Focus"));
        else if(desk instanceof MachineInfoBlockEntity station) {
            data.putString("Config",revision(station));
            var m=station.platform();
            out.putString("StationGroup",m==null?"":m.group());
            out.putInt("StationLength",m==null?256:m.length());
        } else data.putString("Config",out.getString("RailRevision"));
        var cars=new ListTag();var sections=new ListTag();var platforms=new ListTag();
        data.put("Trains",cars);data.put("Sections",sections);data.put("Stations",platforms);
        out.put("Dispatch",data);
        var ids=new LinkedHashSet<UUID>();
        if(!radar(desk) && desk instanceof MachineInfoBlockEntity station)ids.add(station.station().id());
        var runs=table.trains.values().stream().filter(t->t.drive.current(t) && t.target!=null)
                .sorted(Comparator.comparing((RailRun t)->t.train.cab()!=desk && !t.id.toString().equals(out.getString("Focus"))).thenComparing(t->t.id)).limit(6).toList();
        var links=new LinkedHashMap<String,Station[]>();
        for(var run:runs) {
            if(run.train.cab()==desk)data.putString("Local",run.id.toString());
            var tag=describe(run,player);
            ids.add(run.target.id());cars.add(tag);
            var stops=rows(run.service);
            for(int i=0;i<stops.size();i++) {
                var dest=run.station(stops.getCompound(i).getUUID("Station"));
                var origin=run.station(stops.getCompound(Math.floorMod(i-1,stops.size())).getUUID("Station"));
                if(dest==null)continue;
                ids.add(dest.id());
                if(origin!=null && !dest.id().equals(origin.id()))
                    links.putIfAbsent(origin.id()+","+dest.id(),new Station[]{origin,dest});
            }
        }
        for(var link:links.entrySet()) {
            if(sections.size()>=12)break;
            var tag=new CompoundTag();
            var a=link.getValue()[0];var b=link.getValue()[1];
            tag.putString("Id",link.getKey());tag.putString("From",a.name());tag.putString("To",b.name());
            ruleInfo(level,a,b,tag);sections.add(tag);
        }
        var all=NavigationData.get(level).stations.values().stream().filter(s->rail(level,s))
                .sorted(Comparator.comparing((Station s)->!ids.contains(s.id()))
                        .thenComparingDouble(s->s.pos().distSqr(desk.getBlockPos())).thenComparing(Station::id))
                .limit(12).toList();
        // Take the most detailed stopping service as the axis. Clockwise and
        // counterclockwise calls at the same building then occupy distinct rows.
        var miles=new LinkedHashMap<UUID,Double>();
        var reference=runs.stream().max(Comparator.comparingInt(t->rows(t.service).size())).orElse(null);
        double mile=0;
        Station previous=null;
        if(reference!=null)for(var raw:rows(reference.service)) {
            var stop=reference.station(((CompoundTag)raw).getUUID("Station"));
            if(stop==null || !all.contains(stop))continue;
            if(previous!=null)mile+=table.metres(level,previous,stop);
            miles.putIfAbsent(stop.id(),mile);
            previous=stop;
        }
        for(var s:all)if(!miles.containsKey(s.id())) {
            if(previous!=null)mile+=table.metres(level,previous,s);
            miles.put(s.id(),mile);previous=s;
        }
        for(var s:all.stream().sorted(Comparator.comparingDouble(st->miles.get(st.id()))).toList()) {
            var mark=s.settings().platform();var p=mark.track();var tag=new CompoundTag();
            tag.putString("Name",s.name());tag.putString("Id",s.id().toString());tag.putString("Group",mark.group());
            tag.putString("Direction",mark.direction().getName());tag.putInt("Length",mark.length());
            tag.putInt("X",p.getX());tag.putInt("Z",p.getZ());tag.putDouble("Mile",miles.get(s.id()));
            var info=NavigationAccess.entity(level,s.pos());
            tag.putBoolean("Occupied",!(info instanceof MachineInfoBlockEntity b) || !b.identifies(s.id())
                    || !mark.intact(level) || RailBlocks.occupied(level,p,mark.direction(),2,null));
            if(info instanceof MachineInfoBlockEntity b)tag.putBoolean("Powered",b.railSignal());
            tag.putInt("Queue",table.waiting(null,s.id()));
            for(var run:table.trains.values())if(table.other(null,run,s.id()) && run.committed) {
                tag.putBoolean("Reserved",true);tag.putString("Owner",run.id.toString());break;
            }
            platforms.add(tag);
        }
        // The menu codec caps NBT allocations. Never truncate a command token or a station ID.
        while(out.sizeInBytes()>57000 && !sections.isEmpty())sections.removeLast();
        while(out.sizeInBytes()>57000 && !cars.isEmpty())cars.removeLast();
        while(out.sizeInBytes()>57000 && !platforms.isEmpty())platforms.removeLast();
    }
    private static void ruleInfo(ServerLevel level,Station a,Station b,CompoundTag tag) {
        if(a==null || b==null || a.id().equals(b.id()))return;
        int speed=RailBlocks.ruleSpeed(level,a.settings().platform(),b.settings().platform());
        tag.putBoolean("Blocked",speed==0);tag.putInt("Limit",Math.max(0,speed));
    }
    private static CompoundTag describe(RailRun run,ServerPlayer viewer) {
        var t=new CompoundTag();var train=run.train;
        t.putString("Name",run.drive.serviceName(NavigationService.vehicleName(train.root())));t.putString("Id",run.id.toString());
        t.putString("Token",run.token());t.putString("Target",run.target.name());
        t.putString("Station",run.target.id().toString());
        var from=run.from();
        t.putString("From",from==null?"":from.name());ruleInfo(run.level,from,run.target,t);
        var p=train.root().logicalPose().position();
        t.putDouble("X",p.x());t.putDouble("Z",p.z());t.putDouble("Speed",run.speed);
        t.putDouble("Cruise",run.drive.cruise());
        t.putDouble("LegSpeed",run.drive.segment(run.row()));
        run.turns.envelope().describe(t,run.speed);
        t.putDouble("Distance",Double.isFinite(run.distance)?run.distance:-1);
        if(Double.isFinite(run.distance))t.putLong("Eta",run.eta());
        t.putInt("Priority",run.priority());t.putInt("Queue",run.queue);
        t.putBoolean("Editable",run.drive.editable(viewer) && viewer.getAbilities().mayBuild && !viewer.isSpectator());
        t.putBoolean("Auto",run.controller.automatic());t.putBoolean("Held",run.hold);t.putBoolean("First",run.first);
        t.putBoolean("Arrived",run.controller.arrived());t.putBoolean("Locked",run.locked());
        var state=new CompoundTag();run.turns.describe(state);
        t.putInt("Aspect",state.getInt("RailSignal"));t.putDouble("SignalDistance",state.getInt("RailSignalDistance"));
        t.putInt("Fork",state.getInt("RailFork")<0?-1:switch(state.getInt("RailTurn")){ case -1 -> 1;case 1 -> 2;default -> 0; });
        t.putString("Reason",run.controller.reason());
        t.put("Points",run.points());
        return t;
    }
    private static boolean shown(CompoundTag board,String list,String field,String value) {
        for(var raw:board.getList(list,10))if(((CompoundTag)raw).getString(field).equals(value))return true;
        return false;
    }
    static void order(ServerPlayer player,BlockEntity desk,int action,String text,int row,CompoundTag shown) {
        if(!valid(desk) || player.isSpectator() || !player.isAlive() || !player.getAbilities().mayBuild
                || !NavigationAccess.inReach(player,player.serverLevel(),desk.getBlockPos()))throw fault("owner");
        var level=player.serverLevel();
        var table=get(level);
        String[] values=text.split(",",-1);
        if(radar(desk) && (action==GROUP || action==POLICY))throw fault("owner");
        if(action==GROUP) {
            if(!(desk instanceof MachineInfoBlockEntity info) || info.platform()==null || values.length!=2
                    || !values[0].equals(revision(info)) || !values[0].equals(shown.getString("Config")))throw fault("stale");
            var m=info.platform();
            if(!level.mayInteract(player,m.track()) || table.reserved(null,info.station().id()))throw fault("mark_busy");
            info.configurePlatform(m.grouping(values[1].strip(),row));return;
        }
        if(action==POLICY) {
            if(values.length!=3 || !(desk instanceof CockpitControl control) || !(control.tuning().rail() instanceof RailDrive drive)
                    || !values[0].equals(shown.getString("Config")) || !values[1].matches("[0-3]") || !values[2].matches("[01]"))
                throw fault("stale");
            drive.policy(player,desk,values[0],row,Integer.parseInt(values[1]),values[2].equals("1"));
            return;
        }
        if(!shown(shown,"Trains","Token",values[0]))throw fault("stale");
        var run=table.trains.values().stream().filter(t->t.token().equals(values[0]) && t.drive.current(t))
                .findFirst().orElseThrow(()->fault("stale"));
        if(action==LIMIT || action==BLOCK || action==OPEN) {
            if(!canRule(player))throw fault("owner");
            if(values.length!=3 || !shown(shown,"Sections","Id",values[1]+","+values[2])
                    || action==LIMIT && (row<1 || row>RailSections.MAX_ORDER))throw fault("input");
            var from=run.station(UUID.fromString(values[1]));var to=run.station(UUID.fromString(values[2]));
            if(from==null || to==null)throw fault("stale");
            RailBlocks.rule(level,from.settings().platform(),to.settings().platform(),action==LIMIT?row:action==OPEN?-1:0,level.getGameTime());
            for(var service:table.trains.values())service.change();
            return;
        }
        if(values.length!=(action==PLATFORM?2:1))throw fault("input");
        run.drive.checkRemote(player,run);
        switch(action) {
            case START -> run.drive.dispatchStart(run);
            case HOLD -> {
                if(!run.controller.arrived() && (run.turns.crossing() || run.probe!=null && run.probe.locked()))throw fault("dispatch_locked");
                run.hold=true;run.first=false;
            }
            case FIRST -> {
                if(table.mergeLocked(run))throw fault("dispatch_locked");
                run.first=true;run.hold=false;
            }
            case AUTO -> {
                run.first=false;run.hold=false;
                if(run.service.getBoolean("Pinned") && !run.locked())run.changedRoute();
            }
            case PLATFORM -> {
                if(!shown(shown,"Stations","Id",values[1]))throw fault("input");
                run.redirect(UUID.fromString(values[1]));
            }
            default -> throw fault("input");
        }
        run.change();
    }
    private boolean mergeLocked(RailRun run) {
        if(!run.controller.arrived())return reserved(run,run.target.id());
        var legs=rows(run.service);
        if(legs.size()<2)return true;
        var next=legs.getCompound((run.service.getInt("Next")+1)%legs.size());
        var exit=run.inspect(RailService.target(run.train,next),next,0);
        return Double.isFinite(exit.blockedAt()) || exit.nodes().stream().anyMatch(m->!m.split() && m.distance()<140
                && (RailBlocks.occupied(run.level,m.pos(),run.target.settings().platform().direction(),5,run.train)
                || trains.values().stream().anyMatch(other->other!=run && (other.turns.holding(m.pos())
                || other.probe!=null && other.probe.nodes().stream().anyMatch(n->n.locked() && m.pos().equals(n.pos()))))));
    }
}
