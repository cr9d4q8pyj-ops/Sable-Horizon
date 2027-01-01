package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.CockpitTelemetry;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute.Stop;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.vicoleagues.sablehorizon.navigation.NavigationMenu.*;

@GameTestHolder("sablehorizon_cockpit")
@PrefixGameTestTemplate(false)
public final class CockpitFlightTests {
    private static final InteractionHand HAND=InteractionHand.MAIN_HAND;
    private static final String GAINS="1,2,3,4,5,6,7,8";
    private static ServerPlayer player(GameTestHelper h,BlockPos pos) {
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"FlightEditor"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
        return p;
    }
    private static BlockPos approach(ServerPlayer p,ServerSubLevel ship) {
        var cab=NavigationService.cockpit(ship);
        var at=NavigationService.cockpitPosition(ship,cab);
        p.setPos(at.x,at.y,at.z);
        return cab.getBlockPos();
    }
    private static CompoundTag click(ServerPlayer p,BlockPos cab,int action,String text,int value,int row) {
        int kind=cab==null?SCHEDULE:COCKPIT;
        var menu=new NavigationMenu(1,p.getInventory(),kind,cab==null?BlockPos.ZERO:cab,HAND,
                cab==null?NavigationRoute.itemId(p.getMainHandItem()):null);
        menu.action(p,action,text,value,row);
        return menu.display;
    }
    private static void rejected(GameTestHelper h,CompoundTag result) {
        h.assertTrue(!result.getString("Error").isEmpty(),"invalid edit was accepted: "+result);
    }
    private static void bindBook(GameTestHelper h,ServerPlayer p,ServerSubLevel sub,ItemStack book) {
        var pos=approach(p,sub);
        p.setItemInHand(HAND,book);
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        h.assertTrue(book.useOn(new UseOnContext(p,HAND,hit)).consumesAction(),"schedule item could not bind");
        var binding=NavigationData.get(h.getLevel()).bindings.get(sub.getUniqueId());
        h.assertTrue(binding!=null && binding.schedule.equals(NavigationRoute.itemId(book)),"wrong schedule identity");
    }

