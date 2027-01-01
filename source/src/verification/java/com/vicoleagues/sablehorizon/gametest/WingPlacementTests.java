package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.UUID;
import net.createmod.catnip.placement.PlacementHelpers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.vicoleagues.sablehorizon.aero.AirframeBlock.FACING;
import static com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind.*;
import static net.minecraft.world.InteractionHand.*;

@GameTestHolder("sablehorizon_placement")
@PrefixGameTestTemplate(false)
public final class WingPlacementTests {
    private static final class Builder extends FakePlayer {
        final BlockPos origin;
        Builder(GameTestHelper h){
            super(h.getLevel(),new GameProfile(UUID.randomUUID(),"WingFitter"));
            origin=h.absolutePos(new BlockPos(2,2,2));
            setGameMode(GameType.SURVIVAL);
            setPos(origin.getCenter().add(0,0,2));
            setYRot(0);
        }
        boolean click(InteractionHand hand,BlockHitResult hit){
            return gameMode.useItemOn(this,serverLevel(),getItemInHand(hand),hand,hit).consumesAction();
        }
    }
    private static BlockHitResult hit(BlockPos pos,Direction face){
        return new BlockHitResult(pos.getCenter().add(.45,face.getStepY()*.18,.13),face,pos,false);
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void previewMatchesPlacement(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        var source=CockpitContent.part(WING).defaultBlockState().setValue(FACING,Direction.WEST);
        var aileron=CockpitContent.copycat(AILERON);
        level.setBlockAndUpdate(pos,source);
        p.setItemInHand(MAIN_HAND,new ItemStack(aileron,4));
        var hit=hit(pos,Direction.UP);
        var helper=PlacementHelpers.getHelpersView().stream()
                .filter(it->it.matchesState(source) && it.matchesItem(p.getMainHandItem())).findFirst().orElseThrow();
        var preview=helper.getOffset(p,level,source,pos,hit,p.getMainHandItem());
        var expected=aileron.defaultBlockState().setValue(FACING,Direction.WEST);
        h.assertTrue(preview.isSuccessful() && preview.getBlockPos().equals(pos.east())
                && preview.getGhostState()==expected,"wrong edge, variant or preview orientation");
        h.assertTrue(p.click(MAIN_HAND,hit) && level.getBlockState(pos.east())==expected
                && level.isEmptyBlock(pos.above()) && p.getMainHandItem().getCount()==3,"preview and placement differ");
        p.setShiftKeyDown(true);
        h.assertTrue(!helper.getOffset(p,level,source,pos,hit,p.getMainHandItem()).isSuccessful(),"sneaking showed a ghost");
        h.succeed();
    }

    private static BlockHitResult finHit(BlockPos pos,Direction facing,Direction edge){
        var normal=facing.getClockWise();
        var aim=pos.getCenter().relative(normal,3/16d).relative(edge,.45);
        return new BlockHitResult(aim,normal,pos,false);
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void verticalRudderEdges(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        for(var facing:Direction.Plane.HORIZONTAL){
            var normal=facing.getClockWise();
            p.setPos(pos.relative(normal,2).getCenter());
            var source=CockpitContent.part(RUDDER).defaultBlockState().setValue(FACING,facing);
            var expected=CockpitContent.copycat(RUDDER).defaultBlockState().setValue(FACING,facing);
            level.setBlockAndUpdate(pos,source);
            p.setItemInHand(MAIN_HAND,new ItemStack(expected.getBlock(),5));
            var helper=PlacementHelpers.getHelpersView().stream()
                    .filter(it->it.matchesState(source) && it.matchesItem(p.getMainHandItem())).findFirst().orElseThrow();
            for(var edge:new Direction[]{Direction.UP,Direction.DOWN,facing,facing.getOpposite()}){
                var hit=finHit(pos,facing,edge);
                var target=pos.relative(edge);
                var preview=helper.getOffset(p,level,source,pos,hit,p.getMainHandItem());
                h.assertTrue(preview.isSuccessful() && preview.getGhostState()==expected
                        && target.equals(preview.getBlockPos()),"rudder preview mismatch "+facing+" "+edge);
                h.assertTrue(p.click(MAIN_HAND,hit) && level.getBlockState(target)==expected
                        && AirframeBlock.joins(source,expected),"rudder not coplanar "+facing+" "+edge);
            }
            h.assertTrue(!p.click(MAIN_HAND,finHit(pos,facing,Direction.UP)) && p.getMainHandItem().getCount()==1
                    && level.isEmptyBlock(pos.relative(normal)) && level.isEmptyBlock(pos.relative(normal.getOpposite())),
                    "closed rudder plane placed sideways or spent an item");
            for(var d:Direction.values())level.removeBlock(pos.relative(d),false);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void rudderColumnAndSneak(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        var facing=Direction.NORTH;
        p.setPos(pos.east(2).getCenter());
        var source=CockpitContent.copycat(RUDDER).defaultBlockState().setValue(FACING,facing);
        var fin=CockpitContent.part(RUDDER);
        var expected=fin.defaultBlockState().setValue(FACING,facing);
        level.setBlockAndUpdate(pos,source);
        p.setItemInHand(OFF_HAND,new ItemStack(fin,6));
        var hit=finHit(pos,facing,Direction.UP);
        h.assertTrue(!p.click(MAIN_HAND,hit) && p.click(OFF_HAND,hit)
                && level.getBlockState(pos.above())==expected,"offhand rudder failed");
        for(int n=1;n<3;n++){
            var cell=pos.above(n);
            h.assertTrue(p.click(OFF_HAND,finHit(cell,facing,Direction.UP))
                    && level.getBlockState(cell.above())==expected,"rudder height limited "+n);
        }
        // Clicking the blocked top with a slight bias towards the nose uses the free front edge.
        var biased=new BlockHitResult(hit.getLocation().relative(facing,.2),hit.getDirection(),pos,false);
        h.assertTrue(p.click(OFF_HAND,biased) && level.getBlockState(pos.north())==expected,"blocked edge did not fall back in plane");
        p.setShiftKeyDown(true);
        h.assertTrue(p.click(OFF_HAND,hit) && level.getBlockState(pos.east())==fin.defaultBlockState().setValue(FACING,p.getDirection())
                && p.getOffhandItem().getCount()==1,"sneak did not use clicked face and vanilla facing");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void elevatorAndCrossPlane(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        var facing=Direction.EAST;
        var elevator=CockpitContent.copycat(ELEVATOR);
        var fin=CockpitContent.part(RUDDER);
        var source=CockpitContent.part(WING).defaultBlockState().setValue(FACING,facing);
        level.setBlockAndUpdate(pos,source);
        p.setItemInHand(MAIN_HAND,new ItemStack(elevator,3));
        h.assertTrue(p.click(MAIN_HAND,hit(pos,Direction.UP))
                && level.getBlockState(pos.east())==elevator.defaultBlockState().setValue(FACING,facing)
                && p.getMainHandItem().getCount()==2,"elevator failed to extend horizontally");
        p.setItemInHand(MAIN_HAND,new ItemStack(fin,3));
        h.assertTrue(PlacementHelpers.getHelpersView().stream().noneMatch(it->it.matchesState(source)
                && it.matchesItem(p.getMainHandItem())),"fin offered a horizontal ghost");
        h.assertTrue(p.click(MAIN_HAND,hit(pos,Direction.UP))
                && level.getBlockState(pos.above())==fin.defaultBlockState().setValue(FACING,p.getDirection()),
                "first upright fin should place normally atop a wing");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void stackBothWays(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        p.setShiftKeyDown(true);
        for(Direction side:new Direction[]{Direction.UP,Direction.DOWN}){
            var kind=side==Direction.UP?WING:AILERON;
            var pos=side==Direction.UP?p.origin.west():p.origin.east();
            var target=pos.relative(side);
            var source=CockpitContent.copycat(kind).defaultBlockState().setValue(FACING,Direction.NORTH);
            level.setBlockAndUpdate(pos,source);
            p.setItemInHand(MAIN_HAND,new ItemStack(CockpitContent.part(kind),4));
            h.assertTrue(p.click(MAIN_HAND,hit(pos,side)) && AirframeBlock.layer(level,pos,source)==side.getStepY()
                    && AirframeBlock.layer(level,target,level.getBlockState(target))==-side.getStepY(),"unpaired "+side);
            h.assertTrue(!p.click(MAIN_HAND,hit(target,side)) && level.isEmptyBlock(target.relative(side))
                    && !p.click(MAIN_HAND,hit(pos,side.getOpposite())) && level.isEmptyBlock(pos.relative(side.getOpposite()))
                    && p.getMainHandItem().getCount()==3,"third layer or extra consumption "+side);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void skipInvalidEdges(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        var wing=CockpitContent.part(WING);
        var state=wing.defaultBlockState();
        level.setBlockAndUpdate(pos,state);
        level.setBlockAndUpdate(pos.east().above(),state);
        level.setBlockAndUpdate(pos.east().above(2),state);
        p.setItemInHand(MAIN_HAND,new ItemStack(wing,4));
        p.setGameMode(GameType.CREATIVE);
        h.assertTrue(p.click(MAIN_HAND,hit(pos,Direction.DOWN)) && level.getBlockState(pos.south())==state
                && p.getMainHandItem().getCount()==4 && level.isEmptyBlock(pos.east()),"illegal third layer or wrong fallback");
        level.setBlockAndUpdate(pos.north(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.west(),Blocks.STONE.defaultBlockState());
        p.setGameMode(GameType.SURVIVAL);
        h.assertTrue(!p.click(MAIN_HAND,hit(pos,Direction.UP)) && level.isEmptyBlock(pos.above())
                && p.getMainHandItem().getCount()==4,"closed row stacked or consumed");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void preservePaintAndOffhand(GameTestHelper h){
        var level=h.getLevel();
        var p=new Builder(h);
        var pos=p.origin;
        level.setBlockAndUpdate(pos,CockpitContent.copycat(AILERON).defaultBlockState());
        var hit=hit(pos,Direction.UP);
        p.setItemInHand(MAIN_HAND,new ItemStack(Blocks.STONE));
        h.assertTrue(p.click(MAIN_HAND,hit) && p.getMainHandItem().getCount()==1,"paint consumed swatch");
        p.setItemInHand(MAIN_HAND,ItemStack.EMPTY);
        p.setItemInHand(OFF_HAND,new ItemStack(CockpitContent.part(WING),3));
        h.assertTrue(!p.click(MAIN_HAND,hit) && p.click(OFF_HAND,hit) && p.getOffhandItem().getCount()==2
                && level.getBlockState(pos.east()).is(CockpitContent.part(WING))
                && ((AirframeBlock.Marker)level.getBlockEntity(pos)).skin().is(Blocks.STONE),"offhand or skin changed");
        p.setPos(pos.getCenter().add(12,0,0));
        h.assertTrue(!p.click(OFF_HAND,hit) && p.getOffhandItem().getCount()==2,"out-of-reach placement");
        h.succeed();
    }
}
