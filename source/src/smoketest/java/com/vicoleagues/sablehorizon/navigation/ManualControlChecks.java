package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.control.PilotInput;
import net.minecraft.core.Direction;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

public final class ManualControlChecks {
    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        for (var front : Direction.Plane.HORIZONTAL) {
            for (int mask = 0; mask < 256; mask++) {
                var v = PilotInput.velocity(mask, front, new Quaterniond(), 6);
                check(v.isFinite() && v.length() <= 6 + 1e-9, "Diagonal input exceeded speed budget");
            }
            var expected = new Vector3d(front.getStepX(), 0, front.getStepZ()).mul(6);
            check(PilotInput.velocity(1, front, new Quaterniond(), 6).distance(expected) < 1e-9, "Forward marker reversed");
            check(PilotInput.velocity(3, front, new Quaterniond(), 6).length() == 0, "Opposite keys did not cancel");
            var rotation = new Quaterniond().rotationY(Math.PI / 2);
            rotation.transform(expected);
            check(PilotInput.velocity(1, front, rotation, 6).distance(expected) < 1e-9, "World/body heading mismatch");
        }
        check(PilotInput.turn(64) > 0 && PilotInput.turn(128) < 0 && PilotInput.turn(192) == 0, "Turn keys reversed");
        var keys = PilotInput.defaults();
        var saved = PilotInput.validateKeys(keys);
        keys[0] = 0;
        check(saved[0] == 87, "Saved keys alias caller data");
        boolean rejected = false;
        try { PilotInput.validateKeys(new int[8]); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Invalid keys accepted");

        var guidance = new HoverGuidance();
        var zero = new Vector3d();
        var gravity = new Vector3d(0, -9.81, 0);
        var rotation = new Quaterniond().rotateZ(.15);
        guidance.target(zero, new Quaterniond());
        var demand = guidance.computeVelocity(zero, zero, rotation, zero, 1, new Matrix3d(), gravity, .05, zero, zero);
        check(demand.force().y > 0 && demand.torque().z < 0, "Manual neutral lost gravity compensation or leveling");
        var braking = guidance.computeVelocity(zero, new Vector3d(0, 1, 0), new Quaterniond(), zero,
                1, new Matrix3d(), gravity, .05, zero, zero);
        check(braking.force().y < 9.81, "Released climb key did not request braking");
        System.out.println("MANUAL_CONTROL passed: eight inputs, all marker directions, normalization, key validation and stabilized braking");
    }
}
