package com.vicoleagues.sablehorizon.navigation;

/** Stateful scalar outer loop. The caller limits the combined vector/scalar request. */
final class NavigationPid {
    private double integral;

    void reset() { integral = 0; }

    double update(double error, double measuredRate, double step, NavigationPidSettings.Gains gains,
            double maximum, double integralMaximum, boolean integrate) {
        if (!Double.isFinite(error) || !Double.isFinite(measuredRate) || !Double.isFinite(step) || step <= 0)
            throw new IllegalStateException("PID 测量或物理步长无效");
        if (!integrate || gains.i() == 0) reset();
        double candidate = integrate && gains.i() > 0
                ? Math.clamp(integral + error * Math.min(step, 0.05), -integralMaximum, integralMaximum) : integral;
        // D acts on the measured velocity, avoiding a derivative kick at a new waypoint.
        double output = gains.p() * error + gains.i() * candidate - gains.d() * measuredRate;
        // Do not accumulate further into a saturated request; allow unwinding.
        if (Math.abs(output) > maximum && error * output > 0) {
            output = gains.p() * error + gains.i() * integral - gains.d() * measuredRate;
        } else integral = candidate;
        // Keep vector direction intact: clipping each axis separately before
        // vector normalization would redirect distant multi-axis waypoints.
        return output;
    }
}
