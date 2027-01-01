package com.vicoleagues.sablehorizon.cockpit;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.server.level.ServerLevel;

/** Shared presentation and standard wrench removal; navigation logic is separate. */
public final class InformationalBlock extends BaseEntityBlock implements IWrenchable {
    public static final MapCodec<InformationalBlock> CODEC = simpleCodec(InformationalBlock::new);
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    public InformationalBlock(Properties properties) { super(properties);registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH)); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(FACING,context.getHorizontalDirection().getOpposite());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(FACING)));}
    @Override public BlockState getRotatedBlockState(BlockState state,Direction face){return state.setValue(FACING,state.getValue(FACING).getClockWise());}
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return CockpitContent.INFO_ENTITY.get().create(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        return level.isClientSide?null:createTickerHelper(type,CockpitContent.INFO_ENTITY.get(),(world,pos,current,entity)->entity.serverTick());
    }
    @Override protected int getSignal(BlockState state,net.minecraft.world.level.BlockGetter level,BlockPos pos,Direction face){
        return level instanceof ServerLevel server
                && com.vicoleagues.sablehorizon.navigation.NavigationAccess.entity(server,pos) instanceof MachineInfoBlockEntity radar
                && radar.departure(server,null,face)?15:0;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(!player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(player instanceof ServerPlayer server) com.vicoleagues.sablehorizon.navigation.NavigationMenus.openBlock(server,pos,state.is(CockpitContent.RADAR.get()));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moving) {
        if(!state.is(replacement.getBlock())&&level instanceof ServerLevel server
                &&com.vicoleagues.sablehorizon.navigation.NavigationAccess.entity(server,pos) instanceof MachineInfoBlockEntity info) info.removeStation();
        super.onRemove(state,level,pos,replacement,moving);
    }
}
