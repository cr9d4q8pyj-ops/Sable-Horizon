package com.vicoleagues.sablehorizon.navigation;

/** Short-lived upward braking request following a measured lift deficit. */
public final class DescentBrake {
    private boolean limited;
    private double deficitTime, remaining, extra;

    public void reset() {
        limited = false;
        cancel();
    }

    public void cancel() {
        deficitTime = remaining = extra = 0;
    }

    /** Hysteresis only affects handback. Never delay entry on loss of lift. */
    public boolean sample(double liftRatio, double dt) {
        if (!Double.isFinite(liftRatio) || liftRatio < 0 || !Double.isFinite(dt) || dt <= 0) {
            reset();
            return false;
        }
        limited = liftRatio < (limited ? 1.08 : 1);
        if (liftRatio < 1) {
            deficitTime += dt;
            if (deficitTime >= .20) remaining = 3;
        } else {
            deficitTime = 0;
            remaining = Math.max(0, remaining - dt);
        }
        if (limited || remaining == 0) extra = 0;
        return limited;
    }

    public double request(double vy, double heightError, double dt) {
        if (!limited && (vy >= 0 || heightError <= 0)) cancel();
        if (limited || remaining <= 0 || !(vy < 0 && heightError > 0 && dt > 0)) {
            extra = 0;
            return 0;
        }
        // Fade before crossover. The engine allocator still enforces all physical limits.
        double target = Math.clamp((-vy - 1) * 2, 0, 10);
        extra = Math.min(target, extra + 50 * dt);
        return extra;
    }
}
