package com.vicoleagues.sablehorizon.cockpit;

import java.util.Arrays;
import net.minecraft.core.Direction;
import org.joml.Matrix3dc;

/** A read-only comparison of requested and achievable body-frame wrench, sampled once per game tick. */
public final class ThrustFeedback {
    public enum Hint {
        FORWARD, BACKWARD, RIGHT, LEFT, UP, DOWN,
        NOSE_UP, NOSE_DOWN, RIGHT_DOWN, LEFT_DOWN, TURN_LEFT, TURN_RIGHT;

        public int bit() { return 1 << ordinal(); }
    }

    private final int[] consecutive = new int[Hint.values().length];
    private Direction reference;
    private int visible;
    public int visible() { return visible; }

    public void clear() {
        Arrays.fill(consecutive, 0);
        visible = 0;
        reference = null;
    }

    public void sample(Direction front, double mass, Matrix3dc inertia, double[] force, double[] allocatedForce,
                       double[] torque, double[] allocatedTorque) {
        if (front == null || !front.getAxis().isHorizontal() || !Double.isFinite(mass) || mass <= 0
                || inertia == null || !valid(force) || !valid(allocatedForce) || !valid(torque) || !valid(allocatedTorque)) {
            clear();
            return;
        }
        if (reference != front) clear();
        reference = front;
        int fx = front.getStepX(), fz = front.getStepZ();
        int rx = -fz, rz = fx;
        double pitchInertia = rx != 0 ? inertia.m00() : inertia.m22();
        double rollInertia = fx != 0 ? inertia.m00() : inertia.m22();
        if (!positive(pitchInertia) || !positive(rollInertia) || !positive(inertia.m11())) {
            clear();
            return;
        }
        // Ignore stale thrust and solver noise when the controller requests no significant motion or hold force.
        boolean demand = Math.hypot(Math.hypot(force[0], force[2]), force[1]) > mass * 0.1
                || Math.abs(horizontal(torque, rx, rz)) > pitchInertia * 0.03
                || Math.abs(horizontal(torque, fx, fz)) > rollInertia * 0.03
                || Math.abs(torque[1]) > inertia.m11() * 0.03;
        int mask = 0;
        if (demand) {
            mask |= axis(horizontal(force, fx, fz), horizontal(allocatedForce, fx, fz), mass * 0.1, Hint.FORWARD, Hint.BACKWARD);
            mask |= axis(horizontal(force, rx, rz), horizontal(allocatedForce, rx, rz), mass * 0.1, Hint.RIGHT, Hint.LEFT);
            mask |= axis(force[1], allocatedForce[1], mass * 0.1, Hint.UP, Hint.DOWN);
            mask |= axis(horizontal(torque, rx, rz), horizontal(allocatedTorque, rx, rz), pitchInertia * 0.03, Hint.NOSE_UP, Hint.NOSE_DOWN);
            mask |= axis(horizontal(torque, fx, fz), horizontal(allocatedTorque, fx, fz), rollInertia * 0.03, Hint.RIGHT_DOWN, Hint.LEFT_DOWN);
            mask |= axis(torque[1], allocatedTorque[1], inertia.m11() * 0.03, Hint.TURN_LEFT, Hint.TURN_RIGHT);
        }
        visible = 0;
        for (Hint hint : Hint.values()) {
            int i = hint.ordinal();
            consecutive[i] = (mask & hint.bit()) == 0 ? 0 : Math.min(20, consecutive[i] + 1);
            if (consecutive[i] == 20) visible |= hint.bit();
        }
    }

    private static double horizontal(double[] v, int x, int z) { return x * v[0] + z * v[2]; }
    private static int axis(double target, double allocated, double floor, Hint positive, Hint negative) {
        double residual = target - allocated;
        if (Math.abs(residual) <= Math.max(floor, Math.abs(target) * 0.15)) return 0;
        return (residual > 0 ? positive : negative).bit();
    }
    private static boolean positive(double value) { return value > 0 && Double.isFinite(value); }
    private static boolean valid(double[] v) {
        return v != null && v.length == 3 && Double.isFinite(v[0]) && Double.isFinite(v[1]) && Double.isFinite(v[2]);
    }
}
