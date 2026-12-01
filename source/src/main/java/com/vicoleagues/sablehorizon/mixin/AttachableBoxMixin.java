package com.vicoleagues.sablehorizon.mixin;

import com.vicoleagues.sablehorizon.compat.OwnedPhysicsBody;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.crystaelix.simurail.api.physics.AttachableBoxPhysicsObject", remap = false)
public interface AttachableBoxMixin extends OwnedPhysicsBody {
    @Override @Accessor("parent") ServerSubLevel horizon$getParent();
}
