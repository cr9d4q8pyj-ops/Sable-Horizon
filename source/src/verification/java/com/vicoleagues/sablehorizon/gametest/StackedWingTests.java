package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Section;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon_training")
@PrefixGameTestTemplate(false)
public final class StackedWingTests {
    private static final Kind[] STACKABLE={Kind.WING,Kind.AILERON};
    private static Kind other(Kind kind){return kind==Kind.WING?Kind.AILERON:Kind.WING;}
    private static void place(GameTestHelper h,FakePlayer p,Kind kind,BlockPos support,Direction side,boolean clad,boolean expected){
        var stack=new ItemStack(clad?CockpitContent.copycat(kind):CockpitContent.part(kind),2);
        p.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var hit=new BlockHitResult(Vec3.atCenterOf(support),side,support,false);
        var ctx=new BlockPlaceContext(p,InteractionHand.MAIN_HAND,stack,hit);
        var result=((BlockItem)stack.getItem()).place(ctx);
        h.assertTrue(result.consumesAction()==expected && stack.getCount()==(expected?1:2),"Unexpected placement or item cost at "+support);
        h.assertTrue(h.getLevel().getBlockState(support.relative(side)).isAir()!=expected,"Invalid cell after placement");
    }
    private static int layer(ServerLevel level,BlockPos p){
        return AirframeBlock.layer(level,p,level.getBlockState(p));
    }
    @GameTest(template="empty")
    public static void stackPlacement(GameTestHelper h){
        for(Kind kind:STACKABLE)placement(h,kind);
        SableHorizon.LOG.info("STACKTEST placement=survival top=blocked bottom=blocked gap=blocked rotation=ok removal=ok section=ok kinds=2 thickness=12/16");
        h.succeed();
    }
    private static void placement(GameTestHelper h,Kind kind){
        var l=h.getLevel();
        // The pair straddles a vertical section boundary in a corner of a chunk.
        var base=new BlockPos(16415,175,14815);
        l.setChunkForced(base.getX()>>4,base.getZ()>>4,true);
        l.getChunkAt(base);
        try{
            var player=new FakePlayer(l,new GameProfile(UUID.randomUUID(),"StackTester"));
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(Vec3.atCenterOf(base.west(2)));
            l.setBlockAndUpdate(base.below(),Blocks.STONE.defaultBlockState());
            place(h,player,kind,base.below(),Direction.UP,false,true);
            place(h,player,kind,base,Direction.UP,true,true);
            h.assertTrue(layer(l,base)==1 && layer(l,base.above())==-1,"Ordinary/copycat pair did not form");
            var low=l.getBlockState(base).getShape(l,base);
            var high=l.getBlockState(base.above()).getShape(l,base.above());
            h.assertTrue(low.max(Direction.Axis.Y)==1 && high.min(Direction.Axis.Y)==0
                    && low.min(Direction.Axis.Y)==10/16d && high.max(Direction.Axis.Y)==6/16d,
                    "Joined profile must be continuous and 12/16 thick");
            l.removeBlock(base.below(),false);
            place(h,player,kind,base.above(),Direction.UP,false,false);
            place(h,player,kind,base,Direction.DOWN,true,false);
            place(h,player,other(kind),base,Direction.DOWN,false,true);
            h.assertTrue(layer(l,base.below())==0 && layer(l,base)==1 && layer(l,base.above())==-1,
                    "A different component must not extend or break this pair");
            l.removeBlock(base.below(),false);
            var top=l.getBlockState(base.above());
            l.setBlockAndUpdate(base.above(),top.rotate(Rotation.CLOCKWISE_90));
            h.assertTrue(layer(l,base)==0 && layer(l,base.above())==0,"A perpendicular cell still formed a stack");
            l.setBlockAndUpdate(base.above(),top);
            h.assertTrue(layer(l,base)==1 && layer(l,base.above())==-1,"Realignment did not restore pair");
            l.removeBlock(base.above(),false);
            h.assertTrue(layer(l,base)==0 && l.getBlockState(base).getShape(l,base).max(Direction.Axis.Y)<1,"Removal left stale lower shape");
            l.setBlockAndUpdate(base.above(2),top);
            place(h,player,kind,base,Direction.UP,false,false);
            // Raw state writes can occur when loading older schematics. Fail open
            // as three separate panels, without erasing or converting any block.
            l.setBlockAndUpdate(base.above(),top);
            for(int y=0;y<3;y++)h.assertTrue(layer(l,base.above(y))==0,"Triple column unexpectedly joined");
            l.removeBlock(base,false);
            h.assertTrue(layer(l,base.above())==1 && layer(l,base.above(2))==-1,"Two surviving cells failed to reconnect");
        }finally{
            for(int y=-1;y<=2;y++)l.removeBlock(base.above(y),false);
            l.setChunkForced(base.getX()>>4,base.getZ()>>4,false);
        }
    }
    @GameTest(template="empty")
    public static void stackLayout(GameTestHelper h){
        int cases=0;
        for(Kind kind:STACKABLE)for(Direction facing:Direction.Plane.HORIZONTAL)for(int count=1;count<=4;count++)for(int mask=0;mask<(1<<count);mask++){
            var start=new BlockPos(20481039,127,-20481041);
            var parts=new ArrayList<Section>();
            for(int y=0;y<count;y++){
                var face=(mask&(1<<y))==0?facing:facing.getClockWise();
                parts.add(0,new Section(start.above(y),kind,face));
            }
            parts.add(new Section(start.below(),other(kind),facing));
            parts.add(new Section(start.east(),kind,facing));
            parts.add(new Section(start.east().above(),kind,facing));
            AirframeBlock.pairPanels(parts);
            boolean pair=count==2 && (mask==0||mask==3);
            for(int i=0;i<count;i++)h.assertTrue(parts.get(i).paired()==pair,"Invalid stacked layout at "+i);
            h.assertTrue(!parts.get(count).paired() && parts.get(count+1).paired() && parts.get(count+2).paired(),"Adjacent chunk pair lost");
            parts.removeLast();
            AirframeBlock.pairPanels(parts);
            h.assertTrue(!parts.getLast().paired(),"Damage left paired state set");
            cases++;
        }
        SableHorizon.LOG.info("STACKTEST pairs={} directions=4 legacy=isolated adjacent=ok damage=ok kinds=2",cases);
        h.succeed();
    }
}
