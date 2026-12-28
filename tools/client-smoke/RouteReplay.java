package com.vicoleagues.sablehorizon.client;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
@GameTestHolder("sablehorizon_restart")
@PrefixGameTestTemplate(false)
public class RouteReplay {
 private static final boolean RESUME_PAUSED=false;
 @GameTest(template="empty",timeoutTicks=10000)
 public static void replay(GameTestHelper h){
    var data=NavigationData.get(h.getLevel());
    var seen=new HashMap<UUID,String>();
    var visits=new HashMap<UUID,Set<Integer>>();
    for(var b:data.bindings.values())if(!b.paused)visits.put(b.vehicle,new HashSet<>());
    h.assertTrue(!visits.isEmpty(),"requires active flights");
    h.onEachTick(()->{
       for(var b:data.bindings.values()){
           if(RESUME_PAUSED && h.getTick()==40 && b.paused){
               for(var level:h.getLevel().getServer().getAllLevels())if(level.dimension().location().toString().equals(b.dimension)){
                   NavigationService.pause(level,b.vehicle,false);
                   h.assertTrue(!b.paused,"could not resume");
                   visits.put(b.vehicle,new HashSet<>());
                   SableHorizon.LOG.info("REPLAY resumed {}",b.vehicle);
               }
           }
           if(h.getTick()==20)for(var level:h.getLevel().getServer().getAllLevels()){
               var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
               if(container!=null && container.getSubLevel(b.vehicle) instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel body){
                   var counts=new TreeMap<String,Integer>();
                   for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()){
                       var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock());
                       counts.merge(id.toString(),1,Integer::sum);
                       if(be instanceof com.vicoleagues.sablehorizon.cockpit.ShaftThruster.Motor jet)
                           SableHorizon.LOG.info("SHAFT_REPLAY {} {} rpm={} capacity={} applied={}",b.vehicle,
                                   jet.getBlockState(),jet.getSpeed(),jet.thrust(),jet.appliedThrust());
                   }
                   SableHorizon.LOG.info("EQUIPMENT {} {}",b.vehicle,counts);
               }
           }
           if(!b.status.equals(seen.put(b.vehicle,b.status))||h.getTick()%500==0)
                SableHorizon.LOG.info("REPLAY t={} {} {} next={} {} y={} speed={}",h.getTick(),b.vehicle,b.dimension,b.next,b.status,b.y,b.speed);
           if(!visits.containsKey(b.vehicle))continue;
           h.assertTrue(!b.stopped()&&!b.status.equals("TERRAIN_LIMIT"),"fault "+b.status+" "+b.fault);
           if(b.status.equals("AT_STATION"))visits.get(b.vehicle).add(b.next);
       }
       if(h.getTick()%500==0)for(var level:h.getLevel().getServer().getAllLevels())
            SableHorizon.LOG.info("CACHE {} {}",level.dimension(),TerrainCache.of(level).summary());
       if(visits.entrySet().stream().allMatch(e->e.getValue().size()==data.bindings.get(e.getKey()).route.stops().size())){
           SableHorizon.LOG.info("REPLAY passed all stops t={} flights={}",h.getTick(),visits.size());h.succeed();
       }
    });
 }
}