    @GameTest(batch="cockpit_profile",template="empty")
    public static void synchronizedWorkingLights(GameTestHelper h) {
        var tag=new CompoundTag();
        h.assertTrue(!CockpitTelemetry.read(tag).working(),"missing display lit the cockpit");
        for(var state:new String[]{"WAITING","NO_ENABLED_ENGINES","CONTROL_ERROR","CONTROLLED","HOLDING"}){
            for(int active:new int[]{0,1,2}){
                new CockpitTelemetry(state,2,active,0,0,false).write(tag);
                boolean on=active>0 && ("CONTROLLED".equals(state) || "HOLDING".equals(state));
                h.assertTrue(CockpitTelemetry.read(tag).working()==on,"cockpit working state "+state+"/"+active);
            }
        }
        com.vicoleagues.sablehorizon.SableHorizon.LOG.info("CAB LIGHTS synchronized idle, thrust, hold, fault and disconnected");
        h.succeed();
    }
    @GameTest(batch="cockpit_profile",template="empty")
    public static void unboundSettingsAndModeIsolation(GameTestHelper h) {
        var level=h.getLevel();
        var pos=h.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        var be=level.getBlockEntity(pos);
        var p=player(h,pos);
        var out=click(p,pos,FLIGHT_SETTINGS,"11.5,4",154,0);
        h.assertTrue(out.getDouble("MaxSpeed")==11.5 && out.getInt("CruiseY")==154
                && out.getDouble("MaxAcceleration")==4 && out.getList("Route",Tag.TAG_COMPOUND).isEmpty(),"unbound edit: "+out);
        click(p,pos,PID_SETTINGS,GAINS,0,0);
        p.getAbilities().mayBuild=false;
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"23,6",185,0));
        p.getAbilities().mayBuild=true;
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"NaN,6",185,0));
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"23,33",185,0));
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"23,6",Integer.MIN_VALUE,0));
        rejected(h,click(p,pos,STOP_SETTINGS,",,"+UUID.randomUUID(),0,0));
        out=click(p,pos,FLIGHT_SETTINGS,"MAX,4",154,0);
        h.assertTrue(out.getDouble("MaxSpeed")==FlightLimits.UNLIMITED,"airship unlimited request lost");
        out=click(p,pos,FLIGHT_SETTINGS,"141.5,4",154,0);
        h.assertTrue(out.getDouble("MaxSpeed")==141.5,"airship hidden cap");
        out=click(p,pos,FLIGHT_SETTINGS,"11.5,4",154,0);
        out=click(p,pos,MODE,"airplane",0,0);
        h.assertTrue(out.getBoolean("AutoCruiseY") && out.getDouble("MaxSpeed")==16,"airplane inherited airship");
        rejected(h,click(p,pos,PID_SETTINGS,GAINS,0,0));
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"18,2",201,0));
        out=click(p,pos,FLIGHT_SETTINGS,"85.6,",201,0);
        h.assertTrue(out.getDouble("MaxSpeed")==85.6,"hidden cap on aircraft");
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"-1,",201,0));
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"10000,",201,0));
        ((CockpitControl)be).tuning().remember(new NavigationRoute(List.of(),128,100,5),false);
        out=click(p,pos,FLIGHT_SETTINGS,"100,",201,0);
        h.assertTrue(out.getDouble("MaxSpeed")==100 && out.getInt("CruiseY")==201,"blocked a legacy height-only edit");
        out=click(p,pos,FLIGHT_SETTINGS,"MAX,",201,0);
        h.assertTrue(out.getDouble("MaxSpeed")==FlightLimits.UNLIMITED,"aircraft unlimited request lost");
        out=click(p,pos,FLIGHT_SETTINGS,"19,",Integer.MIN_VALUE,0);
        h.assertTrue(out.getBoolean("AutoCruiseY") && out.getDouble("MaxSpeed")==19,"automatic height edit: "+out);
        var saved=be.saveWithoutMetadata(level.registryAccess());
        click(p,pos,MODE,"airship",0,0);
        be.loadWithComponents(saved,level.registryAccess());
        var tuning=((CockpitControl)be).tuning();
        h.assertTrue(tuning.airplane() && tuning.automaticHeight() && tuning.settings().maxSpeed()==19,"lost airplane profile");
        out=click(p,pos,MODE,"airship",0,0);
        h.assertTrue(out.getDouble("MaxSpeed")==11.5 && out.getDouble("MaxAcceleration")==4 && out.getInt("CruiseY")==154
                && out.getString("PidSource").equals("cockpit")
                && NavigationPidSettings.load(out.getCompound("Pid")).equals(NavigationPidSettings.parse(GAINS)),"lost airship profile");
        h.succeed();
    }

    @GameTest(batch="cockpit_profile",template="empty")
    public static void legacySnapshotRebindAndEditing(GameTestHelper h) {
        var level=h.getLevel();
        var data=NavigationData.get(level);
        var start=new BlockPos(9460,150,9750);
        level.getChunkAt(start);
        level.setBlockAndUpdate(start,CockpitContent.CAB.get().defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,start,List.of(start),new BoundingBox3i(9460,150,9750,9461,151,9751));
        var p=player(h,start);
        var pos=approach(p,sub);
        var dim=level.dimension().location().toString();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        data.station(new NavigationData.Station(a,dim,start.east(10),"A"));
        data.station(new NavigationData.Station(b,dim,start.east(90),"B"));
        var old=new NavigationRoute(List.of(new Stop(a,60),new Stop(b,60,false,false,192,7.5),
                new Stop(a,0,true,false,193,9.5)),181,12,4,NavigationPidSettings.parse(GAINS));
        var snapshot=new NavigationData.Binding(sub.getUniqueId(),p.getUUID(),UUID.randomUUID(),dim,old);
        snapshot.paused=true;
        data.bindings.put(snapshot.vehicle,snapshot);
        var saved=data.save(new CompoundTag(),level.registryAccess());
        data.bindings.put(snapshot.vehicle,NavigationData.load(saved,level.registryAccess()).bindings.get(snapshot.vehicle));
        // Rebind before a tick has had a chance to import the old snapshot.
        var incoming=new NavigationRoute(List.of(new Stop(b,40,false,true,200,6.0),new Stop(a,40),
                new Stop(a,0,true,false,null,null)),202,25,3);
        var legacy=oldBook(incoming);
        p.setItemInHand(HAND,legacy);
        rejected(h,click(p,null,FLIGHT_SETTINGS,"66,5",250,0));
        rejected(h,click(p,null,PID_SETTINGS,GAINS,0,0));
        rejected(h,click(p,null,CRUISE_HEIGHT,"",251,0));
        rejected(h,click(p,null,STOP_SETTINGS,"false,true,190,10",3,0));
        click(p,null,STOP_SETTINGS,"false,true",3,0);
        h.assertTrue(NavigationRoute.fromItem(legacy).equals(incoming.withStops(List.of(incoming.stops().get(0).withWait(60),
                incoming.stops().get(1),incoming.stops().get(2)))),"legacy timetable changed flight parameters");
        bindBook(h,p,sub,legacy);
        var binding=data.bindings.get(snapshot.vehicle);
        var flight=binding.route;
        h.assertTrue(flight.cruiseHeight()==181 && flight.maxSpeed()==12 && flight.maxAcceleration()==4
                && flight.pid().equals(old.pid()) && flight.cruiseHeight(0)==192 && flight.maxSpeed(0)==7.5
                && flight.maxSpeed(1)==12 && flight.maxSpeed(2)==9.5 && flight.stops().get(0).waitForSignal()
                && flight.stops().get(0).waitTicks()==60,"legacy settings replaced or swapped after rebind");
        var out=NavigationMenu.snapshot(p,COCKPIT,pos,HAND,0,"");
        int rev=out.getInt("RouteRevision");
        h.assertTrue(out.getInt("NextCruiseY")==192 && out.getInt("CruiseY")==181,"wrong effective height");
        var other=player(h,start);
        approach(other,sub);
        var denied=click(other,pos,FLIGHT_SETTINGS,"20,3",222,0);
        rejected(h,denied);
        h.assertTrue(!denied.getBoolean("Editable") && denied.getList("Route",Tag.TAG_COMPOUND).size()==3,"owner guard hid route");
        rejected(h,click(p,pos,STOP_SETTINGS,"190,10,"+a,rev,0));
        rejected(h,click(p,pos,STOP_SETTINGS,"100,10,"+b,rev,0));
        rejected(h,click(p,pos,STOP_SETTINGS,"190,Infinity,"+b,rev,0));
        rejected(h,click(p,pos,FLIGHT_SETTINGS,"20,3",90,0));
        h.assertTrue(binding.route.equals(flight),"a rejected edit changed the route");
        out=click(p,pos,STOP_SETTINGS,"210,13,"+b,rev,0);
        h.assertTrue(binding.route.maxSpeed(0)==13 && binding.route.cruiseHeight(0)==210
                && binding.route.stops().get(0).waitForSignal(),"segment edit changed station settings: "+out);
        var book=new ItemStack(CockpitContent.SCHEDULE.get());
        NavigationRoute.toItem(book,binding.route);
        var payload=book.get(DataComponents.CUSTOM_DATA).copyTag().getCompound("HorizonRoute");
        var entry=payload.getList("Stops",Tag.TAG_COMPOUND).getCompound(0);
        h.assertTrue(!payload.contains("CruiseY") && !payload.contains("Pid") && !payload.contains("MaxSpeed")
                && !payload.contains("MaxAcceleration") && !entry.contains("Speed") && !entry.contains("Height"),"book contains flight settings");
        bindBook(h,p,sub,book);
        binding=data.bindings.get(snapshot.vehicle);
        rejected(h,click(p,pos,STOP_SETTINGS,"220,18,"+b,out.getInt("RouteRevision"),0));
        h.assertTrue(binding.route.maxSpeed(0)==13 && binding.route.cruiseHeight(0)==210,"stale packet changed rebound row");
        out=click(p,pos,FLIGHT_SETTINGS,"14,6",195,0);
        out=click(p,pos,STOP_SETTINGS,",,"+b,out.getInt("RouteRevision"),0);
        h.assertTrue(binding.route.maxSpeed(0)==14 && binding.route.cruiseHeight(0)==195 && binding.route.maxAcceleration()==6
                && binding.route.maxSpeed(2)==9.5 && out.getInt("NextCruiseY")==195,"inheritance failed: "+out);
        var reloaded=NavigationData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        h.assertTrue(reloaded.bindings.get(snapshot.vehicle).route.equals(binding.route),"effective route lost at reload");
        var be=NavigationService.cockpit(sub);
        var restored=(CockpitControl)BlockEntity.loadStatic(pos,be.getBlockState(),
                be.saveWithFullMetadata(level.registryAccess()),level.registryAccess());
        h.assertTrue(restored!=null && restored.tuning().resolve(incoming,0).maxSpeed(2)==9.5
                && restored.tuning().settings().pid().equals(old.pid()),"cockpit lost migrated settings");
        NavigationService.unbind(level,snapshot.vehicle);
        data.removeStation(a);
        data.removeStation(b);
        h.succeed();
    }

    private static ItemStack oldBook(NavigationRoute route) {
        var tag=new CompoundTag();
        tag.put("HorizonRoute",route.save());
        tag.putUUID("HorizonSchedule",UUID.randomUUID());
        var stack=new ItemStack(CockpitContent.SCHEDULE.get());
        stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
        return stack;
    }

    @GameTest(batch="cockpit_profile",template="empty")
    public static void untouchedAndCustomizedLegacyBooks(GameTestHelper h) {
        var data=NavigationData.get(h.getLevel());
        var dim=h.getLevel().dimension().location().toString();
        var pos=new BlockPos(25000,170,18600);
        var airport=StationSettings.DEFAULT.withMode(TransportMode.AIRPLANE);
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var runway=new com.vicoleagues.sablehorizon.airport.Runway(pos,pos.north(240));
        var far=new com.vicoleagues.sablehorizon.airport.Runway(pos.east(550),pos.east(550).north(240));
        data.station(new NavigationData.Station(a,dim,pos,"A",airport.withRunway(runway)));
        data.station(new NavigationData.Station(b,dim,pos.east(550),"B",airport.withRunway(far)));
        var p=player(h,h.absolutePos(new BlockPos(1,2,1)));
        for(boolean custom:new boolean[]{false,true}) {
            var original=custom?NavigationRoute.EMPTY.withFlightSettings(225,23,6):NavigationRoute.EMPTY;
            var book=oldBook(original);
            var id=NavigationRoute.itemId(book);
            p.setItemInHand(HAND,book);
            click(p,null,ADD,a.toString(),0,0);
            click(p,null,ADD,b.toString(),0,0);
            var route=NavigationRoute.fromItem(book,data);
            h.assertTrue(id.equals(NavigationRoute.itemId(book)) && data.valid(dim,route)
                    && route.cruiseHeight()==(custom?225:runway.floor()+34) && route.maxSpeed()==(custom?23:16),
                    "wrong old book defaults, custom="+custom+": "+route);
        }
        data.removeStation(a);
        data.removeStation(b);
        h.succeed();
    }

    @GameTest(batch="cockpit_profile",template="empty",timeoutTicks=100)
    public static void automaticRunwayHeightAndLivePlane(GameTestHelper h) {
        var r=new AirportTests.Rig(h,new BlockPos(22600,170,18900));
        var book=new ItemStack(CockpitContent.SCHEDULE.get());
        NavigationRoute.toItem(book,new NavigationRoute(List.of(new Stop(r.from.id(),60),new Stop(r.to.id(),60))));
        var p=player(h,r.from.pos());
        int y=Math.max(r.a.floor(),r.b.floor())+34;
        h.runAtTickTime(25,()->{
            var pos=approach(p,r.sub);
            bindBook(h,p,r.sub,book);
            var binding=NavigationData.get(r.l).bindings.get(r.sub.getUniqueId());
            var before=binding.airline;
            var out=NavigationMenu.snapshot(p,COCKPIT,pos,HAND,0,"");
            h.assertTrue(before!=null && binding.route.cruiseHeight()==y && binding.route.maxSpeed()==16
                    && out.getBoolean("AutoCruiseY"),"book height overrode runway calculation: "+out);
            rejected(h,click(p,pos,FLIGHT_SETTINGS,"21,",y-10,0));
            out=click(p,pos,FLIGHT_SETTINGS,"21,",y+18,0);
            h.assertTrue(!out.getBoolean("AutoCruiseY") && binding.route.cruiseHeight()==y+18
                    && binding.route.maxSpeed()==21 && binding.airline==before,"live edit restarted flight");
            out=click(p,pos,STOP_SETTINGS,(y+22)+",MAX,"+r.to.id(),out.getInt("RouteRevision"),1);
            h.assertTrue(binding.route.maxSpeed(1)==FlightLimits.UNLIMITED && binding.route.maxSpeed()==21
                    && NavigationRoute.load(binding.route.save()).equals(binding.route),"MAX override did not survive reload");
            out=click(p,pos,STOP_SETTINGS,(y+22)+",24,"+r.to.id(),out.getInt("RouteRevision"),1);
            h.assertTrue(binding.route.maxSpeed(1)==24 && binding.route.cruiseHeight(1)==y+22,"plane segment edit: "+out);
            out=click(p,pos,FLIGHT_SETTINGS,"17,",Integer.MIN_VALUE,0);
            h.assertTrue(out.getBoolean("AutoCruiseY") && binding.route.cruiseHeight()==y && binding.route.maxSpeed(1)==24,
                    "restoring runway height erased segment");
            r.close(h);
        });
    }
}
