package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("sablehorizon_modes")
@PrefixGameTestTemplate(false)
public final class ModeTests {
    private static ServerPlayer player(GameTestHelper h,BlockPos pos) {
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"ModeTester"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
        return p;
    }
    private static NavigationMenu edit(ServerPlayer p,int kind,BlockPos pos,String id) {
        var menu=new NavigationMenu(1,p.getInventory(),kind,pos,InteractionHand.MAIN_HAND,null);
        menu.action(p,NavigationMenu.MODE,id,0,0);
        return menu;
    }
    private static void rejects(GameTestHelper h,Runnable action,String part) {
        try { action.run(); }
        catch(IllegalStateException|IllegalArgumentException e) {
            h.assertTrue(e.getMessage().contains(part),"wrong refusal: "+e.getMessage());
            return;
        }
        h.fail("accepted invalid operation: "+part);
    }

    @GameTest(template="empty")
    public static void stationAndRoute(GameTestHelper h) {
        var level=h.getLevel();
        var data=NavigationData.get(level);
        var pos=h.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
        var station=(MachineInfoBlockEntity)level.getBlockEntity(pos);
        station.configureStation(12,270);
        var id=station.station().id();
        var p=player(h,pos);
        p.getAbilities().mayBuild=false;
        edit(p,NavigationMenu.STATION,pos,"airplane");
        h.assertTrue(station.station().settings().mode()==TransportMode.AIRSHIP,"spectator edited station");
        p.getAbilities().mayBuild=true;
        edit(p,NavigationMenu.STATION,pos,"airplane");
        var restored=NavigationData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        h.assertTrue(restored.stations.get(id).settings().mode()==TransportMode.AIRPLANE,"saved station lost mode");
        rejects(h,()->station.configureStation(6,55),"不支持飞艇悬停");
        var other=UUID.randomUUID();
        var dim=level.dimension().location().toString();
        data.station(new NavigationData.Station(other,dim,pos.east(4),"Airship"));
        var stop=new NavigationRoute.Stop(id,10);
        var stops=List.of(new NavigationRoute.Stop(other,10),stop);
        rejects(h,()->ModeRules.routeMode(data,stops),"第 2 站");
        h.assertTrue(ModeRules.routeMode(data,List.of(new NavigationRoute.Stop(other,0,true,false,null,null),stop))
                ==TransportMode.AIRPLANE,"waypoint chose mode");
        var stack=new ItemStack(CockpitContent.SCHEDULE.get());
        NavigationRoute.toItem(stack,new NavigationRoute(List.of(stop),300));
        p.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var item=NavigationRoute.itemId(stack);
        var menu=new NavigationMenu(2,p.getInventory(),NavigationMenu.SCHEDULE,BlockPos.ZERO,InteractionHand.MAIN_HAND,item);
        menu.action(p,NavigationMenu.ADD,other.toString(),0,0);
        h.assertTrue(NavigationRoute.fromItem(stack).stops().size()==1&&menu.display.getString("Error").contains("第 2 站"),"mixed route written");
        menu=new NavigationMenu(3,p.getInventory(),NavigationMenu.SCHEDULE,BlockPos.ZERO,InteractionHand.MAIN_HAND,item);
        menu.action(p,NavigationMenu.ADD,other.toString(),1,0);
        h.assertTrue(NavigationRoute.fromItem(stack).stops().getLast().waypoint(),"waypoint edit rejected");
        if(CompatibilityGate.simurailAvailable) {
            station.changeMode("rail");
            h.assertTrue(station.station().settings().mode()==TransportMode.RAIL,"station rail switch");
        } else rejects(h,()->station.changeMode("rail"),"模拟铁道");
        station.changeMode("airship");
        h.assertTrue(station.station().settings().equals(new StationSettings(12,270)),"dock settings erased");
        var b=new NavigationData.Binding(UUID.randomUUID(),p.getUUID(),item,dim,new NavigationRoute(stops,300));
        b.berth=id;
        data.bindings.put(b.vehicle,b);
        rejects(h,()->station.changeMode("airplane"),"占用");
        b.berth=null;
        rejects(h,()->station.changeMode("airplane"),"关联航线");
        data.removeBinding(b.vehicle);
        data.removeStation(other);
        h.succeed();
    }

