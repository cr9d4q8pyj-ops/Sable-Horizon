package com.vicoleagues.sablehorizon.compat.flight;

import ace.flight.api.IFCCThruster;
import ace.flight.physics.AllocationResult;
import ace.flight.physics.FlightPhysicsController;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.ThrustFeedback;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import ace.flight.api.WrenchContributor;
import ace.flight.block.FlightControlComputerBlockEntity;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.CockpitTelemetry;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Uses upstream's allocator and engine adapters; never applies an extra body force. */
public final class FlightCockpit extends FlightControlComputerBlockEntity implements CockpitControl, WrenchContributor {
    private final com.vicoleagues.sablehorizon.cockpit.CockpitTuning tuning = new com.vicoleagues.sablehorizon.cockpit.CockpitTuning();
    @Override public com.vicoleagues.sablehorizon.cockpit.CockpitTuning tuning() { return tuning; }
    private final List<Engine> detected = new ArrayList<>();
    private final List<Engine> claimed = new ArrayList<>();
    private long sampled = Long.MIN_VALUE;
    private long scanned = Long.MIN_VALUE;
    private long deadline;
    private java.util.UUID pilotSession;
    private boolean holding;
    private org.joml.Vector3d holdTarget;
    private org.joml.Quaterniond holdOrientation;
    private boolean restoreStandby;
    private final com.vicoleagues.sablehorizon.navigation.PoseMotion standbyMotion=new com.vicoleagues.sablehorizon.navigation.PoseMotion();
    private final ThrustFeedback thrustFeedback = new ThrustFeedback();
    private AllocationResult lastDiagnosticSample;
    private boolean markerReference;
    private double[] requestedForce = new double[3], requestedTorque = new double[3];
    private String state = "WAITING";
    private CockpitTelemetry clientTelemetry = CockpitTelemetry.INITIAL;
    private HoverController navigation;
    private double navigationSpeed=6,navigationAcceleration=5;
    private com.vicoleagues.sablehorizon.navigation.NavigationPidSettings navigationPid=com.vicoleagues.sablehorizon.navigation.NavigationPidSettings.DEFAULT;
    private static final int MAX_ACTORS = 4096, MAX_ENGINES = 128;

    @SuppressWarnings({"unchecked", "rawtypes"})
    public FlightCockpit(BlockPos pos, BlockState block) {
        super((BlockEntityType) CockpitContent.CAB_ENTITY.get(), pos, block);
        working = false;
        considerGravity = false;
        sonicBoomEnabled = false;
    }

    private ServerSubLevel parent() {
        if (!(level instanceof ServerLevel server)) return null;
        var container = SubLevelContainer.getContainer(server);
        if (!container.inBounds(worldPosition)) return null;
        var plot = container.getPlot(new ChunkPos(worldPosition));
        return plot != null && plot.getSubLevel() instanceof ServerSubLevel sub ? sub : null;
    }

    @Override public void sable$tick(ServerSubLevel sub) { cockpitTick(); }
    @Override public void cockpitTick() {
        if (!(level instanceof ServerLevel) || sampled == level.getGameTime()) return;
        boolean continuous = sampled == level.getGameTime() - 1;
        sampled = level.getGameTime();
        int previousHints = thrustFeedback.visible();
        boolean previousReference = markerReference;
        if (!continuous) thrustFeedback.clear();
        if (working && sampled >= deadline) {
            if (pilotSession != null) stopPilot(pilotSession);
            else stopCockpit();
        }
        boolean needsScan = scanned == Long.MIN_VALUE || sampled - scanned >= 20;
        if (needsScan) scan();
        if (restoreStandby) {
            var target = new org.joml.Vector3d(holdTarget);
            var orientation = new org.joml.Quaterniond(holdOrientation);
            try { holdPosition(target, orientation); }
            catch (RuntimeException failure) {
                stopCockpit();
                SableHorizon.LOG.warn("Could not restore cockpit standby at {}", worldPosition, failure);
            }
        }
        if(navigation!=null&&(holding||pilotSession!=null)){
            var sub=parent();
            if(sub!=null){
                var handle=RigidBodyHandle.of(sub);var omega=handle.getAngularVelocity(new org.joml.Vector3d());
                var point=com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitPosition(sub,this);
                var center=sub.logicalPose().transformPosition(FlightPhysicsController.getMassCenter(sub));
                var velocity=omega.cross(new org.joml.Vector3d(point).sub(center),new org.joml.Vector3d()).add(handle.getLinearVelocity(new org.joml.Vector3d()));
                navigation.motion(standbyMotion.sample(point,sub.logicalPose().orientation(),sampled,velocity,omega).velocity());
            }
        }
        updateThrustFeedback();
        if (needsScan || previousHints != thrustFeedback.visible()
                || thrustFeedback.visible() != 0 && previousReference != markerReference) syncTelemetry();
    }

