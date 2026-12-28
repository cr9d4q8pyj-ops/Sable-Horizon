package com.vicoleagues.sablehorizon.mixin;

import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;
import dev.ryanhcode.sable.api.block.propeller.BlockEntitySubLevelPropellerActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Fixed-axis propellers only. Leave kinetic cost, pressure and rotor spin-up to Aeronautics. */
@Pseudo
@Mixin(targets={
        "dev.eriksonn.aeronautics.content.blocks.propeller.small.andesite.AndesitePropellerBlockEntity",
        "dev.eriksonn.aeronautics.content.blocks.propeller.small.wooden.WoodenPropellerBlockEntity"
},remap=false)
public abstract class SmallPropellerMixin implements NativeEngine, BlockEntitySubLevelPropellerActor {
    @Override public ThrustAllocator.Jet nozzle(ServerSubLevel body){
        var prop=getPropeller();
        var p=prop.getBlockPos();
        var arm=new Vector3d(p.getX()+.5,p.getY()+.5,p.getZ()+.5).sub(body.getMassTracker().getCenterOfMass());
        double value=prop.isActive()?prop.getScaledThrust():0;
        var dir=value<0?prop.getBlockDirection().getOpposite():prop.getBlockDirection();
        var axis=new Vector3d(dir.getStepX(),dir.getStepY(),dir.getStepZ());
        return new ThrustAllocator.Jet(arm,axis,Double.isFinite(value)?Math.abs(value):0,0);
    }
    @Override public void sable$physicsTick(ServerSubLevel body,RigidBodyHandle handle,double dt){
        var be=(net.minecraft.world.level.block.entity.BlockEntity)(Object)this;
        var data=be.getPersistentData();
        String key="sablehorizon:managed_propeller";
        if(NativeEngine.managed(body)){
            if(!data.getBoolean(key)){data.putBoolean(key,true);be.setChanged();}
            return;
        }
        if(data.getBoolean(key)){
            if(!getPropeller().isActive()){data.remove(key);be.setChanged();}
            return;
        }
        BlockEntitySubLevelPropellerActor.super.sable$physicsTick(body,handle,dt);
    }
}
