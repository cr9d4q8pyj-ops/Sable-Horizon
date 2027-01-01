package com.vicoleagues.sablehorizon.cockpit;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

/** A fixed forward datum, shaped like a weather vane; never spins with wind. */
public final class LookHereBlock extends BaseEntityBlock implements IWrenchable {
    public static final MapCodec<LookHereBlock> CODEC=simpleCodec(LookHereBlock::new);
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape NS=Shapes.or(Block.box(3,0,3,13,2,13),Block.box(7,2,7,9,12,9),Block.box(3,11,1,13,16,15));
    private static final VoxelShape EW=Shapes.or(Block.box(3,0,3,13,2,13),Block.box(7,2,7,9,12,9),Block.box(1,11,3,15,16,13));
    public LookHereBlock(Properties properties) {super(properties);registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH));}
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(FACING,context.getHorizontalDirection());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(FACING)));}
    @Override public BlockState getRotatedBlockState(BlockState state,Direction face){return state.setValue(FACING,state.getValue(FACING).getClockWise());}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){return state.getValue(FACING).getAxis()==Direction.Axis.X?EW:NS;}
    private void invalidate(Level level,BlockPos pos){
        if(level instanceof net.minecraft.server.level.ServerLevel server)
            NativeEngine.Layout.invalidate(com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(server,pos));
    }
    @Override public void onRemove(BlockState from,Level level,BlockPos pos,BlockState to,boolean moving){
        super.onRemove(from,level,pos,to,moving);
        if(from!=to)invalidate(level,pos);
    }
    @Override public void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moving){
        super.onPlace(state,level,pos,old,moving);
        if(old!=state)invalidate(level,pos);
    }
    @Override public RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return CockpitContent.LOOK_ENTITY.get().create(pos,state);}
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(!player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(!level.isClientSide)player.displayClientMessage(Component.translatable("sablehorizon.look_here.direction",Component.translatable("sablehorizon.direction."+state.getValue(FACING).getName())),true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