    private void updateThrustFeedback() {
        AllocationResult result = getLastResult();
        if (!working || workDryRun || result == null || result == lastDiagnosticSample) {
            thrustFeedback.clear();
            lastDiagnosticSample = result;
            return;
        }
        lastDiagnosticSample = result;
        ServerSubLevel sub = parent();
        if (sub == null) {
            thrustFeedback.clear();
            return;
        }
        var binding = NavigationData.get(sub.getLevel()).bindings.get(sub.getUniqueId());
        markerReference = navigation != null && binding != null && binding.forward != null && !binding.headingBlocked;
        Direction front = markerReference ? binding.forward : getBlockState().getValue(CockpitBlock.FACING);
        thrustFeedback.sample(front, FlightPhysicsController.getMass(sub), FlightPhysicsController.getInertiaTensor(sub),
                result.targetForce(), result.actualForce(), result.targetTorque(), result.actualTorque());
    }

    private void scan() {
        scanned = level.getGameTime();
        ServerSubLevel sub = parent();
        if (sub == null) { stopCockpit(); detected.clear(); state = "NOT_ASSEMBLED"; return; }
        List<Engine> next = new ArrayList<>();
        int actors = 0;
        if (sub.getPlot().getLoadedChunks().size() > 512) { stopCockpit(); detected.clear(); state = "SCAN_BUDGET_EXCEEDED"; return; }
        // Gas providers need not implement Sable's physics-actor interface.
        // Enumerate already loaded Plot chunks; never ask the world for chunks.
        for (var holder : sub.getPlot().getLoadedChunks()) for (var entity : holder.getChunk().getBlockEntities().values()) {
            if (++actors > MAX_ACTORS) { stopCockpit(); detected.clear(); state = "SCAN_BUDGET_EXCEEDED"; return; }
            if (!entity.isRemoved()
                    && (entity instanceof SmartVectorThrusterBlockEntity || entity instanceof IFCCThruster)) {
                if (entity instanceof SmartVectorThrusterBlockEntity smart && smart.isClusterMember()) continue;
                next.add(new Engine(entity));
                if (next.size() > MAX_ENGINES) { stopCockpit(); detected.clear(); state = "ENGINE_LIMIT_EXCEEDED"; return; }
            }
        }
        if (working && (claimed.stream().anyMatch(e -> e.entity.isRemoved() || !e.ownedBy(worldPosition))
                || !java.util.Set.copyOf(next.stream().map(Engine::entity).toList()).equals(java.util.Set.copyOf(detected.stream().map(Engine::entity).toList())))) {
            stopCockpit();
            state = "ENGINE_LAYOUT_CHANGED";
        }
        detected.clear(); detected.addAll(next);
        // A saved link never authorizes restoring a live command after restart.
        if (!working) for (Engine engine : detected) if (engine.ownedBy(worldPosition)) engine.release();
    }

