package com.vicoleagues.sablehorizon.navigation;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Fixed-input controller checks. Does not integrate a flight or run the engine allocator. */
public final class ConcurrentGuidanceChecks {
    private static final Matrix3d INERTIA = new Matrix3d();
    private static final Vector3d GRAVITY = new Vector3d(0, -9.81, 0);
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static HoverGuidance guidance(double distance) {
        var guidance = new HoverGuidance();
        guidance.target(new Vector3d(0, 0, distance), new Quaterniond());
        return guidance;
    }
    private static HoverGuidance.Demand demand(HoverGuidance guidance, Quaterniond rotation, Vector3d velocity, Vector3d omega, double step) {
        return guidance.compute(new Vector3d(), velocity, rotation, omega, 1, INERTIA, GRAVITY, step);
    }
    private static Quaterniond pitch(double angle) {
        // Build this fixture explicitly: JOML 1.10.5 rotationX has misplaced components.
        var rotation = new Quaterniond(Math.sin(angle / 2), 0, 0, Math.cos(angle / 2));
        var up = rotation.transform(new Vector3d(0, 1, 0));
        check(Math.abs(up.y - Math.cos(angle)) < 1e-9, "Pitch fixture has the wrong up vector");
        return rotation;
    }
    public static void main(String[] args) {
        for (double degrees : new double[]{5, 9.99, 10.01, 12, 14.99}) {
            var result = demand(guidance(200), new Quaterniond().rotationY(Math.toRadians(degrees)),
                    new Vector3d(0, 0, 6), new Vector3d(), .05);
            check(Math.abs(result.force().z) < 1e-9, "Small heading error commanded a cruise stop");
            check(Math.abs(result.torque().y) > 1e-6, "Heading control stopped while cruising");
        }
        var stabilization = new AttitudeGuidance();
        var before = stabilization.compute(new Quaterniond().rotationY(Math.toRadians(9.999)), new Quaterniond(),
                new Vector3d(), new Vector3d(0, 0, 6), NavigationPidSettings.DEFAULT, .05);
        var after = stabilization.compute(new Quaterniond().rotationY(Math.toRadians(10.001)), new Quaterniond(),
                new Vector3d(), new Vector3d(0, 0, 6), NavigationPidSettings.DEFAULT, .05);
        check(before.angularAcceleration().distance(after.angularAcceleration()) < .001, "Yaw request jumps at ten degrees");

        for (double step : new double[]{.05, 1.0/120}) {
            var accelerating = guidance(200);
            var leaning = pitch(Math.toRadians(20));
            var result = demand(accelerating, leaning, new Vector3d(), new Vector3d(), step);
            check(result.force().z > 0 && result.torque().x < 0, "Acceleration and leveling are not concurrent: F=" + result.force() + " T=" + result.torque());
            var braking = demand(guidance(2), leaning, new Vector3d(0, 0, 6), new Vector3d(), step);
            check(braking.force().z < 0 && braking.torque().x < 0, "Braking lost concurrent leveling");
            var previous = new Vector3d(result.force()).add(GRAVITY);
            for (int i = 0; i < 30; i++) {
                var sample = demand(accelerating, leaning, new Vector3d(), new Vector3d(), step);
                var acceleration = new Vector3d(sample.force()).add(GRAVITY);
                check(acceleration.distance(previous) <= 10 * step + 1e-9,
                        "Acceleration change exceeds slew limit");
                previous.set(acceleration);
            }
        }
        var healthy = guidance(200);
        var overloaded = guidance(200);
        for (int i = 0; i < 40; i++) {
            // A forward request that leaks pitch torque, even with zero requested torque.
            overloaded.allocation(new Vector3d(), new Vector3d(.5, 0, 0), INERTIA, .05);
            demand(healthy, new Quaterniond(), new Vector3d(), new Vector3d(), .05);
            demand(overloaded, new Quaterniond(), new Vector3d(), new Vector3d(), .05);
        }
        double healthyForce = demand(healthy, new Quaterniond(), new Vector3d(), new Vector3d(), .05).force().z;
        double overloadedForce = demand(overloaded, new Quaterniond(), new Vector3d(), new Vector3d(), .05).force().z;
        check(overloadedForce < healthyForce * .2, "Unachievable allocation did not unload translation");
        for (int i = 0; i < 160; i++) {
            overloaded.allocation(new Vector3d(), new Vector3d(), INERTIA, .05);
            demand(overloaded, new Quaterniond(), new Vector3d(), new Vector3d(), .05);
        }
        check(demand(overloaded, new Quaterniond(), new Vector3d(), new Vector3d(), .05).force().z > healthyForce * .95,
                "Translation did not recover after torque capacity recovered");

        var centered = guidance(200);
        var offset = guidance(200);
        var rotation = pitch(.2);
        var omega = new Vector3d(.15, .02, -.03);
        var lever = new Vector3d(0, 0, 10);
        var a = demand(centered, rotation, new Vector3d(), omega, .05);
        var b = offset.compute(new Vector3d(), new Vector3d(), rotation, omega, 1, INERTIA, GRAVITY, .05, lever);
        check(a.torque().distance(b.torque()) < 1e-9, "Cockpit offset changed angular demand");
        // Identity inertia makes torque equal angular acceleration, even under rotation.
        var rotationalPointAcceleration = new Vector3d(b.torque()).cross(lever)
                .add(new Vector3d(omega).cross(new Vector3d(omega).cross(lever)));
        check(new Vector3d(b.force()).add(rotationalPointAcceleration).distance(a.force()) < 1e-9,
                "Cockpit/center-of-mass acceleration compensation is wrong");
        System.out.println("CONCURRENT_GUIDANCE passed: cruise steering continuity, simultaneous acceleration/braking and leveling, substep slew bounds, allocation residual relief/recovery, cockpit offset compensation.");
    }
}
