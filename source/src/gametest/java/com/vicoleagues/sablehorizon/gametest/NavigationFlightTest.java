package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;

/** Prepared real-world acceptance: six native thrusters, two unloaded station areas, A-B-A. */
final class NavigationFlightTest {
    static void run(GameTestHelper helper) {
        run(helper,false);
    }
    static void run(GameTestHelper helper,boolean marker) {
        var level=helper.getLevel();var container=SubLevelContainer.getContainer(level);
        var stations=new ArrayList<NavigationData.Station>();
        int cz=(marker?35000:34000)>>4;
        for(int x=1436;x<=1439;x++)for(int z=cz-1;z<=cz+1;z++)level.getChunk(x,z);
        for(int i=0;i<2;i++) {
            BlockPos pos=new BlockPos(23000+i*12,120,marker?35000:34000);
            level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
            var info=(MachineInfoBlockEntity)level.getBlockEntity(pos);info.rename("Navigation test "+i);stations.add(info.station());
        }
        BlockPos center=helper.absolutePos(new BlockPos(2,4,2));
        var blocks=new ArrayList<BlockPos>();blocks.add(center);level.setBlockAndUpdate(center,CockpitContent.CAB.get().defaultBlockState());
        var thruster=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        for(Direction direction:Direction.values()) {
            BlockPos pos=center.relative(direction);blocks.add(pos);
            level.setBlockAndUpdate(pos,thruster.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,direction));
        }
        if(marker){var p=center.above(2);blocks.add(p);level.setBlockAndUpdate(p,CockpitContent.LOOK_HERE.get().defaultBlockState().setValue(com.vicoleagues.sablehorizon.cockpit.LookHereBlock.FACING,Direction.NORTH));}
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(center.getX()-1,center.getY()-1,center.getZ()-1,center.getX()+2,center.getY()+(marker?3:2),center.getZ()+2));
        var cab=NavigationService.cockpit(sub);
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(stations.get(0).id(),40),new NavigationRoute.Stop(stations.get(1).id(),40)),146);
        helper.runAtTickTime(5,()->{
            try {
            var offset=NavigationService.cockpitPosition(sub,cab).sub(sub.logicalPose().position());
            // Start level and at rest, independent of collisions in the random assembly enclosure.
            sub.logicalPose().orientation().transformInverse(offset);
            var handle=RigidBodyHandle.of(sub);
            handle.teleport(stations.getFirst().target().sub(offset),new org.joml.Quaterniond());
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new org.joml.Vector3d()).negate(),
                    handle.getAngularVelocity(new org.joml.Vector3d()).negate());
            container.physicsSystem().updatePose(sub);sub.updateLastPose();
            helper.assertTrue(NavigationService.cockpitPosition(sub,cab).distance(stations.getFirst().target())<0.001,"cockpit coordinate transform disagrees with setup pose");
            NavigationService.bind(level,sub,new UUID(0,0),UUID.randomUUID(),route);
            }catch(RuntimeException e){SableHorizon.LOG.error("navigation setup",e);throw e;}
        });
        var visits=new ArrayList<UUID>();
        var cruiseChecked=new boolean[2];
        helper.onEachTick(()->{
            try {
            if(helper.getTick()<20)return;
            var binding=NavigationData.get(level).bindings.get(sub.getUniqueId());
            helper.assertTrue(binding!=null&&binding.fault.isEmpty(),"navigation fault: "+(binding==null?"binding missing":binding.fault));
            var point=NavigationService.cockpitPosition(sub,cab);
            if(helper.getTick()%600==0)SableHorizon.LOG.info("NAVIGATION_TEST tick={} phase={} state={} next={} point={} error={} cockpit={}",
                    helper.getTick(),binding.flight.phase(),binding.status,binding.next,point,binding.error,
                    ((com.vicoleagues.sablehorizon.cockpit.CockpitControl)cab).cockpitStatus());
            if(helper.getTick()%600==0) {
                var result=((ace.flight.block.FlightControlComputerBlockEntity)cab).getLastResult();
                SableHorizon.LOG.info("NAVIGATION_TEST mass={} gravity={} velocity={} targetForce={} actualForce={} retained={} loaded={}",
                        sub.getMassTracker().getMass(),dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level,point),
                        RigidBodyHandle.of(sub).getLinearVelocity(new org.joml.Vector3d()),
                        result==null?"null":java.util.Arrays.toString(result.targetForce()),result==null?"null":java.util.Arrays.toString(result.actualForce()),
                        com.vicoleagues.sablehorizon.server.RetentionManager.shouldRetain(sub),container.getSubLevel(sub.getUniqueId())!=null);
            }
            helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(),"navigation created a loading ticket");
            for(var station:stations)helper.assertTrue(level.getChunkSource().getChunkNow(station.pos().getX()>>4,station.pos().getZ()>>4)==null,"station chunk was loaded by navigation");
            if(marker&&!visits.isEmpty()&&binding.flight.phase()==com.vicoleagues.sablehorizon.navigation.FlightLeg.Phase.CRUISING){
                var previous=NavigationData.get(level).stations.get(visits.getLast()).target();
                var desired=stations.get(binding.next).target().sub(previous);
                desired.y=0;
                if(desired.lengthSquared()>1){
                    var front=sub.logicalPose().orientation().transform(new org.joml.Vector3d(0,0,-1));
                    helper.assertTrue(front.dot(desired.normalize())>.98,"wrong cruise heading: "+front);
                    cruiseChecked[binding.next]=true;
                }
            }
            if(binding.status.equals("AT_STATION")) {
                UUID station=binding.route.stops().get(binding.next).station();
                if(point.distance(NavigationData.get(level).stations.get(station).target())<=NavigationService.POSITION_TOLERANCE
                        &&(visits.isEmpty()||!visits.getLast().equals(station))) {
                    if(marker){
                        var desired=stations.get(binding.next).settings().heading();
                        var forward=sub.logicalPose().orientation().transform(new org.joml.Vector3d(0,0,-1));
                        helper.assertTrue(forward.dot(desired)>0.98,"wrong station heading: "+forward);
                        if(!visits.isEmpty())helper.assertTrue(cruiseChecked[binding.next],"missing cruise heading check");
                    }
                    visits.add(station);SableHorizon.LOG.info("NAVIGATION_TEST marker={} visit={} station={} error={}",marker,visits.size(),station,binding.error);
                }
                if(visits.size()>=3) {
                    helper.assertTrue(visits.get(0).equals(stations.get(0).id())&&visits.get(1).equals(stations.get(1).id())&&visits.get(2).equals(stations.get(0).id()),"route did not cycle A-B-A");
                    NavigationService.unbind(level,sub.getUniqueId());helper.succeed();
                }
            }
            }catch(RuntimeException e){SableHorizon.LOG.error("navigation tick "+helper.getTick(),e);throw e;}
        });
    }
}
