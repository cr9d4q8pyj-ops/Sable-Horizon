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

@GameTestHolder("sablehorizon_velocity")
@PrefixGameTestTemplate(false)
public final class MaximumShipTests {
    @GameTest(template="empty",timeoutTicks=4400,batch="free_ship")
    public static void freeThenTurn(GameTestHelper h){
        var level=h.getLevel();var data=NavigationData.get(level);
        var p=new BlockPos(8808,160,4104);
        var a=p.east(600);var b=a.south(176);
        var chunks=new LinkedHashSet<net.minecraft.world.level.ChunkPos>();
        for(int x=p.getX()-16;x<=a.getX()+16;x+=16)chunks.add(new net.minecraft.world.level.ChunkPos(new BlockPos(x,160,p.getZ())));
        for(int z=p.getZ();z<=b.getZ()+16;z+=16)for(int x=-1;x<=1;x++)chunks.add(new net.minecraft.world.level.ChunkPos(new BlockPos(a.getX()+16*x,160,z)));
        for(var chunk:chunks){level.setChunkForced(chunk.x,chunk.z,true);level.getChunk(chunk.x,chunk.z);}
        var sub=IndependentTests.assemble(h,p.getX(),false);
        var cab=NavigationService.cockpit(sub);
        var stops=new ArrayList<NavigationRoute.Stop>();
        for(var pos:List.of(a,b,p)){
            level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
            var be=(MachineInfoBlockEntity)level.getBlockEntity(pos);
            var id=be.station().id();
            stops.add(pos.equals(a)?new NavigationRoute.Stop(id,0,true,false,null,null):
                    new NavigationRoute.Stop(id,400,false,false,null,pos.equals(b)?10.0:null));
        }
        var route=new NavigationRoute(stops,181,FlightLimits.UNLIMITED,5);
        h.runAtTickTime(6,()->{
            IndependentTests.start(sub,new Vector3d(p.getX()+.5,181,p.getZ()+.5));
            NavigationService.bind(level,sub,UUID.randomUUID(),UUID.randomUUID(),route);
        });
        int[] earlier={0};double[] peak={0,0},turn={-1},miss={-1};
        h.onEachTick(()->{
            int t=(int)h.getTick();if(t<=6)return;
            var f=data.bindings.get(sub.getUniqueId());
            var point=NavigationService.cockpitPosition(sub,cab);
            h.assertTrue(!f.stopped() && f.next<=1,"navigation halted "+f.fault);
            peak[f.next]=Math.max(peak[f.next],f.speed);
            if(earlier[0]==0 && f.next==1){
                turn[0]=f.speed;miss[0]=Math.hypot(point.x-a.getX()-.5,point.z-a.getZ()-.5);
            }
            if(t%120==0 || earlier[0]!=f.next)SableHorizon.LOG.info("SHIP_TRIAL {} p={} next={} state={} v={} peak={}",
                    t,point,f.next,f.status,f.speed,peak[0]);
            earlier[0]=f.next;
            if(f.next==1 && f.waited>=15){
                SableHorizon.LOG.info("MAX_SHIP peak={} gate={} error={} limited={} stop={} ticks={}",peak[0],turn[0],miss[0],peak[1],f.speed,t);
                h.assertTrue(peak[0]>16 && turn[0]>=0 && turn[0]<.4 && miss[0]<1
                        && peak[1]>7 && peak[1]<10.8 && f.speed<.25,"airship did not brake or respect leg");
                NavigationService.unbind(level,sub.getUniqueId());
                for(var chunk:chunks)level.setChunkForced(chunk.x,chunk.z,false);
                h.succeed();
            }
        });
    }
}
