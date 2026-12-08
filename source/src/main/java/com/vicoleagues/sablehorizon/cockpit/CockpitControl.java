package com.vicoleagues.sablehorizon.cockpit;

/** Server commands and later navigation inputs share this entry point. */
public interface CockpitControl {
    CockpitTuning tuning();
    default CockpitTelemetry telemetry() { return CockpitTelemetry.INITIAL; }
    void cockpitTick();
    String cockpitStatus();
    void requestWrench(double[] force, double[] torque);
    void stopCockpit();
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
