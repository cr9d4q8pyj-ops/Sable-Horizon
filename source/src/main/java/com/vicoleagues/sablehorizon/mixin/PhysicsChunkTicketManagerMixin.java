package com.vicoleagues.sablehorizon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.vicoleagues.sablehorizon.compat.OwnedPhysicsBody;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicket;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import java.util.Collection;
import java.util.UUID;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
public abstract class PhysicsChunkTicketManagerMixin {
    @Inject(method = "update", at = @At("HEAD"))
    private void horizon$guardRail(ServerLevel level, dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container,
            dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem system, PhysicsPipeline pipeline, double step,
            CallbackInfo callback) {
        RailIntegration.hooks.beforePhysics(level);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager;isChunkLoadedEnough(Lnet/minecraft/server/level/ServerLevel;II)Z", ordinal = 0), require = 1)
    private boolean horizon$retainAuxiliary(ServerLevel level, int x, int z, Operation<Boolean> original,
            @Local ArbitraryPhysicsObject object) {
        return object instanceof OwnedPhysicsBody owned && RetentionManager.shouldRetain(owned.horizon$getParent())
                || original.call(level, x, z);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;contains(J)Z", ordinal = 0), require = 1)
    private boolean horizon$ignoreOtherUnload(LongOpenHashSet unloaded, long chunk, Operation<Boolean> original,
            @Local ArbitraryPhysicsObject object) {
        // An unrelated object may already have marked this same world chunk.
        return !(object instanceof OwnedPhysicsBody owned && RetentionManager.shouldRetain(owned.horizon$getParent()))
                && original.call(unloaded, chunk);
    }

    @Inject(method = "wouldBeLoaded", at = @At("HEAD"), cancellable = true)
    private void horizon$allowOwnedBody(Level level, ArbitraryPhysicsObject object, CallbackInfoReturnable<Boolean> callback) {
        if (object instanceof OwnedPhysicsBody owned && RetentionManager.shouldRetain(owned.horizon$getParent())) {
            callback.setReturnValue(true);
        }
    }
    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Ljava/util/Collection;contains(Ljava/lang/Object;)Z"), require = 1)
    private boolean horizon$retain(Collection<?> tickets, Object candidate, Operation<Boolean> original) {
        return original.call(tickets, candidate)
                || candidate instanceof ServerSubLevel sub && RetentionManager.shouldRetain(sub);
    }

    @Inject(method = "inhabitChunk", at = @At("HEAD"), cancellable = true)
    private void horizon$noWorldTicket(ServerLevel level, DistanceManager distanceManager, UUID id,
            long time, long chunk, int x, int z, CallbackInfo callback) {
        ServerSubLevel sub = (ServerSubLevel) SubLevelContainer.getContainer(level).getSubLevel(id);
        if (sub != null && RetentionManager.shouldRetain(sub)
                && !SubLevelContainer.getContainer(level).collectForceLoadedSubLevels().contains(sub)) {
            // Honor other owners' native tickets. Horizon never creates one.
            callback.cancel();
        }
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager;addTicket(Lnet/minecraft/world/level/Level;Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;Lnet/minecraft/core/SectionPos;IIIIJ)Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicket;", ordinal = 0), require = 1)
    private PhysicsChunkTicket horizon$auxiliaryTerrain(PhysicsChunkTicketManager manager, Level level,
            PhysicsPipeline pipeline, SectionPos section, int x, int y, int z, int index, long time,
            Operation<PhysicsChunkTicket> original, @Local ArbitraryPhysicsObject object) {
        boolean retained = object instanceof OwnedPhysicsBody owned && RetentionManager.shouldRetain(owned.horizon$getParent());
        return horizon$skipMissing(level, x, z, retained) ? null : original.call(manager, level, pipeline, section, x, y, z, index, time);
    }

    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager;addTicket(Lnet/minecraft/world/level/Level;Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;Lnet/minecraft/core/SectionPos;IIIIJ)Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicket;", ordinal = 1), require = 1)
    private PhysicsChunkTicket horizon$subLevelTerrain(PhysicsChunkTicketManager manager, Level level,
            PhysicsPipeline pipeline, SectionPos section, int x, int y, int z, int index, long time,
            Operation<PhysicsChunkTicket> original, @Local ServerSubLevel sub) {
        return horizon$skipMissing(level, x, z, RetentionManager.shouldRetain(sub)) ? null
                : original.call(manager, level, pipeline, section, x, y, z, index, time);
    }

    private static boolean horizon$skipMissing(Level level, int x, int z, boolean retained) {
        if (retained && level instanceof ServerLevel server && server.getChunkSource().getChunkNow(x, z) == null) {
            RetentionManager.recordMissingTerrain(server);
            // The pinned release never dereferences this return value (verified class hash).
            return true;
        }
        return false;
    }
}
