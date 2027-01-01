package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Only reached after the optional mod's ABI check. */
final class FlightAdapter {
    static final boolean INCLUDED=true;
    static BlockEntity create(BlockPos pos,BlockState state){
        return new com.vicoleagues.sablehorizon.compat.flight.FlightCockpit(pos,state);
    }
    static void rightClick(PlayerInteractEvent.RightClickBlock event,ItemStack stack){
        com.vicoleagues.sablehorizon.compat.flight.EngineControlToolGun.rightClick(event,stack);
    }
    static ShaftThruster.Motor motor(BlockPos pos,BlockState state){return new LinkedMotor(pos,state);}

    /** FC 0.6.2 delegates physical output of IFCCThruster entries to their owner. */
    private static final class LinkedMotor extends ShaftThruster.Motor implements ace.flight.api.IFCCThruster, FlightCockpit.DrivenShaft {
        private BlockPos owner;
        private boolean active;
        private double demand;
        private long written;
        LinkedMotor(BlockPos pos,BlockState state){super(pos,state);}
        @Override public void setFCCLinked(BlockPos self,BlockPos computer){
            if(primary() && worldPosition.equals(self) && (owner==null || owner.equals(computer)))owner=computer.immutable();
        }
        @Override public void clearFCCLinked(){owner=null;active=false;demand=0;}
        @Override public boolean availableToAirplane(){return owner==null;}
        @Override public boolean isFCCLinked(){return owner!=null;}
        @Override public BlockPos getFCCLinkedComputerPos(){return owner;}
        @Override public net.minecraft.core.Direction getFCCNozzleDir(){return getBlockState().getValue(ShaftThruster.FACING);}
        @Override public float getFCCMaxThrust(){return (float)thrust();}
        @Override public float getFCCHalfAngleDeg(){return 0;}
        @Override public BlockPos getFCCLinkAnchorPos(BlockPos self){return anchor();}
        @Override public float[] getFCCThrustCenterOffset(){
            var offset=center().sub(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5);
            return new float[]{(float)offset.x,(float)offset.y,(float)offset.z};
        }
        @Override public boolean isFCCActive(){return thrust()>0;}
        @Override public void setFCCControlActive(boolean value){active=value;if(!value)demand=0;}
        @Override public void setFCCAllocatedForce(double[] f){
            var d=getFCCNozzleDir().getOpposite();
            double along=d.getStepX()*f[0]+d.getStepY()*f[1]+d.getStepZ()*f[2];
            demand=Double.isFinite(along)?Math.clamp(along,0,thrust()):0;
            written=level==null?0:level.getGameTime();
        }
        @Override public double getFCCDebugAppliedForceMagnitude(){
            return active&&owner!=null&&level!=null&&level.getGameTime()-written<=1?Math.min(demand,thrust()):0;
        }
        @Override public void sable$physicsTick(dev.ryanhcode.sable.sublevel.ServerSubLevel body,
                dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle handle,double dt){
            if(owner==null){super.sable$physicsTick(body,handle,dt);return;}
            interlock();
            var be=com.vicoleagues.sablehorizon.navigation.NavigationAccess.entity(body.getLevel(),owner);
            if(!(be instanceof ace.flight.block.FlightControlComputerBlockEntity computer)||be.isRemoved()
                    ||com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(body.getLevel(),owner)!=body){
                clearFCCLinked();return;
            }
            // A Horizon cockpit applies after allocating the whole group, so the
            // motor cannot accidentally apply the previous substep's command or double it.
            if(!(computer instanceof FlightCockpit) && computer.working && !computer.workDryRun)
                apply(body,handle,dt,getFCCDebugAppliedForceMagnitude());
        }
        @Override public void applyAllocation(BlockPos computer,dev.ryanhcode.sable.sublevel.ServerSubLevel body,
                dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle handle,double dt){
            if(!computer.equals(owner) || !primary() ||
                    com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(body.getLevel(),worldPosition)!=body)return;
            interlock();
            apply(body,handle,dt,getFCCDebugAppliedForceMagnitude());
        }
    }
}
