package com.vicoleagues.sablehorizon.control;

import java.util.Arrays;
import net.minecraft.core.Direction;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** Bit order is shared by the controller screen, saved bindings and server movement. */
public final class PilotInput {
    // Plane-only held shortcut. The eight saved airship/plane axes stay compatible.
    public static final int REVERSE=1<<8;
    public static void validatePlaneMask(int mask){validateMask(mask & ~REVERSE);}
    public static final String[] ACTIONS = {"forward", "backward", "left", "right", "down", "up", "turn_left", "turn_right"};
    public static int[] defaults() { return new int[]{87, 83, 65, 68, 341, 32, 81, 69}; }
    public static int[] validateKeys(int[] keys) {
        if (keys.length != 8 || Arrays.stream(keys).anyMatch(k -> k < 32 || k > 348 || k == 256)
                || Arrays.stream(keys).distinct().count() != 8)
            throw new IllegalArgumentException("sablehorizon.controller.invalid_keys");
        return keys.clone();
    }
    public static void validateMask(int mask) {
        if (mask < 0 || mask > 255) throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
    }
    public static double turn(int mask) { return bit(mask, 6) - bit(mask, 7); }
    private static int bit(int mask, int bit) { return (mask >> bit) & 1; }
    public static Vector3d velocity(int mask, Direction front, Quaterniondc upright, double speed) {
        validateMask(mask);
        var forward = new Vector3d(front.getStepX(), 0, front.getStepZ());
        var right = new Vector3d(-forward.z, 0, forward.x);
        var result = forward.mul(bit(mask, 0) - bit(mask, 1))
                .fma(bit(mask, 3) - bit(mask, 2), right);
        upright.transform(result);
        result.y = bit(mask, 5) - bit(mask, 4);
        if (result.lengthSquared() > 1) result.normalize();
        return result.mul(speed);
    }
    private PilotInput() {}
}
