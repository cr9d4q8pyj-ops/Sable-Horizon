package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon")
@PrefixGameTestTemplate(false)
public final class NavigationGameTests {
    @GameTest(template="empty",timeoutTicks=40,batch="navigation")
    public static void stationArrivalIsAShortPulse(GameTestHelper helper) {
        var level=helper.getLevel();var pos=helper.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,com.vicoleagues.sablehorizon.cockpit.CockpitContent.STATION.get().defaultBlockState());
        var info=(com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity)level.getBlockEntity(pos);
        var station=info.station();
        info.vehicleArrived(java.util.UUID.randomUUID());
        helper.assertTrue(!level.getBlockState(pos).getValue(com.vicoleagues.sablehorizon.cockpit.VehicleStationBlock.POWERED),"wrong station identity triggered a pulse");
        info.vehicleArrived(station.id());
        helper.assertTrue(info.flagRaised(),"arrival did not raise flag");
        helper.assertTrue(level.getBlockState(pos).getSignal(level,pos,net.minecraft.core.Direction.NORTH)==15,"arrival did not emit signal 15");
        helper.runAtTickTime(6,()->helper.assertTrue(level.getBlockState(pos).getSignal(level,pos,net.minecraft.core.Direction.NORTH)==0,"arrival pulse remained high"));
        helper.runAtTickTime(25,()->{
            helper.assertTrue(!info.flagRaised(),"short visit did not lower flag after its visible animation");
            helper.assertTrue(level.getBlockState(pos).getSignal(level,pos,net.minecraft.core.Direction.NORTH)==0,"station repeated its pulse without another arrival");
            helper.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=6600,batch="navigation_flight")
    public static void fliesBetweenTwoUnloadedStations(GameTestHelper helper) {
        if(!CompatibilityGate.available||!com.vicoleagues.sablehorizon.cockpit.CockpitContent.flightAvailable()){helper.succeed();return;}
        NavigationFlightTest.run(helper);
    }
    @GameTest(template="empty",timeoutTicks=200,batch="navigation")
    public static void scheduleIsRequiredAndInvalidationRevokesRetention(GameTestHelper helper) {
        if(!CompatibilityGate.available){helper.succeed();return;}
        var level=helper.getLevel();var p=helper.absolutePos(new BlockPos(1,3,2));level.setBlockAndUpdate(p,Blocks.STONE.defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,List.of(p),new BoundingBox3i(p.getX(),p.getY(),p.getZ(),p.getX()+1,p.getY()+1,p.getZ()+1));
        boolean rejected=false;try{RetentionManager.anchor(sub);}catch(IllegalStateException expected){rejected=true;}
        helper.assertTrue(rejected&&!RetentionManager.shouldRetain(sub),"anchor bypassed the schedule requirement");
        NavigationFixtures.bind(helper,sub);helper.assertTrue(RetentionManager.shouldRetain(sub),"valid bound route did not authorize retention");
        var binding=NavigationData.get(level).bindings.get(sub.getUniqueId());
        var station=NavigationData.get(level).stations.get(binding.route.stops().getFirst().station());
        NavigationData.get(level).station(new NavigationData.Station(station.id(),station.dimension(),station.pos(),"Renamed station"));
        helper.assertTrue(RetentionManager.shouldRetain(sub),"renaming a station invalidated its UUID route");
        helper.runAtTickTime(5,()->{
            RigidBodyHandle.of(sub).teleport(new Vector3d(24576,180,32768),sub.logicalPose().orientation());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);sub.updateLastPose();
            NavigationData.get(level).removeStation(station.id());
            helper.assertTrue(!RetentionManager.shouldRetain(sub),"deleted station retained eligibility");
        });
        helper.runAtTickTime(40,()->{
            helper.assertTrue(SubLevelContainer.getContainer(level).getSubLevel(sub.getUniqueId())==null,"invalid route kept structure loaded");
            helper.assertTrue(!NavigationData.get(level).bindings.get(sub.getUniqueId()).fault.isEmpty(),"invalid route lost its diagnostic reason");
            RetentionManager.unanchor(level,sub.getUniqueId());helper.succeed();
        });
    }
}
