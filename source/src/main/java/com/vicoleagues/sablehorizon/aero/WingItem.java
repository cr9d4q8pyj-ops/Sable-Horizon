package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import java.util.function.Predicate;
import net.createmod.catnip.placement.IPlacementHelper;
import net.createmod.catnip.placement.PlacementHelpers;
import net.createmod.catnip.placement.PlacementOffset;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** The same Catnip helper drives Create's placement preview and the server's choice of edge. */
public final class WingItem extends BlockItem {
    private static final int HORIZONTAL=PlacementHelpers.register(new Helper(Kind.WING));
    private static final int VERTICAL=PlacementHelpers.register(new Helper(Kind.RUDDER));
    private final Kind kind;

    public WingItem(AirframeBlock block){
        super(block,new Properties());
        kind=block.kind;
    }

    @Override public InteractionResult useOn(UseOnContext context){
        var player=context.getPlayer();
        var level=context.getLevel();
        var pos=context.getClickedPos();
        var source=level.getBlockState(pos);
        var helper=PlacementHelpers.get(kind==Kind.RUDDER?VERTICAL:HORIZONTAL);
        if(player==null || !helper.matchesState(source))return super.useOn(context);

        Direction face=context.getClickedFace();
        var hit=new BlockHitResult(context.getClickLocation(),face,pos,context.isInside());
        if(!player.isShiftKeyDown()){
            var offset=helper.getOffset(player,level,source,pos,hit,context.getItemInHand());
            // A full plane must not fall through to a placement along its normal.
            if(!offset.isSuccessful())return InteractionResult.FAIL;
            var delta=offset.getBlockPos().subtract(pos);
            face=Direction.fromDelta(delta.getX(),delta.getY(),delta.getZ());
        }
        var target=pos.relative(face);
        if(!player.mayUseItemAt(target,face,context.getItemInHand())
                || player instanceof ServerPlayer server && (!AirframeBlock.canEdit(server,pos)
                || !AirframeBlock.canEdit(server,target)))return InteractionResult.FAIL;

        // Only redirect the clicked face. BlockItem still checks collisions, applies components,
        // consumes the held item and runs the normal placement transaction for both hands.
        return super.useOn(new UseOnContext(level,player,context.getHand(),context.getItemInHand(),hit.withDirection(face)));
    }

    private record Helper(Kind plane) implements IPlacementHelper {
        @Override public Predicate<ItemStack> getItemPredicate(){
            return stack->stack.getItem() instanceof WingItem item && plane.sharesPlane(item.kind);
        }
        @Override public Predicate<BlockState> getStatePredicate(){
            return state->state.getBlock() instanceof AirframeBlock block && plane.sharesPlane(block.kind);
        }
        @Override public PlacementOffset getOffset(Player player,Level level,BlockState state,BlockPos pos,BlockHitResult hit){
            return getOffset(player,level,state,pos,hit,player.getMainHandItem());
        }
        @Override public PlacementOffset getOffset(Player player,Level level,BlockState state,BlockPos pos,
                                                   BlockHitResult hit,ItemStack held){
            if(player.isShiftKeyDown() || !(held.getItem() instanceof WingItem item) || !plane.sharesPlane(item.kind))
                return PlacementOffset.fail();
            var panel=(AirframeBlock)item.getBlock();
            var facing=state.getValue(AirframeBlock.FACING);
            // A fin spans its nose and vertical axes. Reject the thin left/right axis.
            var normal=plane==Kind.RUDDER?facing.getClockWise().getAxis():Direction.Axis.Y;
            for(Direction side:IPlacementHelper.orderedByDistanceExceptAxis(pos,hit.getLocation(),normal)){
                var target=pos.relative(side);
                if(level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)
                        || !level.getBlockState(target).canBeReplaced()
                        || panel.kind.stackable() && panel.overLimit(level,target))continue;
                return PlacementOffset.success(target,s->s.setValue(AirframeBlock.FACING,facing))
                        .withGhostState(panel.defaultBlockState().setValue(AirframeBlock.FACING,facing));
            }
            return PlacementOffset.fail();
        }
    }
}
