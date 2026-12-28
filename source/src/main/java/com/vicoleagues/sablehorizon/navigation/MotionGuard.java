package com.vicoleagues.sablehorizon.navigation;

/** Per horizontal world axis. Samples arrive once per game tick, commands every physics step. */
public final class MotionGuard {
    private long lastTick = Long.MIN_VALUE;
    private int stalled;
    private boolean blocked;
    private double idleSeconds;

    public boolean blocked() { return blocked; }

    public double correction(long tick, double measured, double physical, double speedLimit) {
        // A single stale observation, collision or packet gap must not latch a stop.
        if (tick != lastTick) {
            if (tick != lastTick + 1) stalled = 0;
            lastTick = tick;
            if (Math.abs(measured) < .05 && Math.abs(physical) > 1) {
                // Coarse positions can remain fixed throughout normal acceleration.
                // Give the hull two seconds to cross its first position increment.
                if (stalled < 40) stalled++;
                if (stalled == 40) blocked = true;
            } else {
                stalled = 0;
            }
        }
        // Never let a missing position increment hide a large physical velocity.
        if (blocked) return 0;
        double delta = measured - physical;
        if (Math.abs(delta) <= 1.5) return delta;
        // Reject a discontinuity, but keep finite position increments for speed damping.
        // In particular, a quantized step can be much faster than the body speed.
        if (Math.abs(measured) > 2 * speedLimit + 1 || measured * physical < 0) return 0;
        if (Math.abs(measured) >= Math.abs(physical)) return delta;
        // Fade out under-reported travel as the body approaches its speed limit.
        return delta * Math.clamp((speedLimit - Math.abs(physical)) / (speedLimit * .25), 0, 1);
    }

    public double command(double desired, double dt) {
        if (!blocked) return desired;
        // No automatic retries against a frozen position. A neutral command rearms this axis.
        idleSeconds = Math.abs(desired) < .01 ? idleSeconds + dt : 0;
        if (idleSeconds >= .5) {
            blocked = false;
            stalled = 0;
            idleSeconds = 0;
        }
        return 0;
    }
}
