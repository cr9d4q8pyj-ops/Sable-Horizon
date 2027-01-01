package com.vicoleagues.sablehorizon.mixin;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.trains.entity.TravellingPoint.ITrackSelector;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.vicoleagues.sablehorizon.compat.RailClutch;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A reversing clutch only at the Simurail force calculation. Never edit the kinetic network's
 * speed, increase the available input, or add another impulse. An orphaned link fails closed.
 */
@Pseudo
@Mixin(targets="com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle", remap=false)
public abstract class RailAxleMixin implements RailClutch {
    @Final @Shadow protected PhysicsBogeyBlockEntity bogey;
    @Unique private volatile long horizon$lastSignal = Long.MIN_VALUE;
    @Unique private volatile int horizon$limit;

    @Unique private volatile Map<TrackNode, TrackNode> horizon$exits = Map.of();
    @Unique private volatile long horizon$guidedAt = Long.MIN_VALUE;
    @Override public void horizon$guide(long tick, Map<TrackNode, TrackNode> exits) {
        horizon$exits = exits;
        horizon$guidedAt = tick;
    }

    // Simurail checks active trackside switches before invoking the axle selector.
    // Never override a switch, add a connection or change an unrelated junction.
    @ModifyReturnValue(method={"control", "followOtherOrSteer", "steer"}, at=@At("RETURN"), require=3)
    private ITrackSelector horizon$junction(ITrackSelector nativeSelector) {
        var exits = horizon$exits;
        if (exits == null || exits.isEmpty() || bogey.getLevel() == null) return nativeSelector;
        long tick = bogey.getLevel().getGameTime();
        if (horizon$guidedAt < tick - 2 || horizon$guidedAt > tick) return nativeSelector;
        return (graph, choices) -> {
            for (var entry : choices.getSecond())
                if (exits.get(entry.getValue().node1) == entry.getKey()) return entry;
            return nativeSelector.apply(graph, choices);
        };
    }

    @Override public void horizon$signal(long tick, int signedLimit) {
        horizon$limit = signedLimit;
        horizon$lastSignal = tick;
    }
    @Unique private boolean horizon$linked() {
        var level = bogey.getLevel();
        return level != null && !level.isClientSide && bogey.getPersistentData().hasUUID(LINK);
    }
    @Unique private boolean horizon$live() {
        long now = bogey.getLevel().getGameTime();
        return horizon$lastSignal >= now - 2 && horizon$lastSignal <= now;
    }

    @ModifyExpressionValue(method={"updateTrackForces","updateWorldForces"}, at=@At(value="INVOKE",
            target="Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;getSpeed()F"), require=2)
    private float horizon$gear(float actual) {
        if (!horizon$linked()) return actual;
        int cap = horizon$limit;
        if (!horizon$live() || cap == 0 || !Float.isFinite(actual)) return 0;
        return Math.copySign(Math.min(Math.abs(actual), Math.abs(cap)), cap);
    }

    @ModifyExpressionValue(method={"updateTrackForces","updateWorldForces"}, at=@At(value="INVOKE",
            target="Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;getGroupBrakeStrength()F"), require=2)
    private float horizon$parkingBrake(float actual) {
        if (!horizon$linked() || horizon$live()) return actual;
        float level = RailClutch.brake(Math.abs(bogey.getMovementSpeed())) / 15f;
        return Math.max(actual, level * level);
    }
}