    @Override public void requestWrench(double[] force, double[] torque) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) throw new IllegalStateException("只能在服务器线程控制");
        validate(force); validate(torque);
        scan();
        if (parent() == null) throw new IllegalStateException("请先把驾驶室装配到物理结构上");
        if (state.endsWith("EXCEEDED")) throw new IllegalStateException(state);
        stopCockpit();
        try {
            for (Engine engine : detected) {
                claim(engine);
            }
            if (claimed.isEmpty()&&detected.stream().noneMatch(e->!com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(e.entity))) throw new IllegalStateException("没有可接管的推进器，可能已被其他控制器占用");
            addController(worldPosition);
            requestedForce = force.clone(); requestedTorque = torque.clone();
            deadline = level.getGameTime() + 100;
            mode = 0; workDryRun = false; considerGravity = false;
            setWorking(true);
            state = claimed.isEmpty()?"NO_ENABLED_ENGINES":"CONTROLLED";
            syncTelemetry();
        } catch (RuntimeException failure) { stopCockpit(); throw failure; }
    }

    private void claim(Engine engine){
        if(!com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(engine.entity)||engine.busy()&&!engine.ownedBy(worldPosition))return;
        if(claimed.stream().anyMatch(e->e.entity==engine.entity))return;
        engine.link(worldPosition);
        if(!engine.ownedBy(worldPosition))return;
        try{addThruster(engine.entity.getBlockPos(),engine.nozzle(),engine.capacity(),engine.cone(),engine.offset());claimed.add(engine);}
        catch(RuntimeException failure){if(engine.ownedBy(worldPosition))engine.release();throw failure;}
    }
    private void releaseExcludedEngines(){
        for(var iterator=claimed.iterator();iterator.hasNext();){
            var engine=iterator.next();
            if(com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(engine.entity))continue;
            removeThrusterAt(engine.entity.getBlockPos());
            if(!engine.entity.isRemoved()&&engine.ownedBy(worldPosition))engine.release();
            iterator.remove();
        }
    }
    public void setEngineControlEnabled(BlockEntity entity,boolean enabled){
        if(!(level instanceof ServerLevel server)||!server.getServer().isSameThread())throw new IllegalStateException("只能在服务器线程控制");
        var sub=parent();
        if(sub==null||com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(server,entity.getBlockPos())!=sub
                ||!(entity instanceof SmartVectorThrusterBlockEntity||entity instanceof IFCCThruster))throw new IllegalArgumentException("sablehorizon.engine.invalid");
        var engine=new Engine(entity);
        if(enabled&&engine.busy()&&!engine.ownedBy(worldPosition))throw new IllegalStateException("sablehorizon.engine.occupied");
        scan();
        com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(entity,enabled);
        if(!enabled)releaseExcludedEngines();
        else if(working)claim(engine);
        if(working)state=claimed.isEmpty()?"NO_ENABLED_ENGINES":holding?"HOLDING":"CONTROLLED";
        entity.setChanged();setChanged();syncTelemetry();
    }
    private static void validate(double[] vector) {
        if (vector == null || vector.length != 3) throw new IllegalArgumentException("需要三维向量");
        for (double value : vector) if (!Double.isFinite(value) || Math.abs(value) > 1e8) throw new IllegalArgumentException("控制量必须有限且不超过 1e8");
    }

    @Override public void sable$physicsTick(ServerSubLevel sub, RigidBodyHandle handle, double step) {
        cockpitTick();
        if(navigation!=null&&pilotSession==null&&!holding&&!com.vicoleagues.sablehorizon.navigation.NavigationData.get(sub.getLevel()).eligible(sub.getLevel(),sub.getUniqueId())) { stopCockpit();return; }
        if (!working) return; // Detection alone must not write engine commands.
        releaseExcludedEngines();
        if(claimed.isEmpty())return; // An intentionally fully manual craft gets no cockpit force contribution.
        if (level.getGameTime() >= deadline || claimed.stream().anyMatch(e -> e.entity.isRemoved() || !e.ownedBy(worldPosition))) {
            stopCockpit(); return;
        }
        try { super.sable$physicsTick(sub, handle, step); }
        catch (RuntimeException failure) {
            stopCockpit(); state = "CONTROL_ERROR"; syncTelemetry();
            SableHorizon.LOG.warn("Cockpit control stopped at {}", worldPosition, failure);
        }
    }

    @Override public void contributeWrench(Object body, RigidBodyHandle handle, double step, double[] force, double[] torque) {
        if(navigation!=null&&body instanceof ServerSubLevel sub) { navigation.compute(sub,this,handle,step,force,torque);return; }
        System.arraycopy(requestedForce, 0, force, 0, 3);
        System.arraycopy(requestedTorque, 0, torque, 0, 3);
    }
    @Override public boolean isContributing() { return working && !claimed.isEmpty() && level != null && level.getGameTime() < deadline; }
    @Override public void setLinkedComputer(BlockPos self, BlockPos computer) {}
    @Override public void clearLinkedComputer() {}
    @Override public boolean isLinkedTo(BlockPos computer) { return worldPosition.equals(computer); }
    @Override public BlockPos getLinkedComputerPos() { return worldPosition; }

    @Override public void stopCockpit() {
        thrustFeedback.clear();
        lastDiagnosticSample = getLastResult();
        pilotSession = null;
        holding = false;
        holdTarget = null;
        holdOrientation = null;
        restoreStandby = false;
        standbyMotion.reset();
        navigation=null;
        working = false;
        for (Engine engine : claimed) if (!engine.entity.isRemoved() && engine.ownedBy(worldPosition)) {
            try { engine.release(); }
            catch (RuntimeException failure) { SableHorizon.LOG.warn("Engine release failed at {}", engine.entity.getBlockPos(), failure); }
        }
        claimed.clear(); linkedThrusters.clear(); linkedControllerEntries.clear();
        working = false;
        requestedForce = new double[3]; requestedTorque = new double[3];
        state = "WAITING";
        setChanged();
        syncTelemetry();
    }
    public int detectedCount() { return detected.size(); }
    public int claimedCount() { return claimed.size(); }
    @Override public boolean animationWorking() { return (telemetry().state().equals("CONTROLLED") || telemetry().state().equals("HOLDING")) && telemetry().controlled()>0; }
    @Override public boolean supportsNavigation() { return true; }
    @Override public void configureNavigation(double speed,double acceleration){
        com.vicoleagues.sablehorizon.navigation.FlightLimits.check(speed,acceleration);
        navigationSpeed=speed;navigationAcceleration=acceleration;
        if(navigation!=null)navigation.limits(speed,acceleration);
    }
    @Override public void observeNavigationMotion(org.joml.Vector3dc velocity,org.joml.Vector3dc omega) {
        if(navigation!=null)navigation.motion(velocity);
    }
    @Override public void configureNavigationPid(com.vicoleagues.sablehorizon.navigation.NavigationPidSettings settings){
        navigationPid=java.util.Objects.requireNonNull(settings);
        if(navigation!=null)navigation.pid(settings);
    }
    @Override public boolean canPilot(java.util.UUID session) {
        return pilotSession == null || pilotSession.equals(session);
    }
    @Override public void pilot(java.util.UUID session, int keys, Direction forward) {
        if (!canPilot(session)) throw new IllegalStateException("sablehorizon.controller.occupied");
        com.vicoleagues.sablehorizon.control.PilotInput.validateMask(keys);
        var sub = parent();
        if (sub == null) throw new IllegalStateException("sablehorizon.controller.assemble");
        if (!working) requestWrench(new double[3], new double[3]);
        pilotSession = session;
        holding = false;
        holdTarget = null;
        holdOrientation = null;
        state = claimed.isEmpty()?"NO_ENABLED_ENGINES":"CONTROLLED";
        if (navigation == null) navigation = new HoverController();
        navigation.limits(navigationSpeed, navigationAcceleration);
        navigation.pid(tuning.effective(navigationPid));
        navigation.manual(keys, forward, sub.logicalPose().orientation());
        deadline = level.getGameTime() + 12;
        setChanged();
    }
    @Override public void stopPilot(java.util.UUID session) {
        if (!session.equals(pilotSession)) return;
        var sub = parent();
        if (sub == null || !working || navigation == null) {
            stopCockpit();
            return;
        }
        holdPosition(com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitPosition(sub, this),
                sub.logicalPose().orientation());
    }
    @Override public void holdPosition(org.joml.Vector3dc position, org.joml.Quaterniondc orientation) {
        if (!position.isFinite() || !Double.isFinite(orientation.lengthSquared()) || orientation.lengthSquared() < 0.5)
            throw new IllegalArgumentException("无效悬停目标");
        if (!working) requestWrench(new double[3], new double[3]);
        if (navigation == null) navigation = new HoverController();
        holdTarget = new org.joml.Vector3d(position);
        holdOrientation = com.vicoleagues.sablehorizon.navigation.HeadingGuidance.upright(orientation);
        navigation.limits(navigationSpeed, navigationAcceleration);
        navigation.pid(tuning.effective(navigationPid));
        navigation.hold(holdTarget, holdOrientation);
        restoreStandby = false;
        pilotSession = null;
        holding = true;
        deadline = Long.MAX_VALUE;
        state = claimed.isEmpty()?"NO_ENABLED_ENGINES":"HOLDING";
        setChanged();
        syncTelemetry();
    }
    @Override public void navigateTo(org.joml.Vector3dc target, org.joml.Quaterniondc orientation) {
        var sub=parent();
        if(sub==null||!com.vicoleagues.sablehorizon.navigation.NavigationData.get(sub.getLevel()).eligible(sub.getLevel(),sub.getUniqueId())) throw new IllegalStateException("没有有效导航绑定");
        if(!working)requestWrench(new double[3],new double[3]);
        holding=false;holdTarget=null;holdOrientation=null;restoreStandby=false;
        if(navigation==null)navigation=new HoverController();
        navigation.limits(navigationSpeed,navigationAcceleration);
        navigation.pid(navigationPid);
        navigation.target(target,orientation);deadline=level.getGameTime()+40;
    }
    public CockpitTelemetry telemetry() {
        if (!(level instanceof ServerLevel)) return clientTelemetry;
        return new CockpitTelemetry(state, detected.size(), claimed.size(),
                (int) detected.stream().filter(e -> e.busy() && !e.ownedBy(worldPosition)).count(),
                thrustFeedback.visible(), markerReference);
    }
    private void syncTelemetry() { if (level instanceof ServerLevel && !isRemoved()) sendData(); }
    @Override public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) { return telemetry().append(tooltip); }
    @Override public String cockpitStatus() {
        return "烈焰人驾驶室：" + state + "；检测到推进器=" + detected.size() + "；已接管=" + claimed.size()
                + "；占用=" + detected.stream().filter(e -> e.busy() && !e.ownedBy(worldPosition)).count();
    }
    @Override protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean client) {
        super.read(tag, registries, client);
        tuning.load(tag);
        if (client) { clientTelemetry = CockpitTelemetry.read(tag); return; }
        working = false; linkedThrusters.clear(); linkedControllerEntries.clear();
        state = "WAITING"; scanned = Long.MIN_VALUE;
        pilotSession=null;holding=false;navigation=null;claimed.clear();restoreStandby=false;holdTarget=null;holdOrientation=null;
        if (tag.contains("Standby", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var saved=tag.getCompound("Standby");
            var point=new org.joml.Vector3d(saved.getDouble("X"),saved.getDouble("Y"),saved.getDouble("Z"));
            var orientation=new org.joml.Quaterniond(saved.getDouble("QX"),saved.getDouble("QY"),saved.getDouble("QZ"),saved.getDouble("QW"));
            if(point.isFinite()&&Double.isFinite(orientation.lengthSquared())&&orientation.lengthSquared()>=0.5){
                holdTarget=point;holdOrientation=orientation.normalize();restoreStandby=true;
            }
        }
    }
    @Override protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean client) {
        super.write(tag, registries, client);
        tuning.save(tag);
        if (!client) {
            tag.remove("Standby");
            var point=holdTarget;
            var orientation=holdOrientation;
            // An interrupted live session resumes as neutral standby, never saved key input.
            var sub=pilotSession==null?null:parent();
            if(sub!=null){point=com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitPosition(sub,this);
                orientation=com.vicoleagues.sablehorizon.navigation.HeadingGuidance.upright(sub.logicalPose().orientation());}
            if(point!=null&&orientation!=null){
                var saved=new CompoundTag();saved.putDouble("X",point.x);saved.putDouble("Y",point.y);saved.putDouble("Z",point.z);
                saved.putDouble("QX",orientation.x);saved.putDouble("QY",orientation.y);saved.putDouble("QZ",orientation.z);saved.putDouble("QW",orientation.w);
                tag.put("Standby",saved);
            }
        }
        if (client) telemetry().write(tag);
    }
    @Override public void remove() { stopCockpit(); super.remove(); }

    private record Engine(BlockEntity entity) {
        SmartVectorThrusterBlockEntity smart() { return entity instanceof SmartVectorThrusterBlockEntity s ? s : null; }
        IFCCThruster external() { return (IFCCThruster) entity; }
        BlockPos linkedComputer() { return smart() != null ? smart().getLinkedComputerPos() : external().getFCCLinkedComputerPos(); }
        boolean busy() { return smart() != null ? linkedComputer() != null : external().isFCCLinked(); }
        boolean ownedBy(BlockPos pos) { return pos.equals(linkedComputer()); }
        void link(BlockPos computer) {
            if (smart() != null) smart().setLinkedComputer(entity.getBlockPos(), computer);
            else external().setFCCLinked(entity.getBlockPos(), computer);
        }
        Direction nozzle() { return smart() != null ? smart().getNozzleDirection() : external().getFCCNozzleDir(); }
        float capacity() { return smart() != null ? smart().getEffectiveMaxThrustForComputer() : external().getFCCMaxThrust(); }
        float cone() { return smart() != null ? smart().halfAngleDeg : external().getFCCHalfAngleDeg(); }
        float[] offset() { return smart() != null ? smart().getBodyThrustCenterOffset() : external().getFCCThrustCenterOffset(); }
        void release() {
            if (smart() != null) { smart().setAllocatedForce(new double[3]); smart().clearLinkedComputer(); }
            else { external().setFCCAllocatedForce(new double[3]); external().setFCCControlActive(false); external().clearFCCLinked(); }
        }
    }
}
