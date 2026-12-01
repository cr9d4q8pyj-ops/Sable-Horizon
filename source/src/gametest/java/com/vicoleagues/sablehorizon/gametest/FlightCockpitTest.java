package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3d;

final class FlightCockpitTest {
    static void aeronautics(GameTestHelper helper) {
        var level=helper.getLevel();var container=SubLevelContainer.getContainer(level);
        BlockPos pos=helper.absolutePos(new BlockPos(1,3,1));
        var vent=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("aeronautics:steam_vent"));
        level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(),vent.defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,pos,List.of(pos,pos.east()),
                new BoundingBox3i(pos.getX(),pos.getY(),pos.getZ(),pos.getX()+2,pos.getY()+1,pos.getZ()+1));
        BlockPos local=sub.getPlot().getCenterBlock();var cab=(FlightCockpit)level.getBlockEntity(local);
        helper.runAtTickTime(5,()->{
            RigidBodyHandle.of(sub).teleport(new Vector3d(20480,180,32768),sub.logicalPose().orientation());
            container.physicsSystem().updatePose(sub);sub.updateLastPose();NavigationFixtures.bind(helper,sub);
        });
        helper.runAtTickTime(30,()->{
            helper.assertTrue(cab.detectedCount()==1,"Aeronautics steam vent was not discovered: "+cab.cockpitStatus());
            var engine=(ace.flight.api.IFCCThruster)level.getBlockEntity(local.east());
            helper.assertTrue(!engine.isFCCLinked(),"idle scan linked the Aeronautics engine");
            cab.requestWrench(new double[3],new double[3]);
            helper.assertTrue(cab.claimedCount()==1&&engine.isFCCLinked(),"Aeronautics adapter did not accept control");
            cab.stopCockpit();helper.assertTrue(!engine.isFCCLinked(),"Aeronautics adapter did not release control");
            SableHorizon.LOG.info("COCKPIT_TEST Aeronautics steam vent discovery and ownership round-trip passed");
            RetentionManager.unanchor(level,sub.getUniqueId());helper.succeed();
        });
    }
    static void run(GameTestHelper helper) {
        var level=helper.getLevel();var container=SubLevelContainer.getContainer(level);
        BlockPos center=helper.absolutePos(new BlockPos(2,3,2));
        var engineBlock=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        level.setBlockAndUpdate(center,CockpitContent.CAB.get().defaultBlockState());
        var engineState=engineBlock.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,Direction.DOWN);
        level.setBlockAndUpdate(center.east(),engineState);level.setBlockAndUpdate(center.west(),engineState);
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,List.of(center,center.east(),center.west()),
                new BoundingBox3i(center.getX()-1,center.getY(),center.getZ(),center.getX()+2,center.getY()+1,center.getZ()+1));
        BlockPos local=sub.getPlot().getCenterBlock();
        var cab=(FlightCockpit)level.getBlockEntity(local);
        var left=(SmartVectorThrusterBlockEntity)level.getBlockEntity(local.west());
        var right=(SmartVectorThrusterBlockEntity)level.getBlockEntity(local.east());
        helper.runAtTickTime(5,()->{
            RigidBodyHandle.of(sub).teleport(new Vector3d(16384,180,32768),sub.logicalPose().orientation());
            container.physicsSystem().updatePose(sub);sub.updateLastPose();NavigationFixtures.bind(helper,sub);
        });
        helper.runAtTickTime(30,()->{
            helper.assertTrue(cab.detectedCount()==2,"did not discover both real engines: "+cab.cockpitStatus());
            helper.assertTrue(cab.claimedCount()==0&&!cab.working,"idle cockpit claimed engines");
            helper.assertTrue(left.getLinkedComputerPos()==null&&right.getLinkedComputerPos()==null,"detection changed native engine ownership");
            // Reserve one engine for a different native controller.
            right.setLinkedComputer(right.getBlockPos(),local.above(10));
            cab.requestWrench(new double[]{0,20000,0},new double[3]);
            helper.assertTrue(cab.claimedCount()==1,"cockpit stole occupied engine");
        });
        helper.runAtTickTime(40,()->{
            var result=cab.getLastResult();
            helper.assertTrue(result!=null,"upstream allocator was not invoked: "+cab.cockpitStatus());
            helper.assertTrue(result.actualForceMag()>1,"real engines received no allocated force: "+result);
            helper.assertTrue(left.isLinkedTo(local),"free engine was not linked to cockpit");
            helper.assertTrue(right.isLinkedTo(local.above(10)),"foreign controller link was overwritten");
            helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(),"cockpit created native loading tickets");
            cab.stopCockpit();
            helper.assertTrue(left.getLinkedComputerPos()==null,"stop retained engine ownership");
            helper.assertTrue(right.isLinkedTo(local.above(10)),"stop released foreign engine");
            right.clearLinkedComputer();
            cab.requestWrench(new double[]{0,20000,0},new double[3]);
            helper.assertTrue(cab.claimedCount()==2,"released second engine was not available for control");
        });
        helper.runAtTickTime(60,()->{
            var result=cab.getLastResult();
            helper.assertTrue(result!=null&&result.actualForceMag()>1,"two-engine allocation failed");
            SableHorizon.LOG.info("COCKPIT_TEST detected={} claimed={} actualForce={} position={}",cab.detectedCount(),cab.claimedCount(),result.actualForceMag(),sub.logicalPose().position());
            var tag=cab.saveWithFullMetadata(level.registryAccess());
            var restored=(FlightCockpit)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(local,cab.getBlockState(),tag,level.registryAccess());
            helper.assertTrue(restored!=null&&!restored.working&&restored.claimedCount()==0,"saved cockpit restored a live instruction");
            var preview=new FlightCockpit(local,cab.getBlockState());
            preview.readClient(cab.writeClient(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
            var display=preview.telemetry();
            helper.assertTrue(display.detected()==2&&display.controlled()==2&&display.state().equals("CONTROLLED"),"goggles packet lost server telemetry");
        });
        helper.runAtTickTime(160,()->{
            helper.assertTrue(!cab.working&&cab.claimedCount()==0,"expired instruction remained active");
            helper.assertTrue(left.getLinkedComputerPos()==null&&right.getLinkedComputerPos()==null,"expiration retained links");
            var pose=sub.logicalPose().position();
            helper.assertTrue(level.getChunkSource().getChunkNow((int)Math.floor(pose.x/16),(int)Math.floor(pose.z/16))==null,"flight control loaded surrounding world");
            cab.requestWrench(new double[]{0,20000,0},new double[3]);
            helper.assertTrue(cab.claimedCount()==2,"could not accept a fresh instruction after expiration");
            BlockInteractionTests.dismantle(helper,local);
            helper.assertTrue(left.getLinkedComputerPos()==null&&right.getLinkedComputerPos()==null,"destroyed cockpit retained engine ownership");
            SableHorizon.LOG.info("COCKPIT_TEST expiration, serialized-idle restore and block destruction passed");
            RetentionManager.unanchor(level,sub.getUniqueId());helper.succeed();
        });
    }
}
