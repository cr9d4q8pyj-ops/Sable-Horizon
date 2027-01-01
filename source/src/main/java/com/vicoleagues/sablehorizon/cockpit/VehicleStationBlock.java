package com.vicoleagues.sablehorizon.cockpit;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/** Station outputs weak redstone power 15 while a vehicle is stably docked. */
public final class VehicleStationBlock extends BaseEntityBlock implements IWrenchable {
    public static final MapCodec<VehicleStationBlock> CODEC=simpleCodec(VehicleStationBlock::new);
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty POWERED=BlockStateProperties.POWERED;
    public VehicleStationBlock(Properties properties) {
        super(properties);registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH).setValue(POWERED,false));
    }
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,POWERED);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(FACING,context.getHorizontalDirection().getOpposite());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(FACING)));}
    @Override public BlockState getRotatedBlockState(BlockState state,Direction face){return state.setValue(FACING,state.getValue(FACING).getClockWise());}
    @Override public RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return CockpitContent.INFO_ENTITY.get().create(pos,state);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        return level.isClientSide?null:createTickerHelper(type,CockpitContent.INFO_ENTITY.get(),(world,pos,current,entity)->entity.serverTick());
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(!player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(player instanceof ServerPlayer server)NavigationMenus.openBlock(server,pos,false);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected boolean isSignalSource(BlockState state){return true;}
    @Override protected int getSignal(BlockState state,BlockGetter level,BlockPos pos,Direction direction) {
        if (direction==Direction.UP || !state.getValue(POWERED)) return 0;
        // The saved POWERED block state may be read before the first tick after reload.
        if (level instanceof ServerLevel server) {
            if (!(NavigationAccess.entity(server, pos) instanceof MachineInfoBlockEntity info)) return 0;
            if (info.transportMode()==com.vicoleagues.sablehorizon.navigation.TransportMode.RAIL && !info.railSignal()) return 0;
        }
        return 15;
    }
    public static void power(ServerLevel level,BlockPos pos,boolean powered) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return;
        var state=chunk.getBlockState(pos);
        if(!state.is(CockpitContent.STATION.get())||state.getValue(POWERED)==powered)return;
        level.setBlock(pos,state.setValue(POWERED,powered),Block.UPDATE_CLIENTS);
        notifyLoadedNeighbors(level,pos);
    }
    private static void notifyLoadedNeighbors(ServerLevel level,BlockPos pos) {
        for(Direction direction:Direction.values()) {
            var neighbor=pos.relative(direction);
            if(level.getChunkSource().getChunkNow(neighbor.getX()>>4,neighbor.getZ()>>4)!=null)
                level.neighborChanged(neighbor,CockpitContent.STATION.get(),pos);
        }
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moving) {
        if(!state.is(replacement.getBlock())&&level instanceof ServerLevel server) {
            if(NavigationAccess.entity(server,pos) instanceof MachineInfoBlockEntity info)info.removeStation();
            if(state.getValue(POWERED))notifyLoadedNeighbors(server,pos);
        }
        super.onRemove(state,level,pos,replacement,moving);
    }
}
