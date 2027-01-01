package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.Runway;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.*;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_airport_restart")
@PrefixGameTestTemplate(false)
public final class AirportRestartTests {
    @GameTest(template="empty",timeoutTicks=9800,batch="resume")
    public static void recover(GameTestHelper h){
        var stage=System.getProperty("horizon.restartStage");
        var level=h.getLevel();
        var data=NavigationData.get(level);
        if(stage.equals("write")){
            var p=new net.minecraft.core.BlockPos(3296,170,0);
            var q=p.offset(432,0,-352);
            var from=Runway.parse(p,p.north(240),"84,64,280,144,23,1,140,-12");
            var to=Runway.parse(q,q.south(240),"84,64,280,144,23,2,140,-12");
            var r=new AirportTests.Rig(h,from,to);
            level.setBlockAndUpdate(to.pad().above(),net.minecraft.world.level.block.Blocks.RED_CONCRETE.defaultBlockState());
            h.runAtTickTime(25,()->{r.bind();r.lever(r.from,true);});
        }
        // GameTestServer clears test tickets between processes. Deliberately keep the
        // ground absent first. Simulate players returning to both airport footprints later.
        if(!stage.equals("write"))h.runAtTickTime(75,()->{
            var b=data.bindings.values().iterator().next();
            if(stage.equals("approach"))h.assertTrue(b.y>170 && b.airline.legs()==0,"ground body fell on cold start");
            for(var station:data.stations.values()){
                var f=station.settings().runway();
                var box=f.bounds().inflate(6);
                for(int i=(int)Math.floor(box.minX)>>4;i<=(int)Math.floor(box.maxX)>>4;i++)
                    for(int j=(int)Math.floor(box.minZ)>>4;j<=(int)Math.floor(box.maxZ)>>4;j++){
                        level.setChunkForced(i,j,true);
                        level.getChunk(i,j);
                    }
            }
        });
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<30)return;
            h.assertTrue(data.bindings.size()==1 && data.stations.size()==2,"lost or duplicated airline");
            var b=data.bindings.values().iterator().next();
            var f=b.airline;
            h.assertTrue(f!=null && !b.stopped() && f.legs()<=1 && f.aborts()<=1,"lost state "+b.fault);
            var raw=SubLevelContainer.getContainer(level).getSubLevel(b.vehicle);
            if(t==30 || t%150==0)SableHorizon.LOG.info("SERVICE_RELOAD stage={} t={} id={} next={} phase={} why={} x={} y={} z={} claim={} live={} legs={}",
                    stage,t,b.vehicle,b.next,f.phase(),f.reason(),b.x,b.y,b.z,b.berth,raw!=null,f.legs());
            if(!(raw instanceof ServerSubLevel sub))return;
            if(stage.equals("write") && f.phase()==ENTRY && t>=530){
                h.assertTrue(b.berth!=null && b.next==0,"missing entry claim");
                SableHorizon.LOG.info("SERVICE_SAVED ground {} claim={}",b.vehicle,b.berth);
                h.succeed();
            }else if(stage.equals("approach") && f.phase()==FINAL && b.next==1 && f.field().along(b.x,b.z)>-170){
                h.assertTrue(b.berth!=null && b.berth.equals(b.route.stops().get(1).station()),"missing approach claim");
                SableHorizon.LOG.info("SERVICE_SAVED flight {} claim={}",b.vehicle,b.berth);
                h.succeed();
            }else if(stage.equals("read") && f.phase()==STAND && b.next==1 && b.stable>=20 && b.waited>=5){
                var station=data.stations.get(b.route.stops().get(b.next).station());
                h.assertTrue(f.legs()==1 && b.berth==null && station.settings().runway().side(f.field())==1 && f.field().guides().size()==1,"lost airport layout");
                h.assertTrue(NavigationService.isDocked(level,b,station.id()) && level.getBlockState(station.pos()).getValue(VehicleStationBlock.POWERED),"not docked");
                var drive=((CockpitControl)NavigationService.cockpit(sub)).airplane();
                h.assertTrue(drive.dynamics().contacts()>=2 && drive.dynamics().speed()<.15 && !drive.powered(),"unsafe stop");
                SableHorizon.LOG.info("SERVICE_ARRIVED stand=B {} legs={} error={} go_arounds={} claim={}",b.vehicle,f.legs(),b.error,f.aborts(),b.berth);
                NavigationService.unbind(level,b.vehicle);
                h.succeed();
            }
        });
    }
}
