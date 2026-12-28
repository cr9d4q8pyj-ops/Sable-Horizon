package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.navigation.*;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.VehicleStationBlock;
import java.io.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_v070")
@PrefixGameTestTemplate(false)
public final class DispatchGameTests {
    private static FlightLeg leg(String phase,Vector3d point){
        var t=new CompoundTag();t.putInt("Schema",2);t.putString("Phase",phase);
        t.putDouble("DepartureX",point.x);t.putDouble("DepartureZ",point.z);return FlightLeg.load(t);
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void redstoneAndDwellBothRequired(GameTestHelper h){
        var level=h.getLevel();var pos=h.absolutePos(new BlockPos(2,3,2));
        level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState().setValue(VehicleStationBlock.POWERED,true));
        level.setBlockAndUpdate(pos.below(),Blocks.AIR.defaultBlockState());
        var station=new NavigationData.Station(UUID.randomUUID(),level.dimension().location().toString(),pos,"signal-test");
        h.assertTrue(!DepartureSignal.powered(level,station),"Station occupancy output triggered its own release input");
        h.assertTrue(level.getBlockState(pos).getSignal(level,pos,Direction.UP)==0,"Station output feeds bottom input");
        var point=station.target();var zero=new Vector3d();var flight=leg("HOLDING",point);
        for(int i=0;i<200;i++)h.assertTrue(!flight.tick(point,zero,zero,(int)Math.ceil(point.y),point,40,false,0,false,false).departed(),"No signal, but flight departed");
        level.setBlockAndUpdate(pos.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        h.assertTrue(DepartureSignal.powered(level,station),"Bottom redstone block not detected");
        h.assertTrue(flight.tick(point,zero,zero,(int)Math.ceil(point.y),point,40,false,0,false,true).departed(),"Stable flight did not depart after time and signal");
        var early=leg("HOLDING",point);
        for(int i=0;i<40;i++)h.assertTrue(!early.tick(point,zero,zero,(int)Math.ceil(point.y),point,80,false,0,false,true).departed(),"Signal bypassed minimum dwell time");
        var immediate=leg("DESCENDING",point);
        for(int i=0;i<30;i++)h.assertTrue(!immediate.tick(point,zero,zero,(int)Math.ceil(point.y),point,0,false,0,false,false).departed(),"Zero-second stop bypassed redstone requirement");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void waypointStaysAtLegHeightAndSkipsDocking(GameTestHelper h){
        var point=new Vector3d(10,80,10);var target=new Vector3d(10,120,10);var zero=new Vector3d();
        var flight=leg("CRUISING",point);boolean passed=false;
        for(int i=0;i<8;i++){
            var step=flight.tick(point,zero,zero,80,target,0,true,0,true,true);
            h.assertTrue(!step.arrived()&&step.target().y==80,"Waypoint descended or generated docking arrival");
            if(step.departed()){passed=true;break;}
        }
        h.assertTrue(passed,"Waypoint never advanced the route");h.succeed();
    }
    private static NavigationData.Binding binding(NavigationData data,NavigationRoute route,String dim){
        var b=new NavigationData.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),dim,route);data.bindings.put(b.vehicle,b);return b;
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void berthQueueSurvivesSaveAndReleasesAfterClearance(GameTestHelper h){
        var data=new NavigationData();String dim=h.getLevel().dimension().location().toString();
        var a=new NavigationData.Station(UUID.randomUUID(),dim,new BlockPos(0,50,0),"A");
        var z=new NavigationData.Station(UUID.randomUUID(),dim,new BlockPos(200,50,0),"B");data.station(a);data.station(z);
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a.id(),100),new NavigationRoute.Stop(z.id(),100)));
        var owner=binding(data,route,dim);owner.x=1000;owner.y=128;owner.z=1000;
        h.assertTrue(BerthManager.request(data,owner,a,1),"Free berth not granted");
        BerthManager.refresh(h.getLevel(),data);
        h.assertTrue(a.id().equals(owner.berth),"Approaching reservation was released while distant");
        owner.x=0;owner.y=a.target().y;owner.z=0;
        var first=binding(data,route,dim);var second=binding(data,route,dim);
        h.assertTrue(!BerthManager.request(data,first,a,10)&&!BerthManager.request(data,second,a,11),"Occupied berth admitted another flight");
        h.assertTrue(BerthManager.holdingPoint(data,first,a).distance(BerthManager.holdingPoint(data,second,a))>=63,"Queue positions overlap");
        var secondSlot=BerthManager.holdingPoint(data,second,a);
        h.assertTrue(BerthManager.rank(data,second)==2,"wrong initial rank");
        var restored=NavigationData.load(data.save(new CompoundTag(),h.getLevel().registryAccess()),h.getLevel().registryAccess());
        owner=restored.bindings.get(owner.vehicle);first=restored.bindings.get(first.vehicle);second=restored.bindings.get(second.vehicle);
        h.assertTrue(a.id().equals(owner.berth)&&first.queueSince<second.queueSince,"Reservation or queue order lost after reload");
        owner.next=1;owner.x=5;BerthManager.refresh(h.getLevel(),restored);
        h.assertTrue(a.id().equals(owner.berth),"Departing hull lost its reservation before clearing dock");
        owner.x=80;BerthManager.refresh(h.getLevel(),restored);
        h.assertTrue(owner.berth==null,"Cleared berth stayed occupied");
        h.assertTrue(!BerthManager.request(restored,second,a,12),"Newer flight jumped the queue");
        h.assertTrue(BerthManager.request(restored,first,a,12),"Oldest waiting flight was not admitted");
        h.assertTrue(BerthManager.rank(restored,second)==1&&BerthManager.holdingPoint(restored,second,a).equals(secondSlot),"moving slot after handoff");
        var third=binding(restored,route,dim);
        h.assertTrue(!BerthManager.request(restored,third,a,13)&&third.holdingSlot!=second.holdingSlot,"slot collision");
        second.paused=true;BerthManager.refresh(h.getLevel(),restored);
        h.assertTrue(BerthManager.rank(restored,third)==1&&second.queueSince==Long.MAX_VALUE,"paused head blocked queue");
        restored.removeBinding(first.vehicle);
        h.assertTrue(BerthManager.request(restored,third,a,14),"cancel did not release berth");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void oldRoutesAndPerLegSettingsRoundTrip(GameTestHelper h){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var legacy=new CompoundTag();legacy.putInt("Schema",4);legacy.putInt("CruiseY",128);
        var rows=new ListTag();for(UUID id:List.of(a,b)){var row=new CompoundTag();row.putUUID("Station",id);row.putInt("Wait",100);rows.add(row);}legacy.put("Stops",rows);
        var old=NavigationRoute.load(legacy);h.assertTrue(!old.stops().getFirst().waypoint()&&!old.stops().getFirst().waitForSignal()&&old.cruiseHeight(0)==128,"Old schedule semantics changed");
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a,100,false,true,100,4.0),new NavigationRoute.Stop(b,0,true,false,180,12.0)));
        h.assertTrue(route.equals(NavigationRoute.load(route.save())),"New route settings lost in codec");
        h.assertTrue(route.cruiseHeight(0)==100&&route.cruiseHeight(1)==180&&route.maxSpeed(0)==4&&route.maxSpeed(1)==12,"Overrides not effective");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void maximumMapSnapshotIsBoundedAndDimensionScoped(GameTestHelper h)throws Exception{
        var data=new NavigationData();String dim="minecraft:overworld";var ids=new ArrayList<UUID>();
        for(int i=0;i<NavigationData.MAX_STATIONS;i++){
            UUID id=UUID.randomUUID();ids.add(id);data.station(new NavigationData.Station(id,dim,new BlockPos(i*20,60,i*20),"站".repeat(48)));
        }
        var stops=new ArrayList<NavigationRoute.Stop>();for(int i=0;i<32;i++)stops.add(new NavigationRoute.Stop(ids.get(i),100));
        for(int i=0;i<NavigationData.MAX_BINDINGS;i++){var b=binding(data,new NavigationRoute(stops),dim);b.vehicleName="艇".repeat(128);}
        var snapshot=MapNetwork.snapshot(data,dim,0);var bytes=new ByteArrayOutputStream();NbtIo.write(snapshot,new DataOutputStream(bytes));
        h.assertTrue(bytes.size()<1024*1024,"Map packet exceeds transport budget: "+bytes.size());
        var decoded=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),NbtAccounter.create(2*1024*1024));
        h.assertTrue(decoded.getList("Vehicles",Tag.TAG_COMPOUND).size()==256,"Map snapshot lost vehicles");
        h.assertTrue(MapNetwork.snapshot(data,"minecraft:the_end",0).getList("Stations",Tag.TAG_COMPOUND).isEmpty(),"Map leaked stations across dimensions");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=20,batch="dispatch")
    public static void mapEdgesAndZoomRespectViewport(GameTestHelper h){
        for(double gui:new double[]{1,2,4,8})for(double zoom:new double[]{.03125,.125,.5,1,2,8,32}){
            var p=new com.vicoleagues.sablehorizon.client.MapProjection(100,200,zoom/gui,gui,640,360);
            h.assertTrue(p.x(100)==320&&p.y(200)==180,"Map camera center shifted");
            double marker=p.size(7,7,32)*gui;
            h.assertTrue(marker>=7&&marker<=32,"Marker size depends on GUI scale or exceeds pixel bounds");
            var top=p.clip(0,10,640,0);var bottom=p.clip(0,350,640,0);
            h.assertTrue(top!=null&&top[0]==0&&top[1]==1&&bottom!=null,"Routes near top or bottom are incorrectly cropped");
            var edge=p.clip(-100,0,800,0);h.assertTrue(edge!=null&&Math.abs(edge[0]-.125)<1e-9&&Math.abs(edge[1]-.925)<1e-9,"Viewport clipping is incorrect");
        }
        var close=new com.vicoleagues.sablehorizon.client.MapProjection(0,0,2,2,640,360);
        var far=new com.vicoleagues.sablehorizon.client.MapProjection(0,0,.25,2,640,360);
        h.assertTrue(close.size(7,7,32)>far.size(7,7,32),"Map markers remain fixed-size when zoom changes");h.succeed();
    }

}
