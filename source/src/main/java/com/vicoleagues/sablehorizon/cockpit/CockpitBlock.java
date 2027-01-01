package com.vicoleagues.sablehorizon.cockpit;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

public final class CockpitBlock extends BaseEntityBlock implements IRotate, IWrenchable {
    public static final MapCodec<CockpitBlock> CODEC = simpleCodec(CockpitBlock::new);
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    public CockpitBlock(Properties properties) { super(properties);registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH)); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(FACING,context.getHorizontalDirection().getOpposite());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(FACING)));}
    @Override public BlockState getRotatedBlockState(BlockState state,Direction face){return state.setValue(FACING,state.getValue(FACING).getClockWise());}
    protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return CockpitContent.CAB_ENTITY.get().create(pos, state); }
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction direction) { return false; }
    public Direction.Axis getRotationAxis(BlockState state) { return Direction.Axis.Y; }
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return createTickerHelper(type, CockpitContent.CAB_ENTITY.get(), (world, pos, current, entity) -> {
            var control = (CockpitControl) entity;
            if (control.tuning().railway()) control.tuning().rail().tick(entity);
            else control.cockpitTick();
        });
    }
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if(!player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(player.isShiftKeyDown()&&player instanceof net.minecraft.server.level.ServerPlayer server) {
            var sub=com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(server.serverLevel(),pos);
            if(sub!=null) {
                var binding=com.vicoleagues.sablehorizon.navigation.NavigationData.get(server.serverLevel()).bindings.get(sub.getUniqueId());
                if(binding!=null&&(binding.owner.equals(player.getUUID())||player.hasPermissions(2))) {
                    com.vicoleagues.sablehorizon.navigation.NavigationService.unbind(server.serverLevel(),sub.getUniqueId());
                    player.displayClientMessage(Component.literal("已解除导航绑定与 Horizon 离线驻留"),false);
                }
            }
            return InteractionResult.SUCCESS;
        }
        if (player instanceof net.minecraft.server.level.ServerPlayer server) {
            com.vicoleagues.sablehorizon.navigation.NavigationMenus.openCockpit(server, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moving) {
        if(!state.is(replacement.getBlock())&&level instanceof net.minecraft.server.level.ServerLevel server) {
            var sub=com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(server,pos);
            if (level.getBlockEntity(pos) instanceof CockpitControl control && control.tuning().railway()) {
                control.tuning().rail().reset();
                if(sub!=null)com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitRemoved(server,sub.getUniqueId());
            } else if(sub!=null)com.vicoleagues.sablehorizon.navigation.NavigationService.unbind(server,sub.getUniqueId());
        }
        super.onRemove(state,level,pos,replacement,moving);
    }
}
