package com.vicoleagues.sablehorizon.control;

import com.vicoleagues.sablehorizon.navigation.AttitudeGuidance;
import com.vicoleagues.sablehorizon.navigation.HeadingGuidance;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** One manual control session. Updated on physics steps, never on packet arrival. */
public final class PilotTargets {
    private static final double MAX_LEAD = Math.toRadians(25);
    private final Quaterniond heading;
    private double lastTurn;
    private double height = Double.NaN;
    private boolean verticalInput;
    private double brakeRemaining;

    public PilotTargets(Quaterniondc rotation) {
        heading = HeadingGuidance.upright(rotation);
    }

    public Quaterniondc heading() { return heading; }
    public double height() { return height; }

    public void update(double turn, Quaterniondc rotation, double yawRate,
                       boolean vertical, double y, double vy, double acceleration, double dt) {
        if (turn != 0 || lastTurn != 0) {
            var current = HeadingGuidance.upright(rotation);
            double lead;
            if (turn == 0) {
                // Match the yaw rate loop's 3/s damping, within the same angular bound.
                lead = yawRate / AttitudeGuidance.YAW_RESPONSE;
            } else {
                var relative = new Quaterniond(current).conjugate().mul(heading)
                        .transform(new Vector3d(0, 0, 1));
                lead = Math.atan2(relative.x, relative.z);
                if (lastTurn != turn) lead = 0;
                lead += turn * AttitudeGuidance.MAX_YAW_RATE * dt;
            }
            heading.set(current).rotateY(Math.clamp(lead, -MAX_LEAD, MAX_LEAD));
        }
        lastTurn = turn;

        // Brake to zero vertical speed before capturing altitude. Bound the capture
        // window so insufficient lift cannot keep moving the setpoint indefinitely.
        if (vertical) brakeRemaining = 0;
        else if (verticalInput) brakeRemaining = Math.min(5, Math.abs(vy) / acceleration + 1);
        if (vertical || brakeRemaining > 0 || !Double.isFinite(height)) height = y;
        if (Math.abs(vy) < .08) brakeRemaining = 0;
        else brakeRemaining = Math.max(0, brakeRemaining - dt);
        verticalInput = vertical;
    }
}
