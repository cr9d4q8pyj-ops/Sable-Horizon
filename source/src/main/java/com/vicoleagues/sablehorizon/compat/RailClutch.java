package com.vicoleagues.sablehorizon.compat;

/** Held by each physical axle, never a global target keyed by a recycled block position. */
public interface RailClutch {
    String LINK = "SableHorizonRailLink";
    String OWNER = "SableHorizonRailOwner";
    // Simurail squares the normalized 0..15 value. A full lock at speed makes light
    // detached carriages oscillate, so reserve it for the last few cm/s.
    static int brake(double speed) {
        return !Double.isFinite(speed) || speed <= .045 ? 15 : Math.clamp(6 + (int)Math.ceil(speed), 7, 15);
    }
    // A short-lived, immutable choice per directed junction. Includes free-rolling axles.
    void horizon$guide(long tick, java.util.Map<com.simibubi.create.content.trains.graph.TrackNode,
            com.simibubi.create.content.trains.graph.TrackNode> exits);
    void horizon$signal(long tick, int signedLimit);
}
