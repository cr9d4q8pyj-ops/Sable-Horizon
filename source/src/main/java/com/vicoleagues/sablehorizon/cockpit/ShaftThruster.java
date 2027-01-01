package com.vicoleagues.sablehorizon.cockpit;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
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
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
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
public final class ShaftThruster extends DirectionalKineticBlock implements IBE<ShaftThruster.Motor>, TransformableBlock {
    public static final IntegerProperty PART=IntegerProperty.create("part",0,13);
    public ShaftThruster(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(PART,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){
        super.createBlockStateDefinition(b);
        b.add(PART);
    }
    @Override public BlockState rotate(BlockState state,Rotation rotation){
        return ThrusterGroup.transform(state,rotation::rotate);
    }
    @Override public BlockState mirror(BlockState state,Mirror mirror){
        return ThrusterGroup.transform(state,mirror::mirror);
    }
    @Override public BlockState transform(BlockState state,StructureTransform t){
        return ThrusterGroup.transform(state,d->t.rotateFacing(t.mirrorFacing(d)));
    }

    @Override public void onRemove(BlockState before,Level world,BlockPos pos,BlockState after,boolean moving){
        super.onRemove(before,world,pos,after,moving);
        if(!(world instanceof ServerLevel server) || before.getValue(PART)==0)return;
        if(after.is(this) && (after.getValue(PART)==0 || after.getValue(FACING)==before.getValue(FACING)))return;
        // Wait until a whole Sable assembly or structure move has finished transferring its blocks.
        var group=ThrusterGroup.at(pos.immutable(),before);
        var main=ThrusterGroup.motor(server,group.anchor());
        if(main!=null)main.sampleTick=Long.MIN_VALUE;
        server.getServer().tell(new net.minecraft.server.TickTask(server.getServer().getTickCount(),()->group.checkAfterRemoval(server)));
    }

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
    static final int NEWTONS_PER_RPM = 1;
    private static final int MAX_THRUST = MAX_RPM * NEWTONS_PER_RPM;

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("sablehorizon.thruster.rating", NEWTONS_PER_RPM, MAX_THRUST)
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("sablehorizon.thruster.merge_hint").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("sablehorizon.thruster.merge_bonus").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("sablehorizon.thruster.drive_hint").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("sablehorizon.thruster.exhaust_hint").withStyle(ChatFormatting.YELLOW));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof Motor motor))
            return InteractionResult.PASS;
        if(player instanceof ServerPlayer server){
            if(player.isShiftKeyDown()){
                var result=ThrusterGroup.toggle(motor,server);
                boolean ok=result==ThrusterGroup.Result.MERGED || result==ThrusterGroup.Result.SPLIT;
                server.displayClientMessage(Component.translatable("sablehorizon.thruster."
                        +result.name().toLowerCase(java.util.Locale.ROOT),motor.tier()).withStyle(ok?ChatFormatting.AQUA:ChatFormatting.GOLD),true);
                if(ok)server.playNotifySound(SoundEvents.ANVIL_USE,SoundSource.BLOCKS,.35f,motor.size()==1?1.55f:.95f);
            }else server.displayClientMessage(motor.readout(),true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class Motor extends KineticBlockEntity implements BlockEntitySubLevelActor, NativeEngine {
        public Motor(BlockPos pos, BlockState state) {
            super(CockpitContent.THRUSTER_ENTITY.get(), pos, state);
        }
        // A single port pays the load of the complete engine. Additional ports
        // split that same load; never charge 4x/9x on every connected network.
        private boolean balanceQueued;
        @Override public float calculateStressApplied() {
            int width=size();
            return lastStressApplied = width==1 || level==null?8:8f*width*width/Math.max(1,input().connected());
        }
        void loadRate(float rate){
            if(!hasNetwork() || !(level instanceof ServerLevel))return;
            var network=getOrCreateNetwork();
            var old=network.members.get(this);
            if(old!=null && old!=rate)network.updateStressFor(this,lastStressApplied=rate);
        }
        // Kinetic propagation can precede ticking of a newly loaded chunk. Coalesce
        // port changes after propagation rather than mutating Create's maps mid-walk.
        private void queueBalance(){
            if(balanceQueued || !(level instanceof ServerLevel sl))return;
            balanceQueued=true;
            sl.getServer().tell(new net.minecraft.server.TickTask(sl.getServer().getTickCount(),()->{
                balanceQueued=false;
                if(!isRemoved() && level==sl && ThrusterGroup.motor(sl,worldPosition)==this && size()>1 && primary())balance();
            }));
        }
        private void balance(){
            var power=input();
            group().shareLoad(level,cells,power.connected());
        }

        public int size(){return ThrusterGroup.width(getBlockState().getValue(PART));}
        public boolean primary(){return ThrusterGroup.primary(getBlockState().getValue(PART));}
        // Geometry survives across frames, never cache another block entity or a chunk.
        private BlockState groupState;
        private BlockPos groupPos;
        private ThrusterGroup layout;
        private BlockPos[] cells;
        private ThrusterGroup.Power sample;
        private long sampleTick=Long.MIN_VALUE;
        private ThrusterGroup group(){
            if(groupState!=getBlockState() || !worldPosition.equals(groupPos)){
                groupState=getBlockState();
                groupPos=worldPosition;
                layout=ThrusterGroup.at(worldPosition,groupState);
                cells=null;
                sampleTick=Long.MIN_VALUE;
            }
            return layout;
        }
        private ThrusterGroup.Power input(){
            if(level==null)return ThrusterGroup.Power.OFF;
            if(!primary()){
                var leader=controller();
                return leader==null?ThrusterGroup.Power.OFF:leader.input();
            }
            var frame=group();
            long now=level.getGameTime();
            if(now!=sampleTick){
                if(cells==null){
                    cells=new BlockPos[size()*size()];
                    for(int i=0;i<cells.length;i++)cells[i]=frame.position(i);
                }
                sample=frame.power(level,cells);
                sampleTick=now;
            }
            return sample;
        }
        @Override public void onSpeedChanged(float previousSpeed){
            super.onSpeedChanged(previousSpeed);
            if(level!=null && getBlockState().hasProperty(PART) && size()>1){
                var leader=controller();
                if(leader!=null){
                    leader.sampleTick=Long.MIN_VALUE;
                    if(previousSpeed==0 || getSpeed()==0)leader.queueBalance();
                }
            }
        }
        public Vector3d center(){
            if(size()==1)return new Vector3d(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5);
            return group().center();
        }
        public BlockPos anchor(){return primary()?worldPosition:group().anchor();}
        public Motor controller(){
            if(primary())return this;
            if(level==null)return null;
            var m=ThrusterGroup.motor(level,anchor());
            return m!=null && m.primary() && m.group().equals(group())?m:null;
        }
        public boolean toggleMerge(){
            var result=ThrusterGroup.toggle(this,null);
            return result==ThrusterGroup.Result.MERGED || result==ThrusterGroup.Result.SPLIT;
        }
        private int capacity(){return MAX_THRUST*(size()==1?1:size()==2?5:12);}
        public double thrust(){
            if(!primary() || isRemoved())return 0;
            return size()==1?shaftPower():input().total();
        }
        /** Signed shaft speed about Create's positive world axis, independent of the thrust command. */
        private float shaftRpm() {
            float rpm = getSpeed();
            if (isRemoved() || isOverStressed() || !Float.isFinite(rpm)) return 0;
            return Math.clamp(rpm, -MAX_RPM, MAX_RPM);
        }
        double shaftPower() {
            return Math.abs(shaftRpm()) * NEWTONS_PER_RPM;
        }
        public double rotorRpm() {
            if (!primary() || isRemoved()) return 0;
            if (size() == 1) return shaftRpm();
            var power = input();
            return power.sign() * power.rpm();
        }

        @Override public com.vicoleagues.sablehorizon.navigation.ThrustAllocator.Jet nozzle(ServerSubLevel body) {
            var axis = getBlockState().getValue(FACING).getOpposite();
            var arm = center()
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
        public long particleTick=Long.MIN_VALUE;
        // A fixed test stand blows air but cannot apply a rigid-body impulse. Never
        // infer full throttle from RPM on a Sable plot, even before the first sample.
        public double exhaustPower(){
            if(level==null || !primary() || isRemoved())return 0;
            double available=thrust();
            if(!(available>0))return 0;
            if(!interlocked){
                var container=SubLevelContainer.getContainer(level);
                if(container!=null && !container.inBounds(worldPosition))
                    return EngineControlState.enabled(this)?available/capacity():0;
            }
            return Math.min(available,output/10.0)/capacity();
        }
        public double appliedThrust() {
            return Math.min(thrust(), output / 10.0);
        }
        private static String number(double value) {
            long tenths = Math.round(value * 10);
            return tenths % 10 == 0 ? Long.toString(tenths / 10) : Double.toString(tenths / 10.0);
        }
        private static String signedRpm(double value) {
            if(!Double.isFinite(value) || Math.abs(value)<.05)return "0";
            return (value>0?"+":"")+number(value);
        }
        private Component tier(){
            return Component.translatable("sablehorizon.thruster.tier"+size());
        }
        private Component readout() {
            var main=controller();
            if(main==null)return Component.translatable("sablehorizon.thruster.incomplete");
            double force=main.appliedThrust();
            var line=tier().copy().append(" · ").append(Component.translatable("sablehorizon.thruster.readout",
                    number(force), number(main.thrust())));
            double stand=force==0?main.exhaustPower():0;
            if(stand>0)line.append(" · ").append(Component.translatable("sablehorizon.thruster.stand",number(stand*100)+"%"));
            return line;
        }
        void resetOutput(){
            output=0; lastForce=sampleTick=Long.MIN_VALUE;
            if(size()==1)loadRate(8);
            else if(primary())queueBalance();
            if(level!=null && !level.isClientSide){
                lastSent=0;
                sendData();
            }
        }
        // Create invokes this with or without goggles, after its own stress panel.
        @Override public boolean addToTooltip(List<Component> lines, boolean sneaking) {
            super.addToTooltip(lines,sneaking);
            lines.add(Component.literal("    ").append(readout()).withStyle(ChatFormatting.AQUA));
            // Merge members share one rotor, but the inspected input may be stopped or opposed.
            var port=signedRpm(getSpeed());
            if(size()==1){
                lines.add(Component.literal("    ").append(Component.translatable("sablehorizon.thruster.direct",
                        port,signedRpm(rotorRpm()))).withStyle(ChatFormatting.GRAY));
            }else{
                var info=input();
                double front=info.sign()*info.rpm();
                lines.add(Component.literal("    ").append(Component.translatable("sablehorizon.thruster.group",
                        info.running(),size()*size(),signedRpm(front),capacity())).withStyle(ChatFormatting.GOLD));
                var socket=size()==3?Component.translatable("sablehorizon.thruster.counter",port,signedRpm(-front)):
                        Component.translatable("sablehorizon.thruster.speed",port);
                lines.add(Component.literal("    ").append(socket).withStyle(ChatFormatting.GRAY));
            }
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
                if(!primary()){step=plume=0;return;}
                // Accumulate the previous interval exactly once. Changing speed must not
                // multiply the new RPM by the age of the world and jump the rotor phase.
                step=(float)(rotorRpm() * (360.0 / (60 * 20)));
                float power=(float)exhaustPower();
                plume+=(power-plume)*(power>0?.24f:.5f);
                if(plume<.0001f)plume=0;
            }else{
                long now=level.getGameTime();
                if(size()>1 && level instanceof ServerLevel server){
                    boolean check=Math.floorMod(now+worldPosition.hashCode(),20)==0;
                    // A removed tile triggers immediate repair. Stagger the fallback across chunk boundaries.
                    if(check && (primary() || controller()==null))group().checkAfterRemoval(server);
                    if(check && size()>1 && primary())balance();
                }
                if(output!=0 && (lastForce<now-1 || thrust()==0))output=0;
                if(primary() && (now+worldPosition.hashCode())%3==0 && level instanceof ServerLevel server)
                    ThrusterExhaust.pulse(this,server.players());
                if(output!=lastSent && (output==0 || Math.floorMod(now+worldPosition.asLong(),6)==0)){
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
            if(client)output=Math.clamp(tag.getShort("JetOutput"),0,capacity()*10);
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
            if(!primary())return;
            if (interlocked) {
                // An unloaded corner cannot confirm a shutdown. Wait for a
                // complete, idle group before arming independent thrust again.
                var power=size()==1?null:input();
                if(power==null?getTheoreticalSpeed()==0:power.complete() && power.connected()==0){
                    interlocked=false;setChanged();
                }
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
            var point = center();
            var batch = new ForceTotal();
            batch.applyImpulseAtPoint(body.getMassTracker(), point, impulse);
            handle.applyForcesAndReset(batch);
        }
    }
}
