package com.vicoleagues.sablehorizon.aero;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import static com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind.*;

/** One reference design shared by the creative trainer command and the flying field. */
public final class Trainer {
    public static final int RPM=40;
    public static final BlockPos CAB=new BlockPos(0,0,-3), SEAT=new BlockPos(0,0,-1);
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private void put(int x,int y,int z,Block block){put(x,y,z,block.defaultBlockState());}
    private void put(int x,int y,int z,BlockState state){
        var pos=new BlockPos(x,y,z);
        if(blocks.putIfAbsent(pos,state)!=null)throw new IllegalArgumentException("Overlapping trainer parts at "+pos);
    }
    private Trainer(){
        var ivory=Blocks.WHITE_CONCRETE;
        var teal=Blocks.CYAN_CONCRETE;
        var gold=Blocks.YELLOW_CONCRETE;
        var navy=Blocks.BLUE_TERRACOTTA;
        var slab=Blocks.SMOOTH_QUARTZ_SLAB;
        for(int z=-5;z<=5;z++)put(0,-1,z,z==-5?gold:z==4?teal:navy);
        put(0,-2,-4,CockpitContent.part(GEAR));
        put(0,0,-5,Blocks.CUT_COPPER_SLAB);
        put(0,0,-4,ivory);
        put(0,0,-3,CockpitContent.CAB.get());
        put(0,0,-2,CockpitContent.PILOT.get());
        put(0,0,-1,AllBlocks.SEATS.get(DyeColor.ORANGE).get());
        for(int z=0;z<=8;z++)put(0,0,z,z==5||z==8?teal:z==6?gold:ivory);
        put(0,1,0,teal);put(0,1,1,Blocks.PRISMARINE_BRICK_SLAB);
        for(int z=7;z<=8;z++){
            put(0,1,z,CockpitContent.part(RUDDER));
            put(0,2,z,CockpitContent.part(RUDDER));
        }
        for(int side:new int[]{-1,1}){
            for(int z=-4;z<=3;z++){
                put(side,-1,z,z<-2||z>2?slab:teal);
                put(side,0,z,z==-4||z==3?slab:z>=-3&&z<=-1?Blocks.WAXED_CUT_COPPER_SLAB:ivory);
            }
            for(int span=2;span<=8;span++){
                int x=side*span;
                int leading=span<4?-1:span<6?0:1;
                put(x,0,leading,CockpitContent.part(WING));
                put(x,0,leading+1,CockpitContent.part(span>=5?AILERON:WING));
                if(span>=4)put(x,0,leading+2,CockpitContent.part(span>=5?AILERON:WING));
                if(span<=3)for(int y=0;y<=1;y++){
                    // One shaft per nacelle. Other ports may stay covered. Keep the trainer mass and trim.
                    if(span==2 && y==0)put(x,y,1,AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING,Direction.SOUTH));
                    else put(x,y,1,y==0?teal:ivory);
                    put(x,y,2,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH));
                }
            }
            put(2*side,-1,2,navy);
            put(2*side,-2,2,CockpitContent.part(GEAR));
            put(side*8,1,2,side<0?Blocks.RED_STAINED_GLASS:Blocks.LIME_STAINED_GLASS);
            for(int i=1;i<=3;i++)put(i*side,0,7,CockpitContent.part(ELEVATOR));
        }
    }

    public static Map<BlockPos,BlockState> blueprint(){return Collections.unmodifiableMap(new Trainer().blocks);}
    private static Rotation turn(Direction heading){
        return switch(heading){
            case NORTH -> Rotation.NONE;
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw new IllegalArgumentException("Horizontal heading required");
        };
    }
    public static int deploy(CommandSourceStack source){
        if(!(source.getEntity() instanceof ServerPlayer player) || !player.isCreative() || !player.getAbilities().mayBuild){
            source.sendFailure(Component.translatable("sablehorizon.trainer.creative"));return 0;
        }
        var level=player.serverLevel();
        var heading=player.getDirection();
        var center=player.blockPosition().relative(heading,11).above(2);
        try{
            var sub=assemble(level,center,heading,player);
            source.sendSuccess(()->Component.translatable("sablehorizon.trainer.ready",sub.getName()),false);
            return 1;
        } catch(IllegalArgumentException|IllegalStateException e){
            source.sendFailure(Component.translatable("sablehorizon.trainer.clear"));
            return 0;
        }
    }

    /** The origin is the centre of the main spar, two blocks above pavement. No terrain is replaced. */
    public static ServerSubLevel assemble(ServerLevel level,BlockPos origin,Direction heading,ServerPlayer builder){
        var turn=turn(heading);
        var a=origin.offset(new BlockPos(-8,-2,-5).rotate(turn));
        var b=origin.offset(new BlockPos(8,2,8).rotate(turn));
        var min=new BlockPos(Math.min(a.getX(),b.getX()),a.getY(),Math.min(a.getZ(),b.getZ()));
        var max=new BlockPos(Math.max(a.getX(),b.getX()),b.getY(),Math.max(a.getZ(),b.getZ()));
        var space=AABB.encapsulatingFullBlocks(min,max);
        var container=SubLevelContainer.getContainer(level);
        if(!level.getWorldBorder().isWithinBounds(space) || level.isOutsideBuildHeight(min.below())
                || level.isOutsideBuildHeight(max) || container.inBounds(min) || container.inBounds(max)
                || container.queryIntersecting(new BoundingBox3d(space)).iterator().hasNext()
                || !level.getEntities((net.minecraft.world.entity.Entity)null,space,e->!e.isSpectator()).isEmpty())throw new IllegalStateException("Occupied");
        for(var p:BlockPos.betweenClosed(min,max)){
            if(!level.hasChunkAt(p) || !level.getBlockState(p).isAir() || builder!=null&&!level.mayInteract(builder,p))
                throw new IllegalStateException("Runway obstructed");
            if(p.getY()==min.getY() && !level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP))
                throw new IllegalStateException("Runway uneven");
        }
        var installed=new LinkedHashMap<BlockPos,BlockState>();
        var ref=origin.offset(CAB.rotate(turn));
        ServerSubLevel sub;
        try{
            for(var e:blueprint().entrySet()){
                var p=origin.offset(e.getKey().rotate(turn));
                var state=e.getValue().rotate(turn);
                if(!level.setBlock(p,state,Block.UPDATE_CLIENTS))throw new IllegalStateException("Cannot place "+p);
                installed.put(p,state);
            }
            for(int side:new int[]{-1,1}){
                var jet=origin.offset(new BlockPos(side*2,0,2).rotate(turn));
                if(!(level.getBlockEntity(jet) instanceof ShaftThruster.Motor motor)||!motor.toggleMerge())
                    throw new IllegalStateException("Engine merge failed");
            }
            sub=SubLevelAssemblyHelper.assembleBlocks(level,ref,new ArrayList<>(installed.keySet()),
                    new BoundingBox3i(min.getX(),min.getY(),min.getZ(),max.getX()+1,max.getY()+1,max.getZ()+1));
        } catch(RuntimeException failed){
            installed.forEach((pos,state)->{
                if(level.getBlockState(pos).is(state.getBlock()))level.removeBlock(pos,false);
            });
            SableHorizon.LOG.warn("Trainer assembly failed at {}",origin,failed);
            throw failed;
        }
        var cab=Objects.requireNonNull(NavigationService.cockpit(sub));
        var control=(CockpitControl)cab;
        control.stopCockpit();
        control.tuning().mode(TransportMode.AIRPLANE);
        cab.setChanged();
        level.sendBlockUpdated(cab.getBlockPos(),cab.getBlockState(),cab.getBlockState(),Block.UPDATE_CLIENTS);
        sub.setName("云雀 01");
        // Publish bounds immediately, including for two commands within one server tick.
        sub.updateBoundingBox();
        sub.forceUpdateGlobalBounds();
        var offset=cab.getBlockPos().subtract(ref);
        for(var e:installed.entrySet())if(e.getValue().is(AllBlocks.CREATIVE_MOTOR.get())){
            if(level.getBlockEntity(e.getKey().offset(offset)) instanceof CreativeMotorBlockEntity motor)
                motor.generatedSpeed.setValue(RPM);
        }
        return sub;
    }
}
