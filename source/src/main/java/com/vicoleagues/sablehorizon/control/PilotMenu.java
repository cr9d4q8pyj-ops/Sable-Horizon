package com.vicoleagues.sablehorizon.control;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

public final class PilotMenu extends AbstractContainerMenu {
    public static final int INPUT = 20, SAVE_KEYS = 21, RESUME = 22, FLIGHT_MODE = 23, ADJUST = 24, REJOIN = 25;
    private final Player viewer;
    private final net.minecraft.world.level.Level openedLevel;
    public final BlockPos pos;
    public final boolean config;
    private final UUID session = UUID.randomUUID();
    private final UUID vehicle;
    private final BlockPos cabPos;
    private final PilotBlockEntity controller;
    private CockpitControl activeCab;
    private com.vicoleagues.sablehorizon.compat.RailControl railDrive;
    private boolean railWaitForRelease;
    private int previousTurn, queuedTurn;
    private void releaseRail() {
        if (railDrive != null) railDrive.release(this);
        railDrive = null;
        previousTurn = queuedTurn = 0;
    }
    private final TransportMode openedMode;
    private boolean engaged;
    private int actionsThisTick,modeChanges,adjustments;
    private long advisoryUntil=Long.MIN_VALUE;
    private long lastInput = Long.MIN_VALUE, lastAction = Long.MIN_VALUE, lastSnapshot = Long.MIN_VALUE;
    private String error = "", notice = "";
    public boolean controls(UUID id){return id.equals(vehicle);}
    public CompoundTag display = new CompoundTag();

