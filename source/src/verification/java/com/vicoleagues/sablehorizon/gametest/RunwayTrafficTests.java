package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.Trainer;
import com.vicoleagues.sablehorizon.airport.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.Binding;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_airport")
@PrefixGameTestTemplate(false)
public final class RunwayTrafficTests {
    @GameTest(template="empty",timeoutTicks=12500,batch="mountain")
    public static void departureUnknown(GameTestHelper h){
        var a=new BlockPos(-11200,155,1000);
        var z=a.offset(625,22,-430);
        var r=new AirportTests.Rig(h,new Runway(a,a.north(224),88,96,250,124),
                new Runway(z,z.south(272),96,-56,250,-124));
        var missing=new net.minecraft.world.level.ChunkPos(r.a.end());
        // A forced neighbour brings a two-chunk halo. Withdraw the whole far end.
        var remote=r.chunks.stream().filter(c->c.getChessboardDistance(missing)<=4).toList();
        for(var c:remote)r.l.setChunkForced(c.x,c.z,false);
        int[] event=new int[3];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25)r.bind();
            var f=r.binding.airline;
            if(event[0]==0 && t>=80 && r.l.getChunkSource().getChunkNow(missing.x,missing.z)==null){
                event[0]=t;r.lever(r.from,true);
            }
            if(event[0]>0 && t==event[0]+40){
                h.assertTrue(f.phase()==STAND && f.reason().equals("UNKNOWN") && r.binding.berth==null &&
                        r.l.getChunkSource().getChunkNow(missing.x,missing.z)==null,"unloaded runway probed or cleared");
                var report=new net.minecraft.nbt.CompoundTag();
                f.describe(report,NavigationData.get(r.l),r.binding);
                var section=new net.minecraft.world.level.ChunkPos(BlockPos.of(report.getLong("RunwayIssue")));
                h.assertTrue(r.l.getChunkSource().getChunkNow(section.x,section.z)==null && remote.contains(section),"unknown section not identified");
                event[1]=t;
                for(var c:remote){r.l.setChunkForced(c.x,c.z,true);r.l.getChunk(c.x,c.z);}
            }
            if(t%600==0)SableHorizon.LOG.info("MOUNTAIN {} {}/{} s={} t={} h={} v={}",t,f.phase(),f.reason(),
                    f.field().along(r.binding.x,r.binding.z),f.field().right(r.binding.x,r.binding.z),
                    r.binding.y-f.field().floor(),r.binding.speed);
            if(f.legs()==1 && r.signal(r.to)){
                h.assertTrue(event[1]>0 && r.binding.error<.8,"unknown test incomplete");
                event[2]=t;
                SableHorizon.LOG.info("AIRPORT no loading, then uphill 22 blocks {} error={}",Arrays.toString(event),r.binding.error);
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=12500,batch="traffic")
    public static void missingDestination(GameTestHelper h){
        var r=new AirportTests.Rig(h,-4500);
        var l=r.l;
        var data=NavigationData.get(l);
        var pos=r.to.pos();
        var previous=l.getBlockState(pos);
        var saved=l.getBlockEntity(pos).saveWithoutMetadata(l.registryAccess());
        var waypoint=r.a.point(385,10).above(3);
        var id=UUID.randomUUID();
        data.station(new NavigationData.Station(id,r.from.dimension(),waypoint,"Fix"));
        int[] events=new int[5];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                var route=new NavigationRoute(List.of(new NavigationRoute.Stop(r.from.id(),28),
                        new NavigationRoute.Stop(id,0,true,false,207,16d),new NavigationRoute.Stop(r.to.id(),100)),205,16,5);
                NavigationService.bind(l,r.sub,UUID.randomUUID(),UUID.randomUUID(),route);
                r.binding=data.bindings.get(r.sub.getUniqueId());
            }
            var b=r.binding;
            var f=b.airline;
            if(b.next==1){
                h.assertTrue(b.berth==null && !NavigationService.isDocked(l,b,id),"waypoint occupied");
                events[0]++;
            }
            if(f.phase()==FINAL && events[1]==0){
                // Remove the actual block, not just the cached directory row.
                l.removeBlock(pos,false);
                h.assertTrue(!data.stations.containsKey(r.to.id()),"stale airport registration");
                events[1]=t;
            }
            if(events[1]>0 && events[4]==0){
                h.assertTrue(!b.stopped() && r.drive.dynamics().speed()>11.5 && !r.drive.dynamics().braking(),"airborne brake");
                if(f.phase()==GO_AROUND && f.reason().equals("MISSING") && b.berth==null)events[2]++;
                if(f.phase()==ORBIT && f.reason().equals("MISSING"))events[3]++;
                if(events[3]==350){
                    l.setBlockAndUpdate(pos,previous);
                    var be=(MachineInfoBlockEntity)l.getBlockEntity(pos);
                    be.loadWithComponents(saved,l.registryAccess());
                    h.assertTrue(r.to.id().equals(be.station().id()),"failed to restore original station");
                    events[4]=t;
                }
            }
            if(f.legs()==1 && r.signal(r.to)){
                h.assertTrue(f.aborts()==1 && Arrays.stream(events).allMatch(e->e>0),"incomplete test "+Arrays.toString(events));
                SableHorizon.LOG.info("AIRPORT waypoint and lost destination {} landed={}",Arrays.toString(events),t);
                data.removeStation(id);
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=10000,batch="traffic")
    public static void blockedTaxiway(GameTestHelper h){
        var r=new AirportTests.Rig(h,-9200);
        var obstruction=r.b.point(120,r.b.lane()).above();
        int[] event=new int[4];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){r.bind();r.lever(r.from,true);}
            var f=r.binding.airline;
            // Introduce the obstruction at normal taxi pace, after clearing the exit bend.
            if(f.phase()==TAXI_IN && event[0]==0 && r.drive.dynamics().speed()>5.4){
                h.assertTrue(r.binding.berth==null,"arrival failed to release runway");
                r.l.setBlockAndUpdate(obstruction,Blocks.STONE.defaultBlockState());
                event[0]=t;
            }
            if(event[0]>0 && event[1]==0 && f.reason().equals("BLOCKED"))event[1]=t;
            if(event[0]>0 && t==event[0]+100){
                h.assertTrue(event[1]>0 && f.phase()==TAXI_IN && r.drive.dynamics().speed()<.1 &&
                        r.drive.dynamics().braking() && !r.signal(r.to),"taxi obstruction ignored");
                r.l.removeBlock(obstruction,false);
                event[2]=t;
            }
            if(f.legs()==1 && r.signal(r.to)){
                SableHorizon.LOG.info("TAXI resume events={} aborts={} error={}",Arrays.toString(event),f.aborts(),r.binding.error);
                h.assertTrue(event[2]>0 && f.aborts()==0 && r.binding.error<.4,"failed to resume taxi");
                event[3]=t;
                SableHorizon.LOG.info("AIRPORT safe taxi stop and resume {}",Arrays.toString(event));
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=14500,batch="traffic")
    public static void twoAircraft(GameTestHelper h){
        var a=new BlockPos(1200,170,-2000);
        var b=a.offset(352,0,-230);
        var c=a.north(460);
        var r=new AirportTests.Rig(h,new Runway(a,a.east(240),84,-64,280,144),
                new Runway(b,b.west(224),84,-64,280,-144));
        var far=new Runway(c,c.east(240),84,56,280,144);
        var start=r.build(far,"C");
        var second=Trainer.assemble(r.l,far.pad().above(3),far.direction().getOpposite(),null);
        var data=NavigationData.get(r.l);
        int[] event=new int[5];
        String[] last={"",""};
        var seen=new LinkedHashSet<UUID>();
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<30)return;
            if(t==30){
                r.bind();
                var route=new NavigationRoute(List.of(new NavigationRoute.Stop(start.id(),28),
                        new NavigationRoute.Stop(r.to.id(),28,false,true,null,null)),205,16,5);
                NavigationService.bind(r.l,second,UUID.randomUUID(),UUID.randomUUID(),route);
                r.lever(r.from,true);
            }
            var flights=List.of(r.binding,data.bindings.get(second.getUniqueId()));
            int granted=0,landing=0;
            for(int i=0;i<2;i++){
                var flight=flights.get(i);
                var f=flight.airline;
                var phase=f.phase();
                if(r.to.id().equals(flight.berth))granted++;
                if(phase==FINAL || phase==FLARE){
                    h.assertTrue(flight.route.stops().get(flight.next).station().equals(flight.berth),"approach without clearance");
                }
                if((phase==FINAL || phase==FLARE) && flight.next==1){
                    landing++;seen.add(flight.vehicle);
                    h.assertTrue(r.to.id().equals(flight.berth),"wrong airport");
                }
                if(flight.holdingSlot==1)event[0]++;
                if(f.reason().equals("OCCUPIED")&&phase==ORBIT)event[1]++;
                h.assertTrue(!flight.stopped() && flight.y>169,"lost aircraft "+i+": "+flight.fault);
                String status=phase+"/"+f.reason();
                if(!last[i].equals(status)||t%500==0)
                    SableHorizon.LOG.info("TOWER {} #{} {} legs={} slot={} claim={} xyz={} {} {}",t,i,status,
                            f.legs(),flight.holdingSlot,flight.berth,(int)flight.x,(int)flight.y,(int)flight.z);
                last[i]=status;
            }
            h.assertTrue(granted<=1 && landing<=1,"double grant");
            if(r.signal(r.to) && event[2]==0){
                h.assertTrue(seen.size()==1,"double arrival");
                event[2]=t;
            }
            if(event[2]>0 && t==event[2]+80){
                h.assertTrue(seen.size()==1,"arrival on occupied stand");
                r.lever(r.to,true);
                event[3]=t;
            }
            if(seen.size()==2 && r.signal(r.to) && t>event[3]+200){
                event[4]=t;
                h.assertTrue(Arrays.stream(event).allMatch(e->e>0),"queue/ownership not exercised: "+Arrays.toString(event));
                h.assertTrue(flights.stream().allMatch(f->f.airline.legs()>=1),"missing leg");
                SableHorizon.LOG.info("AIRPORT separation {} first={} second={}",Arrays.toString(event),seen.iterator().next(),t);
                NavigationService.unbind(r.l,second.getUniqueId());
                r.close(h);
            }
        });
    }
}
