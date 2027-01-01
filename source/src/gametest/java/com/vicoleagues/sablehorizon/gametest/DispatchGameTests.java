package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.airport.AirlineFlight;
import com.vicoleagues.sablehorizon.airport.Runway;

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
        var runway=new Runway(new BlockPos(0,60,0),new BlockPos(250,60,0));
        var airport=StationSettings.DEFAULT.withMode(TransportMode.AIRPLANE).withRunway(runway);
        for(int i=0;i<NavigationData.MAX_STATIONS;i++){
            UUID id=UUID.randomUUID();ids.add(id);data.station(new NavigationData.Station(id,dim,new BlockPos(i*20,60,i*20),"站".repeat(48),airport));
        }
        var stops=new ArrayList<NavigationRoute.Stop>();for(int i=0;i<32;i++)stops.add(new NavigationRoute.Stop(ids.get(i),100));
        var flight=new CompoundTag();flight.put("Field",runway.save());flight.putString("Phase","STAND");
        for(int i=0;i<NavigationData.MAX_BINDINGS;i++){
            var b=binding(data,new NavigationRoute(stops),dim);b.vehicleName="艇".repeat(128);
            b.airline=AirlineFlight.load(flight);b.status="PLANE_STAND";b.sampleTick=0;b.forward=Direction.EAST;
        }
        var snapshot=MapNetwork.snapshot(data,dim,0);var bytes=new ByteArrayOutputStream();NbtIo.write(snapshot,new DataOutputStream(bytes));
        h.assertTrue(bytes.size()<1024*1024,"Map packet exceeds transport budget: "+bytes.size());
        var decoded=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),NbtAccounter.create(2*1024*1024));
        h.assertTrue(decoded.getList("Vehicles",Tag.TAG_COMPOUND).size()==256,"Map snapshot lost vehicles");
        var foreign=MapNetwork.snapshot(data,"minecraft:the_end",0);
        h.assertTrue(foreign.getList("Stations",Tag.TAG_COMPOUND).isEmpty()&&foreign.getList("Vehicles",Tag.TAG_COMPOUND).isEmpty(),"Map leaked data across dimensions");
        var chart=ClientMapData.compile(decoded);
        var field=chart.stations().getFirst().data();
        var craft=chart.vehicles().getFirst();
        h.assertTrue(field.getInt("Strip")==9&&field.getDouble("Y")==60&&!field.contains("Runway")&&TransportMode.load(field)==TransportMode.AIRPLANE,"Wrong or unbounded airport metadata");
        h.assertTrue(craft.plane()&&craft.data().getDouble("Yaw")==90&&!craft.data().contains("Owner")&&!craft.data().contains("Schedule"),"Wrong heading or private flight metadata");
        h.assertTrue(chart.segments().size()==32&&chart.segments().stream().filter(ClientMapData.Segment::active).count()==1,"Identical routes must be drawn once");
        h.assertTrue(craft.from()==0&&craft.to()==1,"Stand must point to the upcoming departure");
        var one=new ListTag();one.add(craft.data());decoded.put("Vehicles",one);
        var row=craft.data();row.putIntArray("Path",new int[]{0,2});row.remove(TransportMode.KEY);field.remove(TransportMode.KEY);field.remove("Strip");
        row.putString("State","PLANE_CRUISE");row.putInt("Next",0);
        chart=ClientMapData.compile(decoded);
        h.assertTrue(chart.stations().getFirst().airport()&&chart.vehicles().getFirst().plane()&&chart.vehicles().getFirst().to()==0&&chart.segments().size()==2
                &&chart.segments().stream().allMatch(ClientMapData.Segment::paired)&&chart.segments().getLast().from()==1,
                "Legacy cruise packet lost the return lane or reversed its active direction");
        row.putBoolean("Stale",true);row.putIntArray("Path",new int[]{0,3,-1,4});
        chart=ClientMapData.compile(decoded);
        h.assertTrue(chart.stations().get(1).waypoint()&&chart.segments().size()==2
                &&chart.segments().stream().noneMatch(ClientMapData.Segment::active),"Stale position lit a route or linked through a missing station");
        // Max-size airship packets have additional leg metadata. They must also
        // survive the same byte and heap budgets as the airline chart.
        for(var b:data.bindings.values()){b.airline=null;b.status="CRUISING";}
        for(var st:new ArrayList<>(data.stations.values()))
            data.station(new NavigationData.Station(st.id(),dim,st.pos(),st.name()));
        bytes.reset();
        NbtIo.write(MapNetwork.snapshot(data,dim,0),new DataOutputStream(bytes));
        h.assertTrue(bytes.size()<1024*1024,"Airship chart too large: "+bytes.size());
        var airships=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),NbtAccounter.create(2*1024*1024));
        h.assertTrue(ClientMapData.compile(airships).vehicles().size()==256,"Airship routes lost in transit");
        airshipLegs(h);
        h.succeed();
    }

    private static void airshipLegs(GameTestHelper h){
        var data=new NavigationData();String dim="minecraft:overworld";
        UUID a=UUID.randomUUID(),via=UUID.randomUUID(),b=UUID.randomUUID();
        data.station(new NavigationData.Station(a,dim,new BlockPos(0,60,0),"A",new StationSettings(8,180)));
        data.station(new NavigationData.Station(via,dim,new BlockPos(80,60,0),"V"));
        data.station(new NavigationData.Station(b,dim,new BlockPos(80,60,80),"B",new StationSettings(8,90)));
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a,80,false,true,92,4.0),
            new NavigationRoute.Stop(via,0,true,false,105,7.0),new NavigationRoute.Stop(b,100,false,false,126,10.0)));
        var ship=binding(data,route,dim);
        ship.flight=leg("HOLDING",new Vector3d());ship.sampleTick=42;ship.forward=Direction.NORTH;
        java.util.function.Supplier<ClientMapData.Chart> snapshot=()->ClientMapData.compile(MapNetwork.snapshot(data,dim,42));
        for(String state:List.of("AT_STATION","WAITING_SIGNAL")){
            ship.status=state;
            var chart=snapshot.get();var v=chart.vehicles().getFirst();
            h.assertTrue(v.active()&&v.moored()&&v.from()==0&&v.to()==1&&v.via()&&v.dock()==2
                    &&v.passes(1)&&v.visits(2)&&chart.segments().stream().allMatch(v::uses),"Wrong departure via waypoint");
            h.assertTrue(v.data().getInt("CruiseY")==92&&v.data().getInt("LegY")==105&&v.data().getDouble("LegLimit")==7.0,
                    "Outgoing preview reused the incoming leg or changed v7 fields");
            h.assertTrue(chart.stations().get(0).data().getInt("DockBearing")==0&&chart.stations().get(2).data().getInt("DockBearing")==270,
                    "Minecraft yaw was not converted to chart north");
        }
        ship.status="APPROACHING";
        h.assertTrue(snapshot.get().vehicles().getFirst().to()==0,"A drifting hull must regain its dock first");
        ship.flight.restart();ship.next=1;ship.status="CLIMBING";
        h.assertTrue(snapshot.get().vehicles().getFirst().to()==1,"Leaving the station advanced twice");
        ship.next=2;ship.status="WAITING_BERTH";ship.queueSince=12;
        var waiting=snapshot.get().vehicles().getFirst();
        h.assertTrue(waiting.to()==2&&waiting.dock()==2&&!waiting.moored()&&waiting.data().getInt("Queue")==1,
                "Berth queue changed the destination or was hidden");
        ship.status="UNLOADED";
        h.assertTrue(snapshot.get().segments().stream().noneMatch(ClientMapData.Segment::active),"Unloaded hull retained an active leg");
        ship.status="CRUISING";ship.next=1;ship.queueSince=Long.MAX_VALUE;
        data.station(new NavigationData.Station(b,"minecraft:the_end",new BlockPos(80,60,80),"B"));
        var broken=snapshot.get();
        h.assertTrue(broken.vehicles().getFirst().dock()==-1&&broken.segments().size()==1,"Dock lookup jumped across dimensions");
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
        var mask=com.vicoleagues.sablehorizon.client.MapProjection.clip(-5,50,100,0,75,72);
        h.assertTrue(mask!=null&&mask[0]==.05&&mask[1]==.8,"Route occlusion mask is not aligned with the widget");
        var close=new com.vicoleagues.sablehorizon.client.MapProjection(0,0,2,2,640,360);
        var far=new com.vicoleagues.sablehorizon.client.MapProjection(0,0,.25,2,640,360);
        h.assertTrue(close.size(7,7,32)>far.size(7,7,32),"Map markers remain fixed-size when zoom changes");h.succeed();
    }

}
