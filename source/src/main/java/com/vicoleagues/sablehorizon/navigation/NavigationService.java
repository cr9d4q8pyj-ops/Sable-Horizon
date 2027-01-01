package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.AirlineFlight;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;

/** Metadata and navigation only: no chunk loading, world entity ticks, or body teleportation. */
public final class NavigationService {
    private static final java.util.Map<ServerLevel,Boolean> OBSERVED=new java.util.WeakHashMap<>();
    public static final double POSITION_TOLERANCE=1.0, SPEED_TOLERANCE=0.2;
    public static final double ATTITUDE_TOLERANCE=Math.toRadians(1);
    private NavigationService() {}
    public static String vehicleName(ServerSubLevel sub) {
        String name = sub.getName();
        return name == null || name.isBlank() ? "载具 " + sub.getUniqueId().toString().substring(0, 8) : name.substring(0, Math.min(128, name.length()));
    }
    public static Vector3d cockpitPosition(ServerSubLevel sub, BlockEntity cab) {
        var p=cab.getBlockPos();
        return sub.logicalPose().transformPosition(new Vector3d(p.getX()+0.5,p.getY()+0.5,p.getZ()+0.5));
    }
    public static BlockEntity cockpit(ServerSubLevel sub) {
        BlockEntity result=null;int count=0;
        for(var holder:sub.getPlot().getLoadedChunks()) for(var entity:holder.getChunk().getBlockEntities().values()) {
            if(++count>4096) throw new IllegalStateException("结构超过导航扫描预算");
            if(entity instanceof CockpitControl&&!entity.isRemoved()) {
                if(result!=null) throw new IllegalStateException("一个物理结构只能有一个驾驶室");
                result=entity;
            }
        }
        return result;
    }
    /** Old saves only had a flight snapshot on the binding. Import it even when paused or unbinding. */
    private static void migrate(BlockEntity cab, NavigationData.Binding binding) {
        if (binding == null || !(cab instanceof CockpitControl control) || control.tuning().configured()) return;
        if (binding.airline == null ? !control.tuning().airship() : !control.tuning().airplane()) return;
        control.tuning().remember(binding.route,false);
        cab.setChanged();
    }
    public static void bind(ServerLevel level, ServerSubLevel sub, UUID owner, UUID schedule, NavigationRoute route) {
        bind(level,sub,owner,schedule,route,false);
    }
    static void bind(ServerLevel level, ServerSubLevel sub, UUID owner, UUID schedule, NavigationRoute route, boolean automaticHeight) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("只能在服务器线程绑定");
        var data=NavigationData.get(level);String dimension=level.dimension().location().toString();
        var mode=ModeRules.routeMode(data,route.stops());
        var cab=cockpit(sub);
        if(cab instanceof CockpitControl control) {
            if(mode!=null && mode!=control.tuning().mode()) throw new IllegalArgumentException("驾驶室与时刻表模式不匹配");
            if(mode!=TransportMode.AIRPLANE)control.tuning().mode().requireAirship();
            migrate(cab,data.bindings.get(sub.getUniqueId()));
            var tuning=control.tuning();
            int derived=tuning.configured() && tuning.automaticHeight()
                    ? ModeRules.editedRoute(data,NavigationRoute.EMPTY,route.stops()).cruiseHeight() : route.cruiseHeight();
            route=tuning.resolve(route,derived);
        }
        if(mode==TransportMode.AIRPLANE){
            if(!(cab instanceof CockpitControl))throw new IllegalStateException("请先安装飞机驾驶室");
            AirlineFlight.check(data,dimension,route);
        }else if(mode!=null)mode.requireAirship();
        if(!data.valid(dimension,route)) throw new IllegalStateException("需两个不同位置的同维度有效站点，巡航 Y 不低于各站停靠高度");
        if(!data.bindings.containsKey(sub.getUniqueId())&&data.bindings.size()>=NavigationData.MAX_BINDINGS) throw new IllegalStateException("绑定数量已达上限");
        for(var member:SubLevelHelper.getLoadingDependencyChain(sub)) if(!member.getUniqueId().equals(sub.getUniqueId())&&data.bindings.containsKey(member.getUniqueId())) {
            throw new IllegalStateException("关联组已有导航绑定，请先解除");
        }
        if(HeadingGuidance.scan(sub).conflict())throw new IllegalStateException("看这里方向冲突：请让所有箭头指向同一前方");
        var binding=new NavigationData.Binding(sub.getUniqueId(),owner,schedule,dimension,route);
        if(mode==TransportMode.AIRPLANE)binding.airline=AirlineFlight.begin(data,binding,sub,cab);
        if(cab instanceof CockpitControl control) control.stopCockpit();
        binding.vehicleName = vehicleName(sub);
        binding.orientation.set(HeadingGuidance.upright(sub.logicalPose().orientation()));
        var initial=cab==null?new Vector3d(sub.logicalPose().position()):cockpitPosition(sub,cab);
        binding.x=initial.x;binding.y=initial.y;binding.z=initial.z;
        var previous=data.bindings.put(binding.vehicle,binding);
        // Rebinding a parked hull must not open its occupied berth to a second ship.
        if(previous!=null && binding.airline==null)binding.berth=previous.berth;
        try { RetentionManager.anchor(sub); }
        catch(RuntimeException failure) { if(previous==null)data.bindings.remove(binding.vehicle);else data.bindings.put(previous.vehicle,previous); throw failure; }
        if(cab instanceof CockpitControl control && !control.tuning().configured()) {
            control.tuning().remember(route,automaticHeight);
            cab.setChanged();
        }
        data.setDirty();
    }
    public static boolean isDocked(ServerLevel level, NavigationData.Binding binding, UUID stationId) {
        if (binding.route.stops().get(binding.next).waypoint()||!binding.route.stops().get(binding.next).station().equals(stationId)) return false;
        var station = NavigationData.get(level).stations.get(stationId);
        var raw = SubLevelContainer.getContainer(level).getSubLevel(binding.vehicle);
        if (station == null || !(raw instanceof ServerSubLevel sub)) return false;
        var cab = cockpit(sub);
        if (cab == null) return false;
        if(binding.airline!=null)return binding.airline.docked(binding,station,sub,(CockpitControl)cab);
        var point = cockpitPosition(sub, cab);
        var handle = RigidBodyHandle.of(sub);
        var omega = handle.getAngularVelocity(new Vector3d());
        var center = sub.logicalPose().transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
        var velocity = omega.cross(new Vector3d(point).sub(center), new Vector3d())
                .add(handle.getLinearVelocity(new Vector3d()));
        return point.distance(station.target()) <= POSITION_TOLERANCE
                && velocity.length() <= SPEED_TOLERANCE && omega.length() <= 0.05
                && HeadingGuidance.error(sub.logicalPose().orientation(), binding.orientation) <= ATTITUDE_TOLERANCE;
    }

    public static void resumeFrom(ServerLevel level, UUID vehicle, int stop) {
        var data = NavigationData.get(level);
        var binding = data.bindings.get(vehicle);
        if (binding == null || stop < 0 || stop >= binding.route.stops().size()
                || binding.stopped() || !data.valid(binding.dimension, binding.route))
            throw new IllegalStateException("sablehorizon.controller.invalid_route");
        if(binding.airline!=null){
            binding.airline.resume(level,data,binding,stop);
            resetPause(level,binding,false);
            return;
        }
        pause(level, vehicle, false);
        binding.next = stop;
        binding.destination = null;
        binding.headingStop = -1;
        binding.headingPhase = null;
        binding.status = "CLIMBING";
        data.setDirty();
    }

    public static void unbind(ServerLevel level, UUID vehicle) {
        try {
            var sub=SubLevelContainer.getContainer(level).getSubLevel(vehicle);
            if(sub instanceof ServerSubLevel serverSub) {
                var cab=cockpit(serverSub);
                migrate(cab,NavigationData.get(level).bindings.get(vehicle));
                if(cab instanceof CockpitControl control)control.stopCockpit();
            }
        } catch(RuntimeException failure) {
            SableHorizon.LOG.warn("Could not stop cockpit cleanly while unbinding {}",vehicle,failure);
        } finally {
            NavigationData.get(level).removeBinding(vehicle);
            RetentionManager.unanchor(level,vehicle);
        }
    }
    public static void cockpitRemoved(ServerLevel level, UUID vehicle) { NavigationData.get(level).removeBinding(vehicle);RetentionManager.unanchor(level,vehicle); }
    public static void pause(ServerLevel level,UUID vehicle,boolean paused) {
        var data=NavigationData.get(level);var binding=data.bindings.get(vehicle);
        if(binding==null)throw new IllegalStateException("载具没有导航绑定");
        if(!paused && binding.airline!=null){
            if(binding.paused)resumeFrom(level,vehicle,binding.next);
            return;
        }
        resetPause(level,binding,paused);
    }
    private static void resetPause(ServerLevel level,NavigationData.Binding binding,boolean paused){
        var data=NavigationData.get(level);
        var raw=SubLevelContainer.getContainer(level).getSubLevel(binding.vehicle);
        if(raw instanceof ServerSubLevel sub&&cockpit(sub) instanceof CockpitControl control)control.stopCockpit();
        if(binding.airline!=null && paused)binding.airline.suspend(binding);
        binding.paused=paused;binding.bestError=Double.POSITIVE_INFINITY;binding.stalled=0;binding.stable=0;binding.waited=0;
        binding.terrain.reset();binding.recovery.clear();binding.queueSince=Long.MAX_VALUE;
        if(!paused)binding.flight.restart();data.setDirty();
    }
    public static void tick(ServerLevel level) {
        if(!level.tickRateManager().runsNormally()) return;
        observe(level);
        if(level.getGameTime()%20==0)RadarContacts.get(level.getServer()).sample(level);
        var data=NavigationData.get(level);
        BerthManager.refresh(level,data);
        boolean restored=false;
        for(var binding:List.copyOf(data.bindings.values())) {
            if(!binding.dimension.equals(level.dimension().location().toString())) continue;
            try {
                if(binding.airline==null&&!data.validAirship(binding.dimension,binding.route)&&!binding.stopped()) { binding.fault="INVALID_ROUTE";binding.status="STOPPED";data.setDirty(); }
                var container=SubLevelContainer.getContainer(level);
                var raw=container.getSubLevel(binding.vehicle);
                ServerSubLevel sub=raw instanceof ServerSubLevel s?s:null;
                if(sub==null) {
                    var frozen=RetentionManager.entries(level).stream().filter(e->e.id.equals(binding.vehicle)&&e.frozenReason!=null).findFirst();
                    if(frozen.isPresent()) { binding.fault=frozen.get().frozenReason;binding.status="STOPPED";data.setDirty();continue; }
                    if(binding.airline!=null){
                        binding.airline.unloaded(data,binding);
                        if(!binding.airline.flyOffline(binding)){
                            binding.status=binding.stopped()?"STOPPED":binding.paused?"PAUSED":"UNLOADED";
                            continue;
                        }
                    }
                    if(!binding.stopped()&&!binding.attemptedRestore&&binding.pointer!=null&&!restored&&data.eligible(level,binding.vehicle)) {
                        binding.attemptedRestore=true;restored=true;
                        container.getHoldingChunkMap().snatchAndLoad(binding.pointer,binding.vehicle);
                        raw=container.getSubLevel(binding.vehicle);
                    }
                    sub=raw instanceof ServerSubLevel s?s:null;
                    if(sub==null) { binding.status=binding.stopped()?"STOPPED":"UNLOADED";continue; }
                }
                update(level,data,binding,sub);
            } catch(RuntimeException failure) {
                binding.status="STOPPED";binding.fault=failure.getMessage()==null?"NAVIGATION_ERROR":failure.getMessage();
                if(binding.fault.length()>128)binding.fault=binding.fault.substring(0,128);
                data.setDirty();SableHorizon.LOG.warn("Navigation stopped for {}: {}",binding.vehicle,binding.fault);
            }
        }
    }
    private static void observe(ServerLevel level) {
        if(OBSERVED.putIfAbsent(level,true)!=null)return;
        SubLevelContainer.getContainer(level).addObserver(new dev.ryanhcode.sable.api.sublevel.SubLevelObserver() {
            @Override public void onSubLevelRemoved(dev.ryanhcode.sable.sublevel.SubLevel sub,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason reason) {
                if(reason==dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED) {
                    NavigationData.get(level).removeBinding(sub.getUniqueId());
                    RadarContacts.get(level.getServer()).remove(sub.getUniqueId());
                }else if(sub instanceof ServerSubLevel serverSub)RadarContacts.get(level.getServer()).remember(serverSub);
            }
        });
    }
    public static void clear(Object level) { OBSERVED.remove(level); }
    public static void clearAll() { OBSERVED.clear(); }
    private static void update(ServerLevel level, NavigationData data, NavigationData.Binding b, ServerSubLevel sub) {
        if(b.airline==null&&!data.validAirship(b.dimension,b.route)) { b.fault="INVALID_ROUTE"; }
        var cab=cockpit(sub);
        var point=cab==null?new Vector3d(sub.logicalPose().position()):cockpitPosition(sub,cab);
        if(cab instanceof CockpitControl c && !(b.airline==null?c.tuning().airship():c.tuning().airplane())) b.fault="CONTROL_UNAVAILABLE";
        else migrate(cab,b);
        b.sampleTick = level.getGameTime();
        b.actualOrientation.set(sub.logicalPose().orientation());
        b.vehicleName = vehicleName(sub);
        b.x=point.x;b.y=point.y;b.z=point.z;
        if(level.getGameTime()%20==0)data.setDirty();
        if(b.stopped()) {
            if(!b.outputStopped&&cab instanceof CockpitControl control)control.stopCockpit();
            b.outputStopped=true;
            b.status="STOPPED";return;
        }
        var retained=RetentionManager.entries(level).stream().filter(e->e.id.equals(b.vehicle)).findFirst().orElse(null);
        if(retained!=null&&retained.frozenReason!=null) { b.fault=retained.frozenReason;b.status="STOPPED";data.setDirty();return; }
        if(retained==null) RetentionManager.anchor(sub);
        if(sub.getLastSerializationPointer()!=null) b.pointer=sub.getLastSerializationPointer();
        if(b.paused) {
            b.status="PAUSED";
            // Migrate older saves which persisted a paused flight but no standby target.
            if(cab instanceof CockpitControl standby&&standby.supportsNavigation()&&!standby.animationWorking()){
                for(var side:net.minecraft.core.Direction.values())if(NavigationAccess.entity(level,cab.getBlockPos().relative(side)) instanceof com.vicoleagues.sablehorizon.control.PilotBlockEntity){
                    standby.holdPosition(point,HeadingGuidance.upright(sub.logicalPose().orientation()));break;
                }
            }
            return;
        }
        if(cab==null) { b.status="NO_COCKPIT";return; }
        var control=(CockpitControl)cab;
        if(b.airline!=null){
            b.airline.update(level,data,b,sub,cab);
            return;
        }
        if(!control.supportsNavigation()) { b.status="CONTROL_UNAVAILABLE";return; }
        if(b.headingScan==Long.MIN_VALUE||level.getGameTime()-b.headingScan>=20){
            var markers=HeadingGuidance.scan(sub);b.headingScan=level.getGameTime();
            if(markers.conflict()){
                if(!b.headingBlocked)control.stopCockpit();b.headingBlocked=true;
            }else{
                if(b.headingBlocked||b.forward!=markers.forward()){
                    b.flight.restart();b.headingStop=-1;b.headingPhase=null;b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;
                    b.orientation.set(HeadingGuidance.upright(sub.logicalPose().orientation()));data.setDirty();
                }
                b.forward=markers.forward();b.headingBlocked=false;
            }
        }
        if(b.headingBlocked){b.status="DIRECTION_CONFLICT";return;}
        var stop=b.route.stops().get(b.next);
        var station=data.stations.get(stop.station());
        boolean destinationChanged=b.destination!=null&&!b.destination.settings().equals(station.settings());
        if(destinationChanged){
            b.terrain.reset();
            b.flight.restart();b.headingStop=-1;b.headingPhase=null;b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;
            b.orientation.set(HeadingGuidance.upright(sub.logicalPose().orientation()));data.setDirty();
        }
        b.destination=station;
        var handle=RigidBodyHandle.of(sub);
        var omega=handle.getAngularVelocity(new Vector3d());
        var massCenter=sub.logicalPose().transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
        var velocity=omega.cross(new Vector3d(point).sub(massCenter),new Vector3d()).add(handle.getLinearVelocity(new Vector3d()));
        var observed=b.arrivalMotion.sample(point,sub.logicalPose().orientation(),level.getGameTime(),velocity,omega);
        b.speed = observed.velocity().length();
        control.observeNavigationMotion(observed.velocity(),observed.omega());
        boolean wasRecovering=b.recovery.active();
        b.recovery.tick(point,observed.velocity(),sub.logicalPose().orientation(),observed.omega());
        if(wasRecovering!=b.recovery.active()){
            b.flight.resetStability();b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;data.setDirty();
        }
        if(b.recovery.active()){
            recover(control,b);return;
        }
        // Braking and terrain interception may return before the regular navigation update.
        control.configureNavigation(AirshipSpeed.command(b.route.maxSpeed(b.next),b.speed,b.route.maxAcceleration()),b.route.maxAcceleration());
        control.configureNavigationPid(control.tuning().effective(b.route.pid()));
        int cruiseHeight=b.route.cruiseHeight(b.next);
        double approachDistance=Math.hypot(point.x-station.target().x,point.z-station.target().z);
        BerthManager.clearDeparture(data,b,station,sub);
        boolean needsBerth=!stop.waypoint()&&b.flight.phase()!=FlightLeg.Phase.CLIMBING&&b.flight.phase()!=FlightLeg.Phase.ALIGNING_DEPARTURE
                &&(b.flight.phase()!=FlightLeg.Phase.CRUISING||approachDistance<=64&&(b.berth==null||b.berth.equals(station.id())||approachDistance<8));
        boolean wasQueued=b.queueSince!=Long.MAX_VALUE;
        if((needsBerth||wasQueued)&&!BerthManager.request(data,b,station,level.getGameTime())){
            var holding=BerthManager.holdingPoint(data,b,station);
            b.status="WAITING_BERTH";b.error=point.distance(holding);b.stalled=0;b.bestError=Double.POSITIVE_INFINITY;
            b.terrain.plan(level,b,sub.boundingBox(),point,holding,true);
            if(b.terrain.intercept(b,control))return;
            holding.y=Math.max(holding.y,b.terrain.cruise);
            control.navigateTo(holding,HeadingGuidance.upright(sub.logicalPose().orientation()));return;
        }
        if(wasQueued&&b.queueSince==Long.MAX_VALUE){b.flight.restart();b.headingStop=-1;b.headingPhase=null;b.stalled=0;data.setDirty();}
        b.terrain.plan(level,b,sub.boundingBox(),point,station.target(),false);
        if(b.terrain.intercept(b,control))return;
        cruiseHeight=b.terrain.cruise;
        boolean orientationChanged=orient(b,station,point);
        double angularError=HeadingGuidance.error(sub.logicalPose().orientation(),b.orientation);
        var step=b.flight.tick(point,observed.velocity(),observed.omega(),cruiseHeight,station.target(),stop.waitTicks(),
                b.forward!=null,angularError,stop.waypoint(),!stop.waitForSignal()||DepartureSignal.powered(level,station));
        b.status=step.status();b.waited=b.flight.waited();b.error=point.distance(step.target());
        orientationChanged|=orient(b,station,point);
        angularError=HeadingGuidance.error(sub.logicalPose().orientation(),b.orientation);
        if(step.phaseChanged()) { b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;data.setDirty(); }
        double progressError=Math.max(Math.max(b.error,angularError*4),Math.max(b.speed,observed.omega().length()*4));
        boolean atTarget=b.flight.settled(point,observed.velocity(),observed.omega(),cruiseHeight,station.target(),angularError);
        // Briefly touching the tolerance envelope must not hide endless oscillation.
        // A completed phase resets this above; stable station waiting is genuine progress too.
        if((b.status.equals("AT_STATION")||b.status.equals("WAITING_SIGNAL"))||progressError<b.bestError-0.01) { b.bestError=progressError;b.stalled=0; } else b.stalled++;
        if(b.stalled>1200&&!atTarget) {
            b.recovery.start(point,sub.logicalPose().orientation());b.flight.resetStability();
            b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;recover(control,b);data.setDirty();return;
        }
        if(step.arrived()) {
            // Arrival visuals only touch already loaded stations. Occupancy owns redstone output.
            var entity=NavigationAccess.entity(level,station.pos());
            if(entity instanceof com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity info)info.vehicleArrived(station.id());
            data.setDirty();
        }
        if(step.departed()) {
            b.next=(b.next+1)%b.route.stops().size();b.flight.restart();b.queueSince=Long.MAX_VALUE;b.waited=0;
            b.headingStop=-1;b.headingPhase=null;b.destination=null;
            b.bestError=Double.POSITIVE_INFINITY;b.stalled=0;b.status="CLIMBING";data.setDirty();
        }
        if(step.departed())b.terrain.reset();
        if(!step.departed()&&b.terrain.park(b,control))return;
        if(b.terrain.landing&&b.flight.phase()==FlightLeg.Phase.DESCENDING)b.status="LANDING";
        if(!step.departed()&&b.terrain.cruise>b.route.cruiseHeight(b.next)&&b.status.equals("CLIMBING"))b.status="AVOIDING_TERRAIN";
        if(wasRecovering||step.phaseChanged()||step.departed()||orientationChanged||destinationChanged||level.getGameTime()%5==0) {
            var target=b.flight.target(point,step.departed()?b.route.cruiseHeight(b.next):cruiseHeight,data.stations.get(b.route.stops().get(b.next).station()).target());
            if(!step.departed()&&b.terrain.landing)target.y-=.12;
            control.navigateTo(target,b.orientation);
        }
    }
    private static void recover(CockpitControl control,NavigationData.Binding binding){
        binding.status="RECOVERING";
        binding.error=new Vector3d(binding.x,binding.y,binding.z).distance(binding.recovery.target());
        // Temporary conservative gains never overwrite either saved PD source.
        control.configureNavigationPid(NavigationPidSettings.DEFAULT);
        // Restrict return speed, but retain the configured braking budget while the hull is drifting.
        control.configureNavigation(FlightLimits.cap(binding.route.maxSpeed(binding.next),1),binding.route.maxAcceleration());
        control.navigateTo(binding.recovery.target(),binding.recovery.orientation());
    }
    private static boolean orient(NavigationData.Binding binding,NavigationData.Station station,org.joml.Vector3dc point){
        var phase=binding.flight.phase();
        if(binding.forward==null||binding.headingStop==binding.next&&binding.headingPhase==phase)return false;
        // Turns are entered only after reaching their holding point. Climb keeps
        // the previous station heading; descent keeps the arrival heading.
        switch(phase){
            case ALIGNING_DEPARTURE -> binding.orientation.set(HeadingGuidance.orientation(binding.forward,station.target().sub(point),binding.orientation));
            case ALIGNING_ARRIVAL -> binding.orientation.set(HeadingGuidance.orientation(binding.forward,station.settings().heading(),binding.orientation));
            case CRUISING -> {
                // A restored cruising leg may not have a cached phase yet.
                if(binding.headingPhase==null)binding.orientation.set(HeadingGuidance.orientation(binding.forward,station.target().sub(point),binding.orientation));
            }
            case DESCENDING,HOLDING -> {
                if(binding.headingPhase==null)binding.orientation.set(HeadingGuidance.orientation(binding.forward,station.settings().heading(),binding.orientation));
            }
            case CLIMBING -> { }
        }
        binding.headingStop=binding.next;binding.headingPhase=phase;return true;
    }
}
