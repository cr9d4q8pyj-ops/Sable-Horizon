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
    @WrapOperation(method = "processUnload", at = @At(value = "INVOKE", target = "Ljava/util/Collection;contains(Ljava/lang/Object;)Z"), require = 1)
    private boolean horizon$retain(Collection<?> tickets, Object candidate, Operation<Boolean> original) {
        return original.call(tickets, candidate)
                || candidate instanceof ServerSubLevel sub && RetentionManager.shouldRetain(sub);
    }
}