    @GameTest(template="empty")
    public static void cockpitAndOptionalRail(GameTestHelper h) {
        var level=h.getLevel();
        var pos=h.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        var be=level.getBlockEntity(pos);
        var control=(CockpitControl)be;
        var p=player(h,pos);
        var visitor=player(h,pos);
        var menu=new NavigationMenu(1,p.getInventory(),NavigationMenu.COCKPIT,pos,InteractionHand.MAIN_HAND,null);
        menu.action(visitor,NavigationMenu.MODE,"airplane",0,0);
        h.assertTrue(control.tuning().airship(),"other player hijacked menu");
        p.getAbilities().mayBuild=false;
        edit(p,NavigationMenu.COCKPIT,pos,"airplane");
        h.assertTrue(control.tuning().airship(),"read-only player edited cockpit");
        p.getAbilities().mayBuild=true;
        edit(p,NavigationMenu.COCKPIT,pos,"airplane");
        var saved=be.saveWithoutMetadata(level.registryAccess());
        h.assertTrue(TransportMode.load(saved)==TransportMode.AIRPLANE,"cockpit write");
        edit(p,NavigationMenu.COCKPIT,pos,"airship");
        be.loadWithComponents(saved,level.registryAccess());
        h.assertTrue(!control.supportsNavigation() && !control.canPilot(p.getUUID()),"cockpit read");
        rejects(h,()->control.requestWrench(new double[3],new double[3]),"不支持飞艇悬停");
        rejects(h,()->TransportMode.selection("unsupported"),"未知");
        if(CompatibilityGate.simurailAvailable){
            edit(p,NavigationMenu.COCKPIT,pos,"rail");
            h.assertTrue(control.tuning().mode()==TransportMode.RAIL,"rail selection");
        } else {
            rejects(h,()->TransportMode.selection("rail"),"模拟铁道");
            TransportMode.RAIL.save(saved);
            be.loadWithComponents(saved,level.registryAccess());
            h.assertTrue(control.tuning().mode()==TransportMode.RAIL&&!control.supportsNavigation(),"missing mod erased rail mode");
        }
        saved.remove(TransportMode.KEY);
        be.loadWithComponents(saved,level.registryAccess());
        h.assertTrue(control.supportsNavigation(),"legacy default");
        SableHorizon.LOG.info("MODE verified {} rail={}",be.getClass().getSimpleName(),CompatibilityGate.simurailAvailable);
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void parkedSwitch(GameTestHelper h) {
        var level=h.getLevel();
        var pos=new BlockPos(9480,170,9416);
        level.setChunkForced(pos.getX()>>4,pos.getZ()>>4,true);
        level.getChunkAt(pos);
        for(int x=-2;x<=2;x++) for(int z=-2;z<=2;z++)
            level.setBlockAndUpdate(pos.offset(x,-1,z),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,pos,List.of(pos),new BoundingBox3i(9480,170,9416,9481,171,9417));
        var be=NavigationService.cockpit(sub);
        var p=player(h,pos);
        h.runAtTickTime(20,()->{
            var box=sub.boundingBox();
            SableHorizon.LOG.info("PARK x={}..{} y={} z={}..{} pad={}",box.minX(),box.maxX(),box.minY(),box.minZ(),box.maxZ(),
                    TerrainPilot.scan(level,box.minX()+.05,box.maxX()-.05,box.minZ()+.05,box.maxZ()-.05,true));
            var menu=edit(p,NavigationMenu.COCKPIT,be.getBlockPos(),"airplane");
            h.assertTrue(((CockpitControl)be).tuning().mode()==TransportMode.AIRPLANE,"parked mode edit: "+menu.display);
            level.setChunkForced(pos.getX()>>4,pos.getZ()>>4,false);
            h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void airborneLock(GameTestHelper h) {
        var level=h.getLevel();
        var pos=new BlockPos(9448,170,9416);
        level.getChunkAt(pos);
        level.setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,pos,List.of(pos),new BoundingBox3i(9448,170,9416,9449,171,9417));
        var be=NavigationService.cockpit(sub);
        var p=player(h,pos);
        var data=NavigationData.get(level);
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var dim=level.dimension().location().toString();
        data.station(new NavigationData.Station(a,dim,pos.east(10),"A",StationSettings.DEFAULT.withMode(TransportMode.AIRPLANE)));
        data.station(new NavigationData.Station(b,dim,pos.east(60),"B",StationSettings.DEFAULT.withMode(TransportMode.AIRPLANE)));
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a,0),new NavigationRoute.Stop(b,0)),200);
        rejects(h,()->NavigationService.bind(level,sub,p.getUUID(),UUID.randomUUID(),route),"不匹配");
        h.assertTrue(!data.bindings.containsKey(sub.getUniqueId()),"failed bind wrote data");
        data.removeStation(a);
        data.removeStation(b);
        var menu=edit(p,NavigationMenu.COCKPIT,be.getBlockPos(),"airplane");
        h.assertTrue(menu.display.getString("Error").contains("停稳")&&((CockpitControl)be).supportsNavigation(),"airborne mode edit: "+menu.display);
        h.succeed();
    }
}
