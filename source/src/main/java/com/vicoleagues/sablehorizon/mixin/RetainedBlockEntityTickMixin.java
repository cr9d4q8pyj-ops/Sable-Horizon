package com.vicoleagues.sablehorizon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.server.RetainedBlockEntityTicks;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Level.class)
public abstract class RetainedBlockEntityTickMixin implements RetainedBlockEntityTicks {
    @Shadow protected abstract void tickBlockEntities();
    @Unique private boolean horizon$retainedOnly;
    @Unique private int horizon$lastTick = Integer.MIN_VALUE;

    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void horizon$recordTick(CallbackInfo callback) {
        if ((Object) this instanceof ServerLevel server)
            horizon$lastTick = server.getServer().getTickCount();
    }

    @Override
    public void horizon$tickIfIdle() {
        ServerLevel server = (ServerLevel) (Object) this;
        if (horizon$lastTick == server.getServer().getTickCount() || !server.tickRateManager().runsNormally()
                || !RetentionManager.hasRetainedEntries(server)) return;
        horizon$retainedOnly = true;
        try {
            tickBlockEntities();
        } finally {
            horizon$retainedOnly = false;
        }
    }

    @WrapOperation(method = "tickBlockEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;shouldTickBlocksAt(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean horizon$selectMachinery(Level level, BlockPos pos, Operation<Boolean> original) {
        // Vanilla still calls tickBlockEntities for the first 300 empty ticks, but filters
        // retained ship positions out through shouldTickBlocksAt. Let those through in the
        // normal pass so onboard machinery (burner, furnace, motor) never pauses; the Post
        // event only supplies a pass when vanilla skips tickBlockEntities entirely.
        if (level instanceof ServerLevel server && RetentionManager.hasRetainedEntries(server)
                && RetentionManager.shouldRetain(NavigationAccess.subAt(server, pos)))
            return true;
        return !horizon$retainedOnly && original.call(level, pos);
    }
}
