package com.vicoleagues.sablehorizon.gametest;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("sablehorizon_fleet")
@PrefixGameTestTemplate(false)
public class FleetTests {
    @GameTest(template="empty",timeoutTicks=2400,batch="fleet")
    public static void fleet(GameTestHelper h){
        int count=Integer.getInteger("horizon.fleet",10);
        var level=h.getLevel();
        var data=NavigationData.get(level);
        var ships=new ArrayList<ServerSubLevel>();
        var routes=new ArrayList<NavigationRoute>();
        for(int x=624;x<=625+count*3;x++)for(int z=255;z<=257;z++)level.getChunk(x,z);
        for(int i=0;i<count;i++){
            int origin=10008+i*48;
            level.setChunkForced(origin>>4,256,true);
            ships.add(IndependentTests.assemble(h,origin,false));
            var stops=new ArrayList<NavigationRoute.Stop>();
            for(int offset:new int[]{0,24}){
                var p=new BlockPos(origin+offset,160,4104);
                level.setBlockAndUpdate(p,CockpitContent.STATION.get().defaultBlockState());
                stops.add(new NavigationRoute.Stop(((MachineInfoBlockEntity)level.getBlockEntity(p)).station().id(),40));
            }
            routes.add(new NavigationRoute(stops,178));
        }
        h.runAtTickTime(5,()->{
            for(int i=0;i<count;i++){
                var sub=ships.get(i);
                var route=routes.get(i);
                IndependentTests.start(sub,data.stations.get(route.stops().getFirst().station()).target());
                NavigationService.bind(level,sub,UUID.randomUUID(),UUID.randomUUID(),route);
                level.setChunkForced((10008+i*48)>>4,256,false);
            }
        });
        var docked=new HashSet<UUID>();
        var timings=new ArrayList<Long>();long[] before={0};
        h.onEachTick(()->{
            if(h.getTick()<10)return;
            long now=System.nanoTime();
            if(h.getTick()>100)timings.add(now-before[0]);
            before[0]=now;
            for(var sub:ships){
                var b=data.bindings.get(sub.getUniqueId());
                h.assertTrue(b!=null&&!b.stopped(),"missing flight");
                if(b.next==1&&b.status.equals("AT_STATION"))docked.add(b.vehicle);
            }
            if(docked.size()==count){
                Collections.sort(timings);
                SableHorizon.LOG.info("FLEET docked={} t={} medianMs={} p95Ms={} {}",count,h.getTick(),timings.get(timings.size()/2)/1e6,timings.get(timings.size()*95/100)/1e6,TerrainCache.of(level).summary());
                for(var ship:ships)NavigationService.unbind(level,ship.getUniqueId());
                h.succeed();
            }
        });
    }
}
