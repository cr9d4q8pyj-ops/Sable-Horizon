package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;
import java.util.*;

@GameTestHolder("sablehorizon_native")
@PrefixGameTestTemplate(false)
public final class TerrainTests {
    @GameTest(template="empty",timeoutTicks=3600,batch="two_aircraft")
    public static void queueOutsideApproach(GameTestHelper h){
        var level=h.getLevel();
        for(int x=370;x<=374;x++)level.setChunkForced(x,256,true);
        var a=IndependentTests.assemble(h,5928,false);
        for(int x=369;x<=376;x++)for(int z=255;z<=262;z++)level.getChunk(x,z);
        var b=IndependentTests.assemble(h,5992,false);
        var data=NavigationData.get(level);
        var station=new BlockPos(5960,160,4104);
        var stops=new ArrayList<NavigationRoute.Stop>();
        for(var pos:List.of(station,station.east(48))){
            level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
            var be=(MachineInfoBlockEntity)level.getBlockEntity(pos);
            be.configureStation(new StationSettings(10,180,0,32,80));
            stops.add(new NavigationRoute.Stop(be.station().id(),550));
        }
        var route=new NavigationRoute(stops,179);
        h.runAtTickTime(6,()->{
            IndependentTests.start(a,new Vector3d(5960.5,179,4104.5));
            IndependentTests.start(b,new Vector3d(5928.5,179,4104.5));
            for(var sub:List.of(a,b))NavigationService.bind(level,sub,UUID.randomUUID(),UUID.randomUUID(),route);
        });
        boolean[] flag={false,false};
        h.onEachTick(()->{
            if(h.getTick()<10)return;
            var owner=data.bindings.get(a.getUniqueId());
            var waiting=data.bindings.get(b.getUniqueId());
            if(h.getTick()%200==0)SableHorizon.LOG.info("QUEUE t={} owner={} waiter={} z={} rank={}",h.getTick(),owner.status,waiting.status,waiting.z,BerthManager.rank(data,waiting));
            h.assertTrue(!waiting.stopped()&&!owner.stopped(),"navigation fault");
            h.assertTrue(owner.berth==null||!owner.berth.equals(waiting.berth),"double grant");
            if(waiting.status.equals("WAITING_BERTH") && waiting.z>4170)flag[0]=true;
            if(waiting.status.equals("AT_STATION")){
                h.assertTrue(flag[0]&&owner.next==1,"missed handoff");
                SableHorizon.LOG.info("QUEUE passed handoff t={}",h.getTick());
                for(var sub:List.of(a,b))NavigationService.unbind(level,sub.getUniqueId());
                for(int x=370;x<=374;x++)level.setChunkForced(x,256,false);
                h.succeed();
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=2500,batch="terrain")
    public static void ridgeAndTouchdown(GameTestHelper h){
        var level=h.getLevel();
        for(int x=352;x<=354;x++){level.setChunkForced(x,256,true);level.getChunk(x,256);}
        var sub=IndependentTests.assemble(h,5640,false);
        var cab=NavigationService.cockpit(sub);
        var data=NavigationData.get(level);
        var a=new BlockPos(5640,160,4104);
        var b=a.east(32);
        for(int i=-5;i<=5;i++)for(int j=-5;j<=5;j++)level.setBlockAndUpdate(b.offset(i,0,j),Blocks.STONE.defaultBlockState());
        for(int z=-4;z<=4;z++)for(int y=0;y<=14;y++)
            level.setBlockAndUpdate(a.offset(16,y,z),Blocks.STONE.defaultBlockState());
        var stops=new ArrayList<NavigationRoute.Stop>();
        for(var pos:List.of(b,a)){
            level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
            var be=(MachineInfoBlockEntity)level.getBlockEntity(pos);
            if(pos.equals(b))be.configureStation(new StationSettings(1,180));
            stops.add(new NavigationRoute.Stop(be.station().id(),80));
        }
        var hole=b.east(2);
        level.removeBlock(hole,false);
        var roof=a.offset(13,level.getMaxBuildHeight()-1-a.getY(),0);
        level.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState());
        var route=new NavigationRoute(stops,171);
        var phases=new HashSet<String>();
        double[] clearance={100};
        int[] parked={0};
        h.runAtTickTime(5,()->{
            IndependentTests.start(sub,new Vector3d(5640.5,170.5,4104.5));
            NavigationService.bind(level,sub,UUID.randomUUID(),UUID.randomUUID(),route);
        });
        h.onEachTick(()->{
            int tick=(int)h.getTick();
            if(tick<=5)return;
            var flight=data.bindings.get(sub.getUniqueId());
            var point=NavigationService.cockpitPosition(sub,cab);
            if(tick==30){
                h.assertTrue(flight.status.equals("TERRAIN_BLOCKED") && point.x<5642,"ceiling hold missing");
                level.removeBlock(roof,false);
            }
            if(tick>100 && flight.status.equals("TERRAIN_BLOCKED")&&level.isEmptyBlock(hole)){
                h.assertTrue(point.y>174,"unsafe descent onto broken pad");
                level.setBlockAndUpdate(hole,Blocks.STONE.defaultBlockState());
            }
            var box=sub.boundingBox();
            if(phases.add(flight.status)||tick%100==0)
                SableHorizon.LOG.info("TERRAIN t={} state={} p={} bottom={} speed={} box={} err={}",tick,flight.status,point,box.minY(),flight.speed,box,flight.error);
            h.assertTrue(!flight.stopped(),"navigation fault "+flight.fault);
            if(box.maxX()>=5656&&box.minX()<=5657)clearance[0]=Math.min(clearance[0],box.minY()-175);
            if(flight.status.equals("AT_STATION")){
                parked[0]++;
                if(parked[0]==30){
                    h.assertTrue(phases.contains("AVOIDING_TERRAIN")&&phases.contains("LANDING"),"missing phases "+phases);
                    h.assertTrue(clearance[0]>1&&clearance[0]<99,"ridge clearance "+clearance[0]);
                    h.assertTrue(Math.abs(box.minY()-161)<.12 && flight.speed<.12,"no contact "+box.minY());
                    h.assertTrue(!((CockpitControl)cab).animationWorking(),"grounded engines still active");
                }
            }
            if(flight.next==1&&point.y>165){
                h.assertTrue(parked[0]>=30,"no stable landing");
                SableHorizon.LOG.info("TERRAIN passed clearance={} parked={}",clearance[0],parked[0]);
                NavigationService.unbind(level,sub.getUniqueId());
                for(int x=352;x<=354;x++)level.setChunkForced(x,256,false);
                h.succeed();
            }
        });
    }
}
