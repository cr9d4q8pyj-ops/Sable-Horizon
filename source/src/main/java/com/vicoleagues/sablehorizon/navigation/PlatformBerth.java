package com.vicoleagues.sablehorizon.navigation;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** One short-lived, server-only permission per platform. Track occupancy is independent:
 * another train still needs a clear approach after the arrival signal goes low. */
public final class PlatformBerth {
    private UUID vehicle;
    private int index, stable;
    private String axle;
    private CompoundTag layout;
    private long last = Long.MIN_VALUE;
    private double initial, closest;
    private boolean inbound, arrived, locked;
    private CompoundTag proof;

    public boolean current(long now) {
        return vehicle != null && (last == now || last == now - 1);
    }
    public boolean occupiedByOther(long now, UUID train) {
        return current(now) && !vehicle.equals(train);
    }
    public boolean owns(UUID train) { return train.equals(vehicle); }
    public boolean raised(long now) { return current(now) && arrived; }
    public boolean inbound() { return inbound; }
    public int stable() { return stable; }
    public boolean proven() { return proof != null; }
    public boolean expired(long now) { return vehicle != null && !current(now); }

    public void clear() {
        vehicle = null;
        axle = null;
        layout = proof = null;
        last = Long.MIN_VALUE;
        inbound = arrived = locked = false;
        stable = 0;
    }

    /** Only the approach evidence survives a save. It must be corroborated by the
     * measured position, the very same stop, reference axle and complete physical layout. */
    public void save(CompoundTag tag) {
        if (proof != null) tag.put("RailArrival", proof.copy());
    }
    public void load(CompoundTag tag) {
        clear();
        if (tag.contains("RailArrival")) proof = tag.getCompound("RailArrival").copy();
    }
    private boolean recovered(UUID train, int leg, String reference, CompoundTag signature) {
        return proof != null && proof.hasUUID("Train") && train.equals(proof.getUUID("Train"))
                && proof.getInt("Index") == leg && proof.getString("Reference").equals(reference)
                && proof.getCompound("Layout").equals(signature);
    }

    public boolean sample(long now, UUID train, int leg, String reference, CompoundTag signature,
                          double distance, double speed, double angular) {
        if (occupiedByOther(now, train)) return false;
        if (!Double.isFinite(distance) || !(speed >= 0 && Double.isFinite(speed))
                || !(angular >= 0 && Double.isFinite(angular))) {
            clear();
            return false;
        }
        double error = Math.abs(distance);
        // Once an approach is proven, a trailing axle must never stand in for
        // the original lead as it disappears beyond a turnout or the search window.
        if (current(now) && index == leg && locked && !reference.equals(axle)) {
            stable = 0;
            inbound = arrived = false;
            proof = null;
            last = now;
            return false;
        }
        if (!current(now) || index != leg || !reference.equals(axle) || !signature.equals(layout)) {
            boolean restored = vehicle == null && error <= .5 && speed < .05 && angular < .02
                    && recovered(train, leg, reference, signature);
            clear();
            vehicle = train;
            index = leg;
            axle = reference;
            layout = signature.copy();
            initial = closest = distance;
            inbound = restored;
        }
        // A sustained reversal before the mark invalidates the previous approach.
        if (distance < -.75 || distance > closest + .35 && distance > .75) {
            initial = closest = distance;
            inbound = false;
        }
        if (distance > initial) initial = distance;
        if (initial > .75 && initial - distance >= .25 && distance >= -.75) inbound = true;
        if (inbound) locked = true;
        closest = Math.min(closest, distance);
        if (!inbound || error > (arrived ? .75 : .5) || speed >= (arrived ? .10 : .05)
                || angular >= (arrived ? .04 : .02)) {
            stable = 0;
            arrived = false;
            proof = null;
        } else {
            if (proof == null) {
                proof = new CompoundTag();
                proof.putUUID("Train", train);
                proof.putInt("Index", leg);
                proof.putString("Reference", reference);
                proof.put("Layout", layout.copy());
            }
            if (last != now && stable < 20) stable++;
            arrived = stable >= 20;
        }
        last = now;
        return arrived;
    }
}
