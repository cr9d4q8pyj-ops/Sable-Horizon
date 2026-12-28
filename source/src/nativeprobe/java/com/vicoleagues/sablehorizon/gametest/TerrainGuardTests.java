package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("sablehorizon_fleet")
@PrefixGameTestTemplate(false)
public class TerrainGuardTests {
    @GameTest(template="empty",timeoutTicks=650,batch="guard")
    public static void missingAndChanged(GameTestHelper h){
        var level=h.getLevel();
        int origin=16008;
        level.setChunkForced(origin>>4,256,true);
        var sub=IndependentTests.assemble(h,origin,false);
        var data=NavigationData.get(level);
        var stops=new ArrayList<NavigationRoute.Stop>();
        for(int offset:new int[]{0,320}){
            var p=new BlockPos(origin+offset,160,4104);
            level.setBlockAndUpdate(p,CockpitContent.STATION.get().defaultBlockState());
            stops.add(new NavigationRoute.Stop(((MachineInfoBlockEntity)level.getBlockEntity(p)).station().id(),10));
        }
        var destination=data.stations.get(stops.getLast().station()).target();
        int x=origin+160;
        h.runAtTickTime(6,()->{
            IndependentTests.start(sub,destination.add(-160,8,0));
            NavigationService.bind(level,sub,UUID.randomUUID(),UUID.randomUUID(),new NavigationRoute(stops,178));
            level.setChunkForced(origin>>4,256,false);
        });
        h.runAtTickTime(150,()->{
            var b=data.bindings.get(sub.getUniqueId());
            h.assertTrue(b.status.equals("TERRAIN_PENDING")&&Math.abs(b.x-x)<2,"unsafe unknown terrain "+b.status);
            h.assertTrue(level.getChunkSource().getChunkNow(x>>4,256)==null,"scan generated terrain");
            h.assertTrue(TerrainPilot.scan(level,0,100,0,100,true).overBudget(),"pad budget");
            var p=new BlockPos(x,170,4104);
            level.setBlockAndUpdate(p,Blocks.STONE.defaultBlockState());
            var scan=TerrainPilot.scan(level,x,x,4104,4104,true);
            h.assertTrue(scan.live()&&scan.complete()&&scan.high()==171,"stale negative cache");
            level.removeBlock(p,false);
            h.assertTrue(TerrainPilot.scan(level,x,x,4104,4104,true).high()<171,"failed to pick up terrain edit");
            NavigationService.unbind(level,sub.getUniqueId());
            SableHorizon.LOG.info("GUARD passed missing area, no generation, budget and changed live height");
            h.succeed();
        });
    }
}
