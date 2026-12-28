package com.vicoleagues.sablehorizon.cockpit;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/** FACING points out of the nozzle. Only the opposite side accepts a shaft. */
public final class ShaftThruster extends DirectionalKineticBlock implements IBE<ShaftThruster.Motor> {
    public ShaftThruster(Properties properties) { super(properties); }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }
    @Override public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }
    @Override public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING).getOpposite();
    }
    @Override public Class<Motor> getBlockEntityClass() { return Motor.class; }
    @Override public BlockEntityType<Motor> getBlockEntityType() { return CockpitContent.THRUSTER_ENTITY.get(); }

    private static final int MAX_RPM = 256;
    private static final int NEWTONS_PER_RPM = 1;
    private static final int MAX_THRUST = MAX_RPM * NEWTONS_PER_RPM;

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("sablehorizon.thruster.rating", NEWTONS_PER_RPM, MAX_THRUST)
                .withStyle(ChatFormatting.GRAY));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof Motor motor))
            return InteractionResult.PASS;
        if (!level.isClientSide) player.displayClientMessage(motor.readout(),true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class Motor extends KineticBlockEntity implements BlockEntitySubLevelActor, NativeEngine {
        public Motor(BlockPos pos, BlockState state) {
            super(CockpitContent.THRUSTER_ENTITY.get(), pos, state);
        }
        @Override public float calculateStressApplied() { return lastStressApplied = 8; }

        public double thrust() {
            float rpm = getSpeed();
            if (isRemoved() || isOverStressed() || !Float.isFinite(rpm)) return 0;
            return Math.min(MAX_RPM, Math.abs(rpm)) * NEWTONS_PER_RPM;
        }

        @Override public com.vicoleagues.sablehorizon.navigation.ThrustAllocator.Jet nozzle(ServerSubLevel body) {
            var axis = getBlockState().getValue(FACING).getOpposite();
            var arm = new Vector3d(worldPosition.getX()+.5, worldPosition.getY()+.5, worldPosition.getZ()+.5)
                    .sub(body.getMassTracker().getCenterOfMass());
            return new com.vicoleagues.sablehorizon.navigation.ThrustAllocator.Jet(arm,
                    new Vector3d(axis.getStepX(),axis.getStepY(),axis.getStepZ()),thrust(),0);
        }

        // A broken cockpit must not turn a throttled jet into a full-power standalone jet.
        private boolean interlocked;
        // Last applied force in tenths of a newton. Network only, never restored from disk.
        // A turning shaft can be idling, interlocked or only partly loaded.
        private int output, lastSent;
        private long lastForce=Long.MIN_VALUE;
        public float angle, step, plume;
        public double appliedThrust() {
            return Math.min(thrust(), output / 10.0);
        }
        private static String number(double value) {
            long tenths = Math.round(value * 10);
            return tenths % 10 == 0 ? Long.toString(tenths / 10) : Double.toString(tenths / 10.0);
        }
        private Component readout() {
            return Component.translatable("sablehorizon.thruster.readout", number(appliedThrust()), number(thrust()));
        }
        // Create invokes this with or without goggles, after its own stress panel.
        @Override public boolean addToTooltip(List<Component> lines, boolean sneaking) {
            super.addToTooltip(lines,sneaking);
            lines.add(Component.literal("    ").append(readout()).withStyle(ChatFormatting.AQUA));
            float rpm = getSpeed();
            lines.add(Component.literal("    ").append(Component.translatable("sablehorizon.thruster.speed",
                    number(Float.isFinite(rpm) ? Math.abs(rpm) : 0))).withStyle(ChatFormatting.GRAY));
            return true;
        }
        public void showForce(double force){
            if(level==null||level.isClientSide)return;
            long now=level.getGameTime();
            if(lastForce==now)return;
            lastForce=now;
            output=Double.isFinite(force) ? (int)Math.round(Math.clamp(force,0,thrust())*10) : 0;
        }
        @Override public void tick(){
            super.tick();
            if(level==null)return;
            if(level.isClientSide){
                angle=(angle+step)%360;
                float rpm=getSpeed();
                float goal=Float.isFinite(rpm)&&!isOverStressed()?Math.clamp(rpm,-MAX_RPM,MAX_RPM)*.3f:0;
                step+=(goal-step)*.18f;
                if(Math.abs(step)<.01f)step=0;
                plume+=((float)(appliedThrust()/MAX_THRUST)-plume)*.24f;
            }else{
                long now=level.getGameTime();
                if(lastForce<now-2 || thrust()==0)output=0;
                if(output!=lastSent && Math.floorMod(now+worldPosition.asLong(),6)==0){
                    lastSent=output;
                    sendData();
                }
            }
        }
        @Override protected void write(net.minecraft.nbt.CompoundTag tag,net.minecraft.core.HolderLookup.Provider lookup,boolean client){
            super.write(tag,lookup,client);
            if(client)tag.putShort("JetOutput",(short)output);
            if(interlocked)tag.putBoolean("HorizonInterlocked",true);
        }
        @Override protected void read(net.minecraft.nbt.CompoundTag tag,net.minecraft.core.HolderLookup.Provider lookup,boolean client){
            super.read(tag,lookup,client);
            if(client)output=Math.clamp(tag.getShort("JetOutput"),0,MAX_THRUST*10);
            interlocked=tag.getBoolean("HorizonInterlocked");
        }
        protected final void interlock(){
            if (!interlocked) { interlocked=true; setChanged(); }
        }
        @Override public void sable$physicsTick(ServerSubLevel body, RigidBodyHandle handle, double dt) {
            if (NativeEngine.managed(body)) {
                interlock();
                return;
            }
            if (interlocked) {
                if (getTheoreticalSpeed()==0) { interlocked=false; setChanged(); }
                return;
            }
            apply(body,handle,dt,thrust());
        }
        protected final void apply(ServerSubLevel body,RigidBodyHandle handle,double dt,double force) {
            if (!Double.isFinite(force) || !Double.isFinite(dt) || dt <= 0) return;
            showForce(force);
            if (force <= 0) return;
            var axis = getBlockState().getValue(FACING).getOpposite();
            var impulse = new Vector3d(axis.getStepX(), axis.getStepY(), axis.getStepZ()).mul(force * dt);
            var point = new Vector3d(worldPosition.getX()+.5, worldPosition.getY()+.5, worldPosition.getZ()+.5);
            var batch = new ForceTotal();
            batch.applyImpulseAtPoint(body.getMassTracker(), point, impulse);
            handle.applyForcesAndReset(batch);
        }
    }
}
