package com.vicoleagues.sablehorizon.mixin;

import ace.flight.api.IFCCThruster;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import dev.ryanhcode.sable.api.block.propeller.BlockEntityPropeller;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Air acts opposite the allocated body force, including a reversed gyro bearing. */
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.propeller.behaviour.PropellerActorBehaviour", remap = false)
public abstract class PropellerAirflowMixin {
    @Shadow @Final protected BlockEntityPropeller propeller;
    @Shadow private Vector3dc thrustDirection;

    @Inject(method = "getAirflowTickSpeed", at = @At("RETURN"), cancellable = true)
    private void horizon$airflowDirection(CallbackInfoReturnable<Float> result) {
        result.setReturnValue((float) horizon$airDirection(result.getReturnValue()));
    }

    @Redirect(method = "pushEntities", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/block/propeller/BlockEntityPropeller;getThrust()D"))
    private double horizon$entityAirDirection(BlockEntityPropeller source) {
        return horizon$airDirection(source.getThrust());
    }

    @Unique
    private double horizon$airDirection(double nativeValue) {
        if (!(propeller instanceof BlockEntity entity) || !(propeller instanceof IFCCThruster engine)
                || entity.getLevel() == null || !engine.isFCCLinked()) return nativeValue;
        var owner = engine.getFCCLinkedComputerPos();
        if (owner == null || !entity.getLevel().hasChunkAt(owner)
                || !(entity.getLevel().getBlockEntity(owner) instanceof CockpitControl)) return nativeValue;
        // The gyro adapter sets tiltVector/thrustDirection to -allocatedForce.
        // Its client packet includes this axis, but not the allocated force vector.
        if (entity.getClass().getName().equals(
                "dev.eriksonn.aeronautics.content.blocks.propeller.bearing.gyroscopic_propeller_bearing.GyroscopicPropellerBearingBlockEntity")) {
            return Math.abs(nativeValue);
        }
        double[] force = engine.getFCCDebugAllocatedForce();
        if (force == null || force.length != 3 || thrustDirection == null) return nativeValue;
        double projection = thrustDirection.x() * force[0] + thrustDirection.y() * force[1] + thrustDirection.z() * force[2];
        return Double.isFinite(projection) && Math.abs(projection) > 1e-9
                ? Math.copySign(Math.abs(nativeValue), -projection) : nativeValue;
    }
}
