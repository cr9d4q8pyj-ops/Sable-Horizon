package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_plane")
@PrefixGameTestTemplate(false)
public final class PlaneFlightTests {
    @GameTest(template="empty",timeoutTicks=100)
    public static void smallPropeller(GameTestHelper h){shaft(h,"aeronautics:wooden_propeller",9640);}

    @GameTest(template="empty",timeoutTicks=100)
    public static void encasedFan(GameTestHelper h){shaft(h,"create:encased_fan",9672);}

    private static void shaft(GameTestHelper h,String name,int x){
        var level=h.getLevel();
        var p=new BlockPos(x,180,9416);
        level.setChunkForced(p.getX()>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        var engine=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(name));
        var facing=net.minecraft.world.level.block.DirectionalBlock.FACING;
        level.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(p.east(),engine.defaultBlockState().setValue(facing,Direction.SOUTH));
        level.setBlockAndUpdate(p.east().north(),com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(facing,Direction.SOUTH));
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,List.of(p,p.east(),p.east().north()),new BoundingBox3i(x,180,9415,x+2,181,9417));
        var local=sub.getPlot().getCenterBlock();
        var cab=(FlightCockpit)level.getBlockEntity(local);
        cab.stopCockpit();
        cab.tuning().mode(TransportMode.AIRPLANE);
        h.runAtTickTime(5,()->((com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)
                level.getBlockEntity(local.east().north())).generatedSpeed.setValue(128));
        h.runAtTickTime(20,()->{
            var be=level.getBlockEntity(local.east());
            var actor=(dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor)be;
            var fan=(ace.flight.api.IFCCThruster)be;
            h.assertTrue(local.equals(fan.getFCCLinkedComputerPos()),"missing adapter "+name);
            var id=UUID.randomUUID();
            var handle=RigidBodyHandle.of(sub);
            var axis=fan.getFCCNozzleDir().getOpposite();
            double capacity=fan.getFCCMaxThrust();
            var before=handle.getLinearVelocity(new Vector3d());
            var spin=handle.getAngularVelocity(new Vector3d());
            cab.pilot(id,1,axis);
            cab.sable$physicsTick(sub,handle,.01);
            actor.sable$physicsTick(sub,handle,.01);
            var force=sub.logicalPose().orientation().transformInverse(handle.getLinearVelocity(new Vector3d()).sub(before)).mul(sub.getMassTracker().getMass()/.01);
            var delta=handle.getAngularVelocity(new Vector3d()).sub(spin);
            SableHorizon.LOG.info("PLANE {} capacity={} force={} deltaOmega={}",name,capacity,force,delta);
            h.assertTrue(capacity>0 && Math.abs(cab.airplane().left()+cab.airplane().right()-capacity)<.01,"wrong capacity "+name);
            h.assertTrue(Math.abs(force.length()-capacity)<.01 && delta.length()<1e-6,"unmanaged force "+name);
            cab.stopPilot(id);
            cab.sable$physicsTick(sub,handle,.01);
            h.assertTrue(fan.isFCCLinked() && cab.airplane().left()+cab.airplane().right()==0,"idle "+name);
            cab.stopCockpit();
            h.assertTrue(!fan.isFCCLinked(),"release "+name);
            level.setChunkForced(p.getX()>>4,p.getZ()>>4,false);
            h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void smartOwnership(GameTestHelper h){
        var level=h.getLevel();
        var p=new BlockPos(9608,180,9416);
        level.setChunkForced(p.getX()>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        var engine=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        level.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(p.east(),engine.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,Direction.SOUTH));
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,List.of(p,p.east()),new BoundingBox3i(9608,180,9416,9610,181,9417));
        var local=sub.getPlot().getCenterBlock();
        h.runAtTickTime(8,()->{
            var cab=(FlightCockpit)level.getBlockEntity(local);
            var smart=(SmartVectorThrusterBlockEntity)level.getBlockEntity(local.east());
            var id=UUID.randomUUID();
            cab.stopCockpit();
            cab.tuning().mode(TransportMode.AIRPLANE);
            var handle=RigidBodyHandle.of(sub);
            smart.active=true;
            double capacity=smart.getEffectiveMaxThrustForComputer();
            var before=handle.getLinearVelocity(new Vector3d());
            var omega=handle.getAngularVelocity(new Vector3d());
            cab.pilot(id,1,Direction.NORTH);
            cab.sable$physicsTick(sub,handle,.01);
            smart.sable$physicsTick(sub,handle,.01);
            var force=handle.getLinearVelocity(new Vector3d()).sub(before).mul(sub.getMassTracker().getMass()/.01);
            var spin=handle.getAngularVelocity(new Vector3d()).sub(omega);
            SableHorizon.LOG.info("PLANE smart capacity={} force={} deltaOmega={} linked={}",capacity,force,spin,smart.isLinkedTo(local));
            h.assertTrue(smart.isLinkedTo(local)&&!cab.working && capacity>0,"invalid smart ownership");
            h.assertTrue(cab.airplane().right()==capacity && cab.airplane().left()==0,"smart split");
            h.assertTrue(force.distance(new Vector3d(0,0,-capacity))<.01 && spin.length()<1e-6,"duplicate smart force or torque");
            cab.stopPilot(id);
            cab.sable$physicsTick(sub,handle,.01);
            h.assertTrue(smart.isLinkedTo(local) && new Vector3d(smart.allocatedForce).length()==0,"idle smart engine not neutral");
            cab.stopCockpit();
            h.assertTrue(!smart.isLinkedTo(local),"did not release smart engine");
            level.setChunkForced(p.getX()>>4,p.getZ()>>4,false);
            h.succeed();
        });
    }
}
