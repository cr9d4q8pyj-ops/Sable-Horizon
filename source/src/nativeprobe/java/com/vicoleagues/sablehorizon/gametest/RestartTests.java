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

@GameTestHolder("sablehorizon_restart")
@PrefixGameTestTemplate(false)
public final class RestartTests {
    @GameTest(template="empty",timeoutTicks=2000,batch="resume")
    public static void acrossProcesses(GameTestHelper h){
        var level=h.getLevel();
        var data=NavigationData.get(level);
        var container=SubLevelContainer.getContainer(level);
        var schedule=new UUID(7,12345);
        boolean first="write".equals(System.getProperty("horizon.restartStage"));
        if(Boolean.getBoolean("horizon.verifyModes")){
            var pos=new BlockPos(9004,160,9004);
            level.getChunkAt(pos);
            if(first){
                level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
                level.setBlockAndUpdate(pos.east(),CockpitContent.STATION.get().defaultBlockState());
                var cab=level.getBlockEntity(pos);
                ((CockpitControl)cab).tuning().mode(TransportMode.AIRPLANE);
                cab.setChanged();
                ((MachineInfoBlockEntity)level.getBlockEntity(pos.east())).changeMode("airplane");
            } else {
                var cab=(CockpitControl)level.getBlockEntity(pos);
                var station=((MachineInfoBlockEntity)level.getBlockEntity(pos.east())).station();
                h.assertTrue(cab.tuning().mode()==TransportMode.AIRPLANE && station.settings().mode()==TransportMode.AIRPLANE,"lost modes on restart");
                SableHorizon.LOG.info("MODE restored cockpit and station after restart");
            }
        }
        if(first){
            level.setChunkForced(312,256,true);
            var sub=IndependentTests.assemble(h,5000,false);
            for(int x=561;x<=567;x++)for(int z=561;z<=563;z++)level.getChunk(x,z);
            var stops=new ArrayList<NavigationRoute.Stop>();
            for(int i=0;i<2;i++){
                var p=new BlockPos(9000+64*i,160,9000);
                level.setBlockAndUpdate(p,CockpitContent.STATION.get().defaultBlockState());
                stops.add(new NavigationRoute.Stop(((MachineInfoBlockEntity)level.getBlockEntity(p)).station().id(),40));
            }
            h.runAtTickTime(5,()->{
                IndependentTests.start(sub,data.stations.get(stops.getFirst().station()).target());
                NavigationService.bind(level,sub,new UUID(0,0),schedule,new NavigationRoute(stops,178));
                level.setChunkForced(312,256,false);
            });
        }
        h.onEachTick(()->{
            if(h.getTick()<10)return;
            var b=data.bindings.values().stream().filter(it->schedule.equals(it.schedule)).findFirst().orElseThrow(
                    ()->new IllegalStateException("saved schedule missing"));
            var live=container.getSubLevel(b.vehicle);
            if(h.getTick()%100==0||h.getTick()==10)SableHorizon.LOG.info("RESTART step={} id={} next={} phase={} x={} pointer={} live={}",
                    System.getProperty("horizon.restartStage"),b.vehicle,b.next,b.status,b.x,b.pointer,live!=null);
            h.assertTrue(!b.stopped(),"route stopped: "+b.fault);
            if(first && b.next==1 && b.status.equals("CRUISING")&&b.x>9020){
                SableHorizon.LOG.info("SAVE_IN_FLIGHT id={} x={} y={}",b.vehicle,b.x,b.y);
                h.succeed();
            }
            if(!first && b.next==1 && b.status.equals("AT_STATION")){
                var point=NavigationService.cockpitPosition((ServerSubLevel)live,NavigationService.cockpit((ServerSubLevel)live));
                double err=point.distance(data.stations.get(b.route.stops().get(1).station()).target());
                h.assertTrue(err<1,"restarted outside dock");
                SableHorizon.LOG.info("RESUMED_DOCK id={} error={}",b.vehicle,err);
                NavigationService.unbind(level,b.vehicle);
                h.succeed();
            }
        });
    }
}
