package com.vicoleagues.sablehorizon.cockpit;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;

/** Server commands and later navigation inputs share this entry point. */
public interface CockpitControl {
    default boolean isEngine(BlockEntity entity) { return entity instanceof NativeEngine && (!(entity instanceof ShaftThruster.Motor motor)||motor.primary()); }
    default BlockEntity engineAt(ServerLevel level, BlockPos pos) {
        var entity = NavigationAccess.entity(level, pos);
        if(entity instanceof ShaftThruster.Motor motor)entity=motor.controller();
        return isEngine(entity) ? entity : null;
    }
    /** Called on the server thread with an already validated, same-ship selection. */
    default void applyEngineGroup(Map<BlockEntity, Boolean> changes) {
        changes.forEach(EngineControlState::enabled);
    }
    CockpitTuning tuning();
    com.vicoleagues.sablehorizon.aero.AirplaneDrive airplane();
    default void collectAirplaneEngines(dev.ryanhcode.sable.sublevel.ServerSubLevel body,boolean throttle){}
    default CockpitTelemetry telemetry() { return CockpitTelemetry.INITIAL; }
    void cockpitTick();
    String cockpitStatus();
    void requestWrench(double[] force, double[] torque);
    void stopCockpit();
    boolean piloted();
    default boolean canPilot(java.util.UUID session) { return false; }
    default void pilot(java.util.UUID session, int keys, net.minecraft.core.Direction forward) {
        throw new IllegalStateException("sablehorizon.controller.unavailable");
    }
    default void stopPilot(java.util.UUID session) {}
    default void holdPosition(org.joml.Vector3dc position, org.joml.Quaterniondc orientation) {
        throw new IllegalStateException("自稳控制接口不可用");
    }

    default boolean animationWorking() { return false; }
    default boolean supportsNavigation() { return false; }
    default void configureNavigation(double maxSpeed,double maxAcceleration) {}
    default void configureNavigationPid(com.vicoleagues.sablehorizon.navigation.NavigationPidSettings settings) {}
    default void observeNavigationMotion(org.joml.Vector3dc velocity,org.joml.Vector3dc omega) {}
    default void navigateTo(org.joml.Vector3dc target, org.joml.Quaterniondc orientation) {
        throw new IllegalStateException("导航控制接口不可用");
    }
}
