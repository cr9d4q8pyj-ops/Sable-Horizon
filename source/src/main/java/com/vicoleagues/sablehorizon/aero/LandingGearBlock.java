package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The original registry entry remains valid for schematics and already assembled aircraft. */
public final class LandingGearBlock extends AirframeBlock {
    public static final EnumProperty<GearSize> SIZE=EnumProperty.create("size",GearSize.class);
    private static final VoxelShape[][] SHAPES=new VoxelShape[3][2];
    static{
        for(var size:GearSize.values()){
            double radius=size.radius()*16,halfWidth=switch(size){case SMALL->3;case MEDIUM->5;case LARGE->6;};
            // Retain the original medium collision envelope for legacy trainers.
            double h=size==GearSize.MEDIUM?9:radius*2;
            double r=size==GearSize.MEDIUM?6:radius;
            SHAPES[size.ordinal()][0]=Shapes.or(Block.box(8-halfWidth,0,8-r,8+halfWidth,h,8+r),
                    Block.box(2,Math.min(8,h-1),4,14,16,12));
            SHAPES[size.ordinal()][1]=Shapes.or(Block.box(8-r,0,8-halfWidth,8+r,h,8+halfWidth),
                    Block.box(4,Math.min(8,h-1),2,12,16,14));
        }
    }
    public LandingGearBlock(){
        super(Kind.GEAR,false);
        registerDefaultState(defaultBlockState().setValue(SIZE,GearSize.MEDIUM));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){
        super.createBlockStateDefinition(builder);
        builder.add(SIZE);
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter world,BlockPos pos,CollisionContext ctx){
        return SHAPES[state.getValue(SIZE).ordinal()][state.getValue(FACING).getAxis()==Direction.Axis.X?1:0];
    }
    private static boolean adjust(ServerPlayer player,BlockPos pos,BlockState state,GearSize size){
        var level=player.serverLevel();
        if(!canEdit(player,pos) || level.getBlockState(pos)!=state)return false;
        var body=NavigationAccess.subAt(level,pos);
        if(body!=null && NavigationData.get(level).bindings.containsKey(body.getUniqueId())){
            player.displayClientMessage(Component.translatable("sablehorizon.gear.bound"),true);
            return false;
        }
        if(size!=state.getValue(SIZE)){
            if(!level.setBlockAndUpdate(pos,state.setValue(SIZE,size)))return false;
            NativeEngine.Layout.invalidate(body);
            level.playSound(null,pos,SoundEvents.IRON_TRAPDOOR_CLOSE,SoundSource.BLOCKS,.5f,1.3f);
        }
        player.displayClientMessage(Component.translatable("sablehorizon.gear.selected",size.title(),
                (int)(size.radius()*32),(int)(size.travel()*16),Component.translatable("sablehorizon.direction."+state.getValue(FACING).getName())),true);
        return true;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(!player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(player instanceof ServerPlayer server && !adjust(server,pos,state,state.getValue(SIZE).next()))return InteractionResult.FAIL;
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level level,BlockPos pos,
            Player player,InteractionHand hand,BlockHitResult hit){
        var size=hand==InteractionHand.MAIN_HAND?ExternalWheels.tire(stack):null;
        if(size==null)return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if(player instanceof ServerPlayer server && !adjust(server,pos,state,size))return ItemInteractionResult.FAIL;
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public void appendHoverText(ItemStack stack,Item.TooltipContext context,List<Component> lines,TooltipFlag flag){
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("sablehorizon.gear.select").withStyle(ChatFormatting.GOLD));
    }
}
