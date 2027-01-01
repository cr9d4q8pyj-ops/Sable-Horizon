package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DirectionalBlock;

/**
 * External shafts and already running motors are inputs only. A creative motor directly feeding
 * a bogey at zero RPM when selected may be operated by that group until someone adjusts it.
 */
final class RailPower {
    private static final String STARTER = "SableHorizonRailStarter";
    private static final String TARGET = "SableHorizonRailRPM";
    private RailPower() {}

    static CreativeMotorBlockEntity motor(PhysicsBogeyBlockEntity b) {
        if (b.isUnpowered()) return null;
        var level = (ServerLevel)b.getLevel();
        Direction axis = b.getFacing();
        for (var side : new Direction[]{axis, axis.getOpposite()}) {
            var pos = b.getBlockPos().relative(side);
            if (NavigationAccess.entity(level, pos) instanceof CreativeMotorBlockEntity motor
                    && motor.getBlockState().getValue(DirectionalBlock.FACING) == side.getOpposite())
                return motor;
        }
        return null;
    }

    private static boolean belongs(CreativeMotorBlockEntity motor, UUID link) {
        return motor != null && !motor.isRemoved() && motor.getPersistentData().hasUUID(STARTER)
                && motor.getPersistentData().getUUID(STARTER).equals(link);
    }

    static void select(PhysicsBogeyBlockEntity b, UUID link) {
        var motor = motor(b);
        if (motor == null || motor.generatedSpeed.getValue() != 0) return;
        motor.getPersistentData().putUUID(STARTER, link);
        motor.getPersistentData().putInt(TARGET, 0);
        motor.setChanged();
    }

    static void forget(CreativeMotorBlockEntity motor, UUID link) {
        if (!belongs(motor, link)) return;
        motor.getPersistentData().remove(STARTER);
        motor.getPersistentData().remove(TARGET);
        motor.setChanged();
    }

    static double factor() {
        return com.crystaelix.simurail.config.SimurailConfig.server().physics.axleTargetSpeedFactor.get();
    }
    static double top(){return RailBraking.top(factor());}
    static boolean ready(PhysicsBogeyBlockEntity b, UUID link) {
        if (b.isUnpowered() || b.getStressSign() == 0) return false;
        float input = b.getSpeed();
        if (Float.isFinite(input) && Math.abs(input) > .001 && b.calculateStressApplied() > 0) return true;
        var motor = motor(b);
        return belongs(motor, link) && motor.getPersistentData().getInt(TARGET) == 0
                && motor.generatedSpeed.getValue() == 0;
    }

    static void set(CreativeMotorBlockEntity motor, UUID link, int limit) {
        if (!belongs(motor, link)) return;
        int previous = motor.getPersistentData().getInt(TARGET);
        if (motor.generatedSpeed.getValue() != previous) {
            // A manual override wins, including turning off an active motor.
            forget(motor, link);
            return;
        }
        int target = limit * motor.getBlockState().getValue(DirectionalBlock.FACING).getAxisDirection().getStep();
        if (target == previous) return;
        motor.getPersistentData().putInt(TARGET, target);
        motor.generatedSpeed.setValue(target);
        motor.setChanged();
    }
}
