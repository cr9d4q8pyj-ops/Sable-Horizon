package com.vicoleagues.sablehorizon.mixin;

import com.vicoleagues.sablehorizon.compat.RailConnections;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity", remap = false)
public interface BogeyConnectionMixin extends RailConnections {
    @Override @Accessor("connectionFront") BlockPos horizon$getFront();
    @Override @Accessor("connectionBack") BlockPos horizon$getBack();
}
