package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_training")
@PrefixGameTestTemplate(false)
public final class WingTests {
    private static ItemInteractionResult paint(FakePlayer player,BlockHitResult hit,ItemStack stack){
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var level=player.serverLevel();
        return level.getBlockState(hit.getBlockPos()).useItemOn(stack,level,player,InteractionHand.MAIN_HAND,hit);
    }
    @GameTest(template="empty")
    public static void swatches(GameTestHelper h){
        var level=h.getLevel();
        var reg=level.registryAccess();
        var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"PaintTester"));
        player.setGameMode(GameType.SURVIVAL);
        var at=h.absolutePos(new BlockPos(1,1,1));
        var hit=new BlockHitResult(Vec3.atCenterOf(at),Direction.NORTH,at,false);
        player.setPos(Vec3.atCenterOf(at.above()));
        for(var kind:Kind.values()){
            if(kind==Kind.GEAR)continue;
            var start=CockpitContent.part(kind).defaultBlockState().setValue(AirframeBlock.FACING,Direction.WEST);
            level.setBlockAndUpdate(at,start);
            var panel=new ItemStack(AllBlocks.COPYCAT_PANEL.get(),2);
            h.assertTrue(paint(player,hit,panel).consumesAction() && panel.getCount()==1,"Survival upgrade cost");
            var state=level.getBlockState(at);
            h.assertTrue(state.is(CockpitContent.copycat(kind)) && state.getValue(AirframeBlock.FACING)==Direction.WEST,"Upgrade changed part or heading");
            var marker=(Marker)level.getBlockEntity(at);
            var stack=new ItemStack(Blocks.SPRUCE_LOG,3);
            h.assertTrue(paint(player,hit,stack).consumesAction() && stack.getCount()==3,"Swatch consumed");
            var initial=marker.skin();
            h.assertTrue(initial.is(Blocks.SPRUCE_LOG) && initial.getValue(BlockStateProperties.AXIS)==Direction.Axis.Z,"Log orientation");
            paint(player,hit,stack);
            h.assertTrue(marker.skin()!=initial && stack.getCount()==3,"Log did not rotate");
            for(var invalid:new Block[]{Blocks.CHEST,Blocks.OAK_STAIRS,Blocks.LADDER}){
                h.assertTrue(paint(player,hit,new ItemStack(invalid))==ItemInteractionResult.FAIL,"Accepted unsupported block");
            }
            h.assertTrue(paint(player,hit,new ItemStack(AllBlocks.BRASS_CASING.get())).consumesAction(),"Create CT material rejected");
            var snapshot=marker.saveWithFullMetadata(reg);
            var restored=(Marker)BlockEntity.loadStatic(at,state,snapshot,reg);
            h.assertTrue(restored!=null && restored.skin()==marker.skin() && restored.skin().is(AllBlocks.BRASS_CASING.get()),"Lost skin on reload");
            var safe=new CompoundTag();
            marker.writeSafe(safe,reg);
            h.assertTrue(safe.size()==1 && safe.equals(marker.getUpdateTag(reg)),"Non-material data in schematic");
            safe.put("HorizonSkin",NbtUtils.writeBlockState(Blocks.CHEST.defaultBlockState()));
            restored.loadCustomOnly(safe,reg);
            h.assertTrue(restored.skin()==null,"Unsupported saved material");
            player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            state.useWithoutItem(level,player,hit);
            player.setShiftKeyDown(false);
            h.assertTrue(marker.skin()==null && marker.getUpdateTag(reg).getBoolean("Bare"),"Skin not cleared");
            player.setPos(Vec3.atCenterOf(at.above(10)));
            h.assertTrue(paint(player,hit,stack)==ItemInteractionResult.FAIL && marker.skin()==null,"Remote skin change");
            player.setPos(Vec3.atCenterOf(at.above()));
            level.removeBlock(at,false);
        }
        SableHorizon.LOG.info("WINGTEST swatches=4 cost=1 sample=retained reload=ok clear=ok remote=blocked");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void motion(GameTestHelper h){
        var cab=new BlockPos(20978011,101,-20217111);
        var com=new Vector3d(cab.getX()+.5,cab.getY()+.5,cab.getZ()+.5);
        for(Direction d:Direction.Plane.HORIZONTAL){
            var server=new SurfaceMotion();
            var client=new SurfaceMotion();
            var port=cab.relative(d.getCounterClockWise(),4);
            var starboard=cab.relative(d.getClockWise(),4);
            server.command(1,d,com,cab);
            h.assertTrue(!server.changed(),"Throttle generated a wing packet");
            server.command(8|32|128,d,com,cab);
            h.assertTrue(server.changed() && !server.changed(),"Duplicate surface signal");
            var tag=new CompoundTag();
            server.write(tag);
            client.read(tag,5);
            float a=client.degrees(Kind.AILERON,d,starboard,cab,5.5);
            h.assertTrue(a>0 && a<10,"No smooth start");
            client.read(tag,6);
            h.assertTrue(client.degrees(Kind.AILERON,d,port,cab,25)==-10 && client.degrees(Kind.AILERON,d,starboard,cab,25)==10,
                    "Ailerons must oppose each other");
            h.assertTrue(client.degrees(Kind.RUDDER,d,cab,cab,25)==12 && client.degrees(Kind.ELEVATOR,d,cab,cab,25)==9,"Yaw or pitch reversed");
            h.assertTrue(client.degrees(Kind.RUDDER,d.getOpposite(),cab,cab,25)==0 && client.degrees(Kind.WING,d,port,cab,25)==0,
                    "Fixed or reversed panel moved");
            server.command(4|16|64,d,com,cab);
            tag=new CompoundTag();server.write(tag);client.read(tag,26);
            h.assertTrue(client.degrees(Kind.AILERON,d,port,cab,45)==10 && client.degrees(Kind.RUDDER,d,cab,cab,45)==-12
                    && client.degrees(Kind.ELEVATOR,d,cab,cab,45)==-9,"Opposite controls");
            server.neutral();tag=new CompoundTag();server.write(tag);
            client.read(tag,46);
            float b=client.degrees(Kind.RUDDER,d,cab,cab,47);
            h.assertTrue(tag.isEmpty() && b<0 && b>-12 && client.degrees(Kind.RUDDER,d,cab,cab,66)==0,"Stale or abrupt return");
        }
        SableHorizon.LOG.info("WINGTEST motion=4 roll=10 pitch=9 yaw=12 fractional=ok idle=ok");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void joints(GameTestHelper h){
        int cases=0;
        for(var a:Kind.values())for(var b:Kind.values())for(Direction d:Direction.Plane.HORIZONTAL){
            var base=CockpitContent.part(a).defaultBlockState().setValue(AirframeBlock.FACING,d);
            var other=(b==Kind.GEAR?CockpitContent.part(b):CockpitContent.copycat(b)).defaultBlockState().setValue(AirframeBlock.FACING,d);
            boolean compatible=a!=Kind.GEAR && b!=Kind.GEAR && (a==Kind.RUDDER)==(b==Kind.RUDDER);
            h.assertTrue(AirframeBlock.joins(base,other)==compatible && AirframeBlock.joins(other,base)==compatible,"Asymmetric join");
            h.assertTrue(!AirframeBlock.joins(base,other.setValue(AirframeBlock.FACING,d.getClockWise())),"Sideways join");
            cases++;
        }
        SableHorizon.LOG.info("WINGTEST joints={} incompatible=isolated",cases);
        h.succeed();
    }
}
