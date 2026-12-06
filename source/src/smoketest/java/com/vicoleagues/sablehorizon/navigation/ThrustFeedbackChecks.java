package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitTelemetry;
import com.vicoleagues.sablehorizon.cockpit.ThrustFeedback;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix3d;

public final class ThrustFeedbackChecks {
    private static final double[] ZERO = {0, 0, 0};
    private static final double[] LIFT = {0, 10, 0};
    private static final Matrix3d INERTIA = new Matrix3d();

    private static void expect(int actual, int expected) {
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        var feedback = new ThrustFeedback();
        for (var front : Direction.Plane.HORIZONTAL) {
            // Upward thrust at the bow lifts it. Matching lift with that unwanted pitch
            // leaves a nose-down torque deficit, for any orientation of the front marker.
            double[] bowTorque = {-front.getStepZ(), 0, front.getStepX()};
            for (int tick = 0; tick < 19; tick++) {
                feedback.sample(front, 1, INERTIA, LIFT, LIFT, ZERO, bowTorque);
                expect(feedback.visible(), 0);
            }
            feedback.sample(front, 1, INERTIA, LIFT, LIFT, ZERO, bowTorque);
            expect(feedback.visible(), ThrustFeedback.Hint.NOSE_DOWN.bit());
            feedback.sample(front, 1, INERTIA, LIFT, LIFT, ZERO, ZERO);
            expect(feedback.visible(), 0);
        }
        for (int tick = 0; tick < 25; tick++) {
            feedback.sample(Direction.NORTH, 1, INERTIA, ZERO, LIFT, ZERO, ZERO);
            expect(feedback.visible(), 0);
        }
        for (int tick = 0; tick < 20; tick++)
            feedback.sample(Direction.NORTH, 1, INERTIA, LIFT, ZERO, ZERO, ZERO);
        expect(feedback.visible(), ThrustFeedback.Hint.UP.bit());
        var tag = new CompoundTag();
        var snapshot = new CockpitTelemetry("CONTROLLED", 2, 2, 0, feedback.visible(), true);
        snapshot.write(tag);
        if (!snapshot.equals(CockpitTelemetry.read(tag))) throw new AssertionError("Goggles snapshot lost hint");
        feedback.clear();
        expect(feedback.visible(), 0);
        expect(CockpitTelemetry.read(new CompoundTag()).shortages(), 0);
        System.out.println("THRUST_FEEDBACK passed");
    }
}
