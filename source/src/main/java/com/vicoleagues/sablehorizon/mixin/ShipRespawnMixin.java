package com.vicoleagues.sablehorizon.mixin;

import com.vicoleagues.sablehorizon.navigation.NavigationData;
import it.unimi.dsi.fastutil.Pair;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import dev.ryanhcode.sable.mixinterface.respawn_point.ServerPlayerRespawnExtension;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sable 2.0.6 queues a second placement on the ship after the credits respawn. */
@Mixin(value = ServerPlayer.class, priority = 900)
public abstract class ShipRespawnMixin {
    @Unique private Pair<UUID, Vector3d> horizon$unsafeAnchor;

    @Dynamic("Sable 2.0.6 ServerPlayerRespawnExtension")
    @Inject(method = "sable$getQueuedFreeze", remap = false, at = @At("RETURN"), cancellable = true)
    private void horizon$skipUnsafeFreeze(CallbackInfoReturnable<Pair<UUID, Vector3d>> callback) {
        if (horizon$unsafeAnchor != null && callback.getReturnValue() == horizon$unsafeAnchor)
            callback.setReturnValue(null);
    }

    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("RETURN"), cancellable = true)
    private void horizon$guardShipBed(boolean keepEverything, DimensionTransition.PostDimensionTransition after,
            CallbackInfoReturnable<DimensionTransition> callback) {
        var target = callback.getReturnValue();
        if (target.pos().y >= target.newLevel().getMinBuildHeight()) return;
        var queued = ((ServerPlayerRespawnExtension) this).sable$getQueuedFreeze();
        if (queued == null) return;
        var binding = NavigationData.get(target.newLevel()).bindings.get(queued.first());
        if (binding == null || !binding.dimension.equals(target.newLevel().dimension().location().toString())) return;
        ServerPlayer player = (ServerPlayer) (Object) this;
        horizon$unsafeAnchor = queued;
        callback.setReturnValue(new DimensionTransition(player.server.overworld(), player, after));
    }
}