    public PilotMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, buffer.readBlockPos(), buffer.readBoolean(), null, null, null, null);
        var initial = buffer.readNbt(NbtAccounter.create(65536));
        if (initial instanceof CompoundTag tag) display = tag;
    }
    private PilotMenu(int id, Inventory inventory, BlockPos pos, boolean config,
                      UUID vehicle, BlockPos cab, PilotBlockEntity controller, TransportMode openedMode) {
        super(NavigationMenus.PILOT.get(), id);
        this.viewer = inventory.player;
        this.openedLevel = viewer.level();
        this.pos = pos.immutable();
        this.config = config;
        this.vehicle = vehicle;
        this.cabPos = cab;
        this.controller = controller;
        this.openedMode=openedMode;
    }
    private record Connection(ServerSubLevel sub, BlockPos cab, CockpitControl control, PilotBlockEntity block) {}
    private static Connection connect(ServerPlayer player, BlockPos pos) {
        if (!NavigationAccess.inReach(player, player.serverLevel(), pos) || !player.getAbilities().mayBuild)
            throw new IllegalStateException("sablehorizon.controller.out_of_reach");
        if (!(NavigationAccess.entity(player.serverLevel(), pos) instanceof PilotBlockEntity block))
            throw new IllegalStateException("sablehorizon.controller.removed");
        var sub = NavigationAccess.subAt(player.serverLevel(), pos);
        if (sub == null) throw new IllegalStateException("sablehorizon.controller.assemble");
        // Two rail cabs can share one body. The pilot's controller must touch exactly
        // one of them. The one-cockpit contract for aircraft remains unchanged.
        net.minecraft.world.level.block.entity.BlockEntity cab=null;
        for(var side:net.minecraft.core.Direction.values()) {
            var be=NavigationAccess.entity(player.serverLevel(),pos.relative(side));
            if(be instanceof CockpitControl candidate && candidate.tuning().railway()
                    && NavigationAccess.subAt(player.serverLevel(),be.getBlockPos())==sub){
                if(cab!=null)throw new IllegalStateException("sablehorizon.controller.adjacent");
                cab=be;
            }
        }
        if(cab==null)cab=NavigationService.cockpit(sub);
        if (cab == null || NavigationAccess.subAt(player.serverLevel(), cab.getBlockPos()) != sub
                || pos.distManhattan(cab.getBlockPos()) != 1)
            throw new IllegalStateException("sablehorizon.controller.adjacent");
        var control = (CockpitControl) cab;
        if (control.tuning().railway()) {
            if (!com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable)
                throw new IllegalStateException("sablehorizon.mode.missing");
            if (!control.tuning().rail().editable(player) || player.isSpectator())
                throw new IllegalStateException("sablehorizon.rail.owner");
        } else if (!control.supportsNavigation() && !control.tuning().airplane()) throw new IllegalStateException("sablehorizon.controller.unavailable");
        var binding = NavigationData.get(player.serverLevel()).bindings.get(sub.getUniqueId());
        if (binding != null && !binding.owner.equals(player.getUUID()) && !player.hasPermissions(2))
            throw new IllegalStateException("sablehorizon.controller.owner");
        return new Connection(sub, cab.getBlockPos().immutable(), control, block);
    }
    // The player can reload standing on the seat, even if they saved while seated.
    // Only remount a vacant seat directly underfoot, behind this controller on this body.
    private static void seatPilot(ServerPlayer player, BlockPos pos, Connection link) {
        if (!link.control.tuning().airplane() || player.isPassenger() || player.isSpectator()
                || player.getAbilities().flying || pos.getY() != link.cab.getY()) return;
        var seat = pos.offset(pos.subtract(link.cab));
        var level = player.serverLevel();
        if (NavigationAccess.subAt(level,seat) != link.sub || !(level.getBlockState(seat).getBlock() instanceof SeatBlock)) return;
        var feet = link.sub.logicalPose().transformPosition(new org.joml.Vector3d(
                seat.getX()+.5, seat.getY()+.375, seat.getZ()+.5));
        if (player.distanceToSqr(feet.x,feet.y,feet.z) < .36 && !SeatBlock.isSeatOccupied(level,seat))
            SeatBlock.sitDown(level,seat,player);
    }
    public static void open(ServerPlayer player, BlockPos pos, boolean config) {
        try {
            var link = connect(player, pos);
            if (!config && player.containerMenu instanceof PilotMenu current && !current.config && current.pos.equals(pos)) {
                player.closeContainer();
                return;
            }
            if (!config) seatPilot(player, pos, link);
            player.openMenu(new SimpleMenuProvider((id, inventory, who) ->
                    new PilotMenu(id, inventory, pos, config, link.sub.getUniqueId(), link.cab, link.block,
                            link.control.tuning().mode()),
                    Component.translatable("block.sablehorizon.vehicle_controller")), buffer -> {
                buffer.writeBlockPos(pos);
                buffer.writeBoolean(config);
                buffer.writeNbt(snapshot(player, link));
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            player.displayClientMessage(Component.translatable(failure.getMessage()), true);
        }
    }
    private Connection validated(ServerPlayer player) {
        if (player != viewer || player.level() != openedLevel || !player.isAlive()) return null;
        try {
            var link = connect(player, pos);
            return link.control.tuning().mode()==openedMode && link.sub.getUniqueId().equals(vehicle)
                    && link.cab.equals(cabPos) && link.block == controller ? link : null;
        } catch (IllegalArgumentException | IllegalStateException invalid) { return null; }
    }
    @Override public boolean stillValid(Player player) {
        return !(player instanceof ServerPlayer server) || validated(server)!=null;
    }
    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    @Override public void removed(Player player) {
        releaseRail();
        if (activeCab != null) activeCab.stopPilot(session);
        super.removed(player);
    }
    public void action(ServerPlayer player, int action, String text, int value, int row) {
        if (player != viewer) return;
        boolean railInput=openedMode==TransportMode.RAIL && !config;
        long now = player.level().getGameTime();
        if (lastAction != now) { lastAction=now; actionsThisTick=modeChanges=adjustments=0; }
        // A short release can arrive with the previous heartbeat under jitter. Keep
        // the last input, while bounding validation work even under a packet flood.
        boolean director=(action==FLIGHT_MODE || action==ADJUST) && !config && openedMode==TransportMode.AIRPLANE;
        boolean rejoin=action==REJOIN && !config && openedMode==TransportMode.AIRPLANE;
        boolean flightInput=(action==INPUT || director || rejoin) && !config && openedMode==TransportMode.AIRPLANE;
        // A three-axis adjustment must not starve a key release or a return to manual.
        if(director && action==ADJUST){
            if(adjustments>=3)return;
            adjustments++;
        }else if(director){
            if(modeChanges>=2)return;
            modeChanges++;
        }else{
            if(actionsThisTick >= (flightInput || railInput?4:1))return;
            actionsThisTick++;
        }
        var link = validated(player);
        if (link==null){
            releaseRail();
            if(activeCab!=null)activeCab.stopPilot(session);
            engaged=false;
            return;
        }
        try {
            if(director || now>=advisoryUntil)error="";
            notice="";
            if (railInput) {
                if (action != INPUT || !text.isEmpty() || row != 0 || player.containerMenu != this)
                    throw new IllegalArgumentException("sablehorizon.rail.input");
                PilotInput.validateMask(value);
                int axis = (value & 1) - ((value >> 1) & 1);
                int requested = (value & 32) != 0 ? 0 : axis * ((value & 16) != 0 ? 1 : 3);
                if (requested == 0) railWaitForRelease = false;
                if (engaged && (now-lastInput>10 || railDrive == null || !railDrive.heldBy(this))) {
                    releaseRail();
                    engaged=false;
                    railWaitForRelease=requested!=0;
                }
                if (railWaitForRelease) throw new IllegalStateException("sablehorizon.rail.release");
                // A tap belongs to one fork only. Holding a key across heartbeats must
                // never arm a second fork. Allow preselection while standing still.
                int turn = ((value >> 3) & 1) - ((value >> 2) & 1);
                if (turn != 0 && turn != previousTurn) queuedTurn = turn;
                previousTurn = turn;
                if (requested==0 && !engaged && (value & 32)==0) return;
                railDrive = link.control.tuning().rail();
                railDrive.drive(player, (net.minecraft.world.level.block.entity.BlockEntity)link.control, requested, queuedTurn);
                if (requested != 0) queuedTurn = 0;
                engaged = requested != 0;
                lastInput = now;
                refresh(player,link);
                return;
            }
            if (openedMode == TransportMode.RAIL && action != SAVE_KEYS)
                throw new IllegalArgumentException("sablehorizon.rail.input");
            if(director && (!text.isEmpty() || (action==FLIGHT_MODE
                    ? row!=0 || value<0 || value>2 : value<0 || value>2 || (row!=1 && row!=-1))))
                throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
            // Selecting assist before the first W takes the same validated pilot
            // lease as a stick input. A mode packet never supplies a key mask.
            boolean takeOver=director && action==FLIGHT_MODE && value==0 && !engaged && link.control.airplane().director().scheduled();
            if(director && action==FLIGHT_MODE && value==0 && !engaged && !takeOver)return;
            boolean freshMode=director && action==FLIGHT_MODE && (value!=0 || takeOver) && !engaged;
            if (action == INPUT && !config || freshMode) {
                int mask=freshMode?0:value;
                boolean plane=link.control.tuning().airplane();
                if(plane)PilotInput.validatePlaneMask(mask);
                else PilotInput.validateMask(mask);
                if(plane && (row<0 || row>100))throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
                if (mask == 0 && !engaged && !freshMode) return;
                if (lastInput != Long.MIN_VALUE && now - lastInput > 10 && engaged) {
                    if (activeCab != null) activeCab.stopPilot(session);
                    engaged = false;
                    if (mask == 0) return;
                }
                if (!link.control.canPilot(session)) throw new IllegalStateException("sablehorizon.controller.occupied");
                var currentBinding = NavigationData.get(player.serverLevel()).bindings.get(vehicle);
                // R alone never takes an active flight off its timetable.
                if(plane && mask==PilotInput.REVERSE && !engaged &&
                        (link.control.airplane().director().scheduled() || currentBinding!=null && !currentBinding.paused))return;
                if (currentBinding != null && !currentBinding.paused)
                    NavigationService.pause(player.serverLevel(), vehicle, true);
                var markers = plane?NativeEngine.Layout.read(link.sub).markers():HeadingGuidance.scan(link.sub);
                if (markers.conflict()) throw new IllegalStateException("sablehorizon.controller.direction_conflict");
                Direction forward = markers.forward() == null
                        ? NavigationAccess.entity(player.serverLevel(), link.cab).getBlockState().getValue(CockpitBlock.FACING) : markers.forward();
                var binding = NavigationData.get(player.serverLevel()).bindings.get(vehicle);
                if (!plane) {
                    var tuning = link.control.tuning();
                    var settings = binding == null ? tuning.settings() : binding.route;
                    link.control.configureNavigation(settings.maxSpeed(), settings.maxAcceleration());
                    link.control.configureNavigationPid(tuning.effective(settings.pid()));
                }
                link.control.pilot(session, mask, forward);
                if(plane)link.control.airplane().setPowerLimit(session,row==0?100:row);
                activeCab = link.control;
                engaged = true;
                lastInput = now;
            }
            if(director){
                if(!engaged || activeCab!=link.control || now-lastInput>10 || !activeCab.piloted()
                        || !link.control.canPilot(session)){
                    if(activeCab!=null)activeCab.stopPilot(session);
                    engaged=false;
                    throw new IllegalStateException("sablehorizon.controller.occupied");
                }
                var drive=link.control.airplane();
                if(action==FLIGHT_MODE)drive.mode(session,value,openedLevel.getMinBuildHeight(),openedLevel.getMaxBuildHeight());
                else drive.adjust(session,value,row);
            } else if (rejoin) {
                var b=NavigationData.get(player.serverLevel()).bindings.get(vehicle);
                if(b==null || b.airline==null || !b.paused || !text.isEmpty() || row!=0 || value!=0
                        || !link.control.canPilot(session) || link.control.airplane().keys()!=0)
                    throw new IllegalStateException("sablehorizon.controller.invalid_route");
                NavigationService.resumeFrom(player.serverLevel(),vehicle,b.next);
                activeCab=null;engaged=false;
                notice="sablehorizon.controller.resumed";
            } else if (action == SAVE_KEYS && config) {
                String[] values = text.split(",", -1);
                if (values.length != 8) throw new IllegalArgumentException("sablehorizon.controller.invalid_keys");
                int[] keys = Arrays.stream(values).mapToInt(Integer::parseInt).toArray();
                link.block.keys(keys);
                notice = "sablehorizon.controller.saved";
            } else if (action == RESUME && config && (link.control.supportsNavigation() || link.control.tuning().airplane())) {
                if (!link.control.canPilot(session)) throw new IllegalStateException("sablehorizon.controller.occupied");
                NavigationService.resumeFrom(player.serverLevel(), vehicle, value);
                player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.8f, 1.4f);
                notice = "sablehorizon.controller.resumed";
            } else if(action!=INPUT || config)throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        } catch (IllegalArgumentException | IllegalStateException failure) {
            if (railInput) {
                releaseRail();
                railWaitForRelease = true;
            }
            if(director || rejoin){
                // An unavailable cruise mode must not drop the controls on approach.
                advisoryUntil=now+40;
            }else{
                if (activeCab != null) activeCab.stopPilot(session);
                engaged = false;
            }
            error = failure.getMessage() == null ? "sablehorizon.controller.failed" : failure.getMessage();
        }
        if (director || !flightInput || !error.isEmpty() || lastSnapshot!=now) refresh(player,link);
    }
    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (!(viewer instanceof ServerPlayer player)) return;
        var link = validated(player);
        if (link==null) {
            releaseRail();
            if (activeCab != null) activeCab.stopPilot(session);
            return;
        }
        long now = player.level().getGameTime();
        if (engaged && now - lastInput > 10) {
            if (openedMode==TransportMode.RAIL) { releaseRail(); railWaitForRelease = true; }
            if (activeCab != null) activeCab.stopPilot(session);
            engaged = false;
        }
        if (lastSnapshot == Long.MIN_VALUE || now - lastSnapshot >= (openedMode!=TransportMode.AIRSHIP && !config?3:10)) refresh(player,link);
    }
    private void refresh(ServerPlayer player,Connection link) {
        try {
            var next = snapshot(player,link);
            next.putString("Error", error);
            next.putString("Notice", notice);
            next.putBoolean("Engaged", engaged);
            if (!next.equals(display)) {
                display = next;
                PacketDistributor.sendToPlayer(player, new NavigationNetwork.Snapshot(containerId, next));
            }
            lastSnapshot = player.level().getGameTime();
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            if (activeCab != null) activeCab.stopPilot(session);
        }
    }
    private static CompoundTag snapshot(ServerPlayer player, Connection link) {
        var out = new CompoundTag();
        out.putIntArray("Keys", link.block.keys());
        link.control.tuning().mode().save(out);
        if(link.control.tuning().railway())
            link.control.tuning().rail().describe(player,(net.minecraft.world.level.block.entity.BlockEntity)link.control,out);
        if(link.control.tuning().airplane()){
            var plane=link.control.airplane();
            plane.dynamics().instruments(out);
            plane.director().describe(out);
            out.putInt("Power",(int)Math.round(100*plane.power()));
            out.putBoolean("Reverse",plane.reversing());
            out.putDouble("Longitudinal",plane.dynamics().forwardSpeed());
            out.putInt("PowerLimit",plane.limit());
            if (plane.powered() && "NO_ENABLED_ENGINES".equals(plane.telemetry().state())) out.putBoolean("NoThrust",true);
            out.putDouble("LeftThrust",plane.left());
            out.putDouble("RightThrust",link.control.airplane().right());
        }
        out.putString("Vehicle", NavigationService.vehicleName(link.sub));
        var data = NavigationData.get(player.serverLevel());
        var binding = data.bindings.get(link.sub.getUniqueId());
        var rows = new ListTag();
        if (binding != null) {
            if(binding.airline!=null)binding.airline.describe(out,data,binding);
            out.putInt("Next", binding.next);
            out.putBoolean("Paused", binding.paused);
            out.putString("State", binding.status);
            for (var stop : binding.route.stops()) {
                var row = new CompoundTag();
                var station = data.stations.get(stop.station());
                row.putString("Name", station == null ? "?" : station.name());
                rows.add(row);
            }
        }
        out.put("Stops", rows);
        return out;
    }
}
