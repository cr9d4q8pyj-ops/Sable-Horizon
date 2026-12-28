package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.navigation.HoverGuidance;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.Direction;
import com.vicoleagues.sablehorizon.navigation.DescentWarning;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;

import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.NativeCockpit;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.UUID;
import java.util.ArrayList;

@GameTestHolder("sablehorizon_native")
@PrefixGameTestTemplate(false)
public final class PropellerTests {
    @GameTest(template="empty",timeoutTicks=260,batch="andesite")
    public static void andesite(GameTestHelper h){mixed(h,"andesite",320);}
    @GameTest(template="empty",timeoutTicks=260,batch="wooden")
    public static void wood(GameTestHelper h){mixed(h,"wooden",322);}
    private static void mixed(GameTestHelper h,String name,int chunk){
        var level=h.getLevel();
        level.setChunkForced(chunk,256,true);
        var a=new BlockPos(chunk*16+8,160,4104);
        var prop=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("aeronautics:"+name+"_propeller"));
        level.setBlockAndUpdate(a,CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(a.east(),CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.DOWN));
        level.setBlockAndUpdate(a.west(),prop.defaultBlockState().setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        for(var side:List.of(a.east(),a.west()))level.setBlockAndUpdate(side.above(),
                com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,a.east(),a.west(),a.east().above(),a.west().above()),
                new BoundingBox3i(a.getX()-1,160,4104,a.getX()+2,162,4105));
        var cab=(NativeCockpit)NavigationService.cockpit(sub);
        var local=cab.getBlockPos();
        var engine=(NativeEngine)level.getBlockEntity(local.west());
        var handle=RigidBodyHandle.of(sub);
        var left=(CreativeMotorBlockEntity)level.getBlockEntity(local.west().above());
        var right=(CreativeMotorBlockEntity)level.getBlockEntity(local.east().above());
        double[] target=new double[1];
        h.onEachTick(()->{
            int t=(int)h.getTick()-5;
            if(t<0)return;
            if(t==0){left.generatedSpeed.setValue(256);right.generatedSpeed.setValue(256);}
            if(t==40){
                handle.teleport(new Vector3d(a.getX(),180,4104),new Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
                SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);sub.updateLastPose();
                var pos=NavigationService.cockpitPosition(sub,cab);
                target[0]=pos.y;cab.holdPosition(pos,new Quaterniond());
            }
            var jet=engine.nozzle(sub);
            var y=NavigationService.cockpitPosition(sub,cab).y;
            if(t%20==0)SableHorizon.LOG.info("AERO {} t={} cap={} axis={} y={} state={}",name,t,jet.capacity(),jet.axis(),y,cab.telemetry());
            if(t==180){
                h.assertTrue(jet.capacity()>0 && jet.axis().y()>0 && cab.telemetry().controlled()==2 && Math.abs(y-target[0])<.5,"mixed hover");
                cab.stopCockpit();
            }
            if(t==200){
                h.assertTrue(handle.getLinearVelocity(new Vector3d()).y<-8,"duplicate output");
                level.setChunkForced(chunk,256,false);h.succeed();
            }
        });
    }

    @GameTest(template="empty",timeoutTicks=90,batch="unmanaged")
    public static void unownedPropellerKeepsNativePhysics(GameTestHelper h){
        var level=h.getLevel();
        level.setChunkForced(324,256,true);
        var a=new BlockPos(5192,160,4104);
        var prop=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("aeronautics:wooden_propeller"));
        level.setBlockAndUpdate(a,prop.defaultBlockState().setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        level.setBlockAndUpdate(a.above(),com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,a.above()),
                new BoundingBox3i(5192,160,4104,5193,162,4105));
        var local=sub.getPlot().getCenterBlock();
        var motor=(CreativeMotorBlockEntity)level.getBlockEntity(local.above());
        var handle=RigidBodyHandle.of(sub);
        h.runAtTickTime(5,()->motor.generatedSpeed.setValue(128));
        h.runAtTickTime(25,()->{
            handle.teleport(new Vector3d(5192,180,4104),new Quaterniond());
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);sub.updateLastPose();
        });
        h.runAtTickTime(35,()->{
            double y=sub.logicalPose().position().y();
            SableHorizon.LOG.info("UNMANAGED_AERO y={}",y);
            h.assertTrue(!NativeEngine.managed(sub)&&y>181,"unowned propeller lost native lift");
            level.setChunkForced(324,256,false);
            h.succeed();
        });
    }
}
