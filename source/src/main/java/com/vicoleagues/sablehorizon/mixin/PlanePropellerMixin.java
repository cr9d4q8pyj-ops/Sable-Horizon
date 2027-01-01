package com.vicoleagues.sablehorizon.mixin;

import ace.flight.api.IFCCThruster;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import dev.ryanhcode.sable.api.block.propeller.BlockEntitySubLevelPropellerActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** FC commands rotor motion. Only the aircraft cockpit applies the resulting impulse.
 * Keep the actor tick, including Smart's hinge updates and Aeronautics airflow. */
@Pseudo
@Mixin(targets = {
        "dev.eriksonn.aeronautics.content.blocks.propeller.small.BasePropellerBlockEntity",
        "dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingBlockEntity"
}, remap = false)
public abstract class PlanePropellerMixin implements BlockEntitySubLevelPropellerActor, FlightCockpit.DrivenPropeller {
    @Override
    public void applyForces(ServerSubLevel body, Vec3 direction, double dt) {
        if ((Object)this instanceof IFCCThruster engine && engine.isFCCLinked()) {
            var owner=engine.getFCCLinkedComputerPos();
            if (owner!=null && NavigationAccess.entity(body.getLevel(),owner) instanceof FlightCockpit cockpit
                    && cockpit.accountsForPropeller(body,(BlockEntity)(Object)this)) return;
        }
        BlockEntitySubLevelPropellerActor.super.applyForces(body,direction,dt);
    }
}
