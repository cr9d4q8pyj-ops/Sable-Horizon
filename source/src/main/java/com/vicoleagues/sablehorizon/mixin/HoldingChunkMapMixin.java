package com.vicoleagues.sablehorizon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SubLevelHoldingChunkMap.class, remap = false)
public abstract class HoldingChunkMapMixin {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.server.level.ServerLevel level;
    @org.spongepowered.asm.mixin.injection.Inject(method="moveToUnloaded",at=@At("HEAD"),require=1)
    private void horizon$rememberUnloaded(ServerSubLevel sub,net.minecraft.world.level.ChunkPos pos,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        var radar=com.vicoleagues.sablehorizon.navigation.RadarContacts.get(level.getServer());
        for(var member:dev.ryanhcode.sable.api.SubLevelHelper.getLoadingDependencyChain(sub))radar.unloaded(member,pos);
    }
    @org.spongepowered.asm.mixin.injection.Inject(method="moveAndSaveSubLevel(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/sublevel/storage/serialization/SubLevelData;Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;Lnet/minecraft/world/level/ChunkPos;)Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;",at=@At("RETURN"),require=1)
    private void horizon$rememberStorage(ServerSubLevel sub,dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData data,
            dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer old,net.minecraft.world.level.ChunkPos pos,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer> ci){
        com.vicoleagues.sablehorizon.navigation.RadarContacts.get(level.getServer()).stored(level,data.uuid(),data.pose().position(),ci.getReturnValue());
    }
    @org.spongepowered.asm.mixin.injection.Inject(method="saveAll",at=@At("RETURN"),require=1)
    private void horizon$flushRadar(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        level.getServer().overworld().getDataStorage().save();
    }
    @WrapOperation(method = "processUnload", at = @At(value = "INVOKE", target = "Ljava/util/Collection;contains(Ljava/lang/Object;)Z"), require = 1)
    private boolean horizon$retain(Collection<?> tickets, Object candidate, Operation<Boolean> original) {
        return original.call(tickets, candidate)
                || candidate instanceof ServerSubLevel sub && RetentionManager.shouldRetain(sub);
    }
}
