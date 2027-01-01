package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.cockpit.VehicleStationBlock;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.compat.simurail.RailStop;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon_rail")
@PrefixGameTestTemplate(false)
public final class RailPlatformTests {
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    @GameTest(template="empty")
    public static void railArrivalLimits(GameTestHelper h) {
        var id = UUID.randomUUID();
        var tag = new CompoundTag();
        tag.putUUID("Cab", id);
        for (int sign : new int[]{-1,1}) {
            var gate = new PlatformBerth();
            gate.sample(0, id, 2, "fore", tag, 1.2, 2, 0);
            for (int t=1;t<=20;t++) {
                boolean arrived = gate.sample(t,id,2,"fore",tag,sign*.5,.0499,.0199);
                h.assertTrue(arrived == (t==20), "arrival not exactly at tick 20");
                gate.sample(t,id,2,"fore",tag,sign*.5,.0499,.0199);
                h.assertTrue(gate.stable()==t, "duplicate sample advanced dwell");
            }
            h.assertTrue(!gate.sample(20,UUID.randomUUID(),2,"fore",tag,0,0,0)
                    && gate.raised(20) && gate.owns(id), "a second train stole the stop");
            var evidence = new CompoundTag();
            gate.save(evidence);
            h.assertTrue(gate.sample(21,id,2,"fore",tag,sign*.75,.0999,.0399), "hysteresis");
            h.assertTrue(!gate.sample(22,id,2,"fore",tag,sign*.75001,0,0), "exit distance");
            for (double[] invalid : new double[][]{{.5,.05,0},{.5,0,.02},{.5001,0,0},{Double.NaN,0,0},
                    {0,Double.NaN,0},{0,0,Double.POSITIVE_INFINITY},{0,-1,0}}) {
                gate.load(evidence);
                h.assertTrue(!gate.raised(10) && gate.stable()==0, "stored power");
                for (int t=10;t<32;t++) gate.sample(t,id,2,"fore",tag,invalid[0]*sign,invalid[1],invalid[2]);
                h.assertTrue(gate.stable()==0 && !gate.raised(31), "invalid sample counted");
            }
            for (double[] invalid : new double[][]{{.1,0},{0,.04}}) {
                gate.load(evidence);
                for (int t=100;t<120;t++) gate.sample(t,id,2,"fore",tag,0,0,0);
                h.assertTrue(gate.raised(119) && !gate.sample(120,id,2,"fore",tag,0,invalid[0],invalid[1]), "lost hold limit");
            }
            gate.load(evidence);
            for (int t=0;t<20;t++) gate.sample(t,id,2,"tail",tag,0,0,0);
            h.assertTrue(!gate.raised(19), "saved proof accepted for a different axle");
            gate.clear();
            gate.sample(0,id,2,"fore",tag,3,1,0);
            gate.sample(1,id,2,"fore",tag,2,1,0);
            gate.sample(2,id,2,"tail",tag,3,1,0);
            for (int t=3;t<25;t++) gate.sample(t,id,2,"tail",tag,0,0,0);
            h.assertTrue(gate.stable()==0, "trailing axle replaced a confirmed lead");
            gate.clear();
            for (int t=0;t<30;t++) gate.sample(t,id,2,"fore",tag,Math.min(0,-2+t*.25),0,0);
            h.assertTrue(gate.stable()==0, "reverse arrival");
            gate.clear();
            gate.sample(1,id,2,"fore",tag,1.1,0,0);
            for (int t=2;t<21;t++) gate.sample(t,id,2,"fore",tag,0,0,0);
            gate.sample(22,id,2,"fore",tag,0,0,0);
            h.assertTrue(gate.stable()==0, "missing tick accepted");
        }
        int probes=0;
        for (boolean held:new boolean[]{false,true}) for(int sign:new int[]{-1,1}) for(int axis=0;axis<3;axis++){
            double edge=(held?new double[]{.75,.10,.04}:new double[]{.5,.05,.02})[axis];
            for(double sample:new double[]{Math.nextDown(edge),edge,Math.nextUp(edge),
                    Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}){
                var gate=new PlatformBerth();
                gate.sample(0,id,2,"fore",tag,1.5,1,0);
                int settled=held?20:19;
                for(int t=1;t<=settled;t++)gate.sample(t,id,2,"fore",tag,sign*.20,0,0);
                var readings=new double[]{0,0,0};
                readings[axis]=sample;
                boolean result=gate.sample(settled+1,id,2,"fore",tag,sign*readings[0],readings[1],readings[2]);
                boolean expected=Double.isFinite(sample) && (sample<edge || axis==0 && sample==edge);
                h.assertTrue(result==expected,"edge "+axis+" "+sample+" sign="+sign+" held="+held);
                probes++;
            }
        }
        // The clearance follows position even at low drift speed. A same-tick bad sample revokes it.
        var slow=new PlatformBerth();
        slow.sample(0,id,1,"front",tag,1,1,0);
        for(int t=1;t<=20;t++)slow.sample(t,id,1,"front",tag,0,0,0);
        for(int t=21;t<=320;t++)h.assertTrue(slow.sample(t,id,1,"front",tag,-(t-20)/400.,.05,.008),"slow drift early");
        h.assertTrue(!slow.sample(320,id,1,"front",tag,-.751,.05,.008) && !slow.raised(320),"stale at same tick");
        var platform = new RailPlatform(new BlockPos(-5,-60,16), Direction.NORTH, 7);
        var settings=StationSettings.DEFAULT.withMode(TransportMode.RAIL).withPlatform(platform);
        var encoded=new CompoundTag();
        settings.save(encoded);
        h.assertTrue(StationSettings.load(encoded).equals(settings),"lost station data");
        encoded.getCompound(RailPlatform.KEY).putString("Facing","up");
        var damaged=StationSettings.load(encoded);
        h.assertTrue(damaged.mode()==TransportMode.RAIL && damaged.platform()==null, "invalid mark not isolated");
        SableHorizon.LOG.info("RAIL_EDGES_TEST {} entry and retention boundary cases plus slow drift",probes);
        SableHorizon.LOG.info("RAIL_PLATFORM_TEST limits, duplicate ticks, reverse, identity, reload and dormant settings passed");
        h.succeed();
    }

    private static NavigationMenu edit(FakePlayer p, MachineInfoBlockEntity info, int action, int limit, int revision) {
        var menu=new NavigationMenu(1,p.getInventory(),NavigationMenu.STATION,info.getBlockPos(),HAND,null);
        menu.action(p,action,info.station().id().toString(),limit,revision);
        return menu;
    }

    @GameTest(template="empty", batch="platform_edits")
    public static void stationMarker(GameTestHelper h) {
        if (!ModList.get().isLoaded("simurail")) { h.succeed(); return; }
        var world = h.getLevel();
        var track = new BlockPos(6408,100,7240);
        var state = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        for (int i=-4;i<=4;i++) world.setBlockAndUpdate(track.east(i),state);
        var desk = track.south(4);
        for (var pos : new BlockPos[]{desk,desk.east()})
            world.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
        var station = (MachineInfoBlockEntity)world.getBlockEntity(desk);
        station.changeMode("rail");
        var player = new FakePlayer(world,new GameProfile(UUID.randomUUID(),"StationOperator"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(track.getX()+.5,track.getY()+1,track.getZ()+.5);
        player.setItemInHand(HAND,new ItemStack(CockpitContent.SCHEDULE.get()));
        player.setYRot(-90);
        int revision = station.platformRevision();
        edit(player,station,NavigationMenu.PLATFORM_MARK,8,revision);
        var context = new UseOnContext(player,HAND,new BlockHitResult(track.getCenter(),Direction.UP,track,false));
        var stack = player.getMainHandItem();
        h.assertTrue(stack.getItem().useOn(context).consumesAction(),"no measured point");
        var view = NavigationMenu.snapshot(player,NavigationMenu.STATION,desk,HAND,0,"");
        h.assertTrue(view.getBoolean("Marking") && view.contains("PlatformDraft"), "missing draft");
        var attempted = new UseOnContext(player,HAND,new BlockHitResult(desk.getCenter(),Direction.UP,desk,false));
        stack.getItem().useOn(attempted);
        h.assertTrue(NavigationRoute.fromItem(stack).stops().isEmpty(), "survey polluted schedule");
        edit(player,station,NavigationMenu.PLATFORM_FLIP,9,revision);
        var saved = edit(player,station,NavigationMenu.PLATFORM_SAVE,9,revision);
        h.assertTrue(new RailPlatform(track,Direction.WEST,9).equals(station.platform()),"bad mark " + saved.display);
        edit(player,station,NavigationMenu.PLATFORM_SAVE,4,revision);
        h.assertTrue(station.platform().limit()==9,"stale save");
        var conflict = (MachineInfoBlockEntity)world.getBlockEntity(desk.east());
        conflict.changeMode("rail");
        try {
            conflict.configurePlatform(new RailPlatform(track.east(),Direction.EAST,8));
            h.fail("overlap");
        } catch (IllegalStateException denied) {
            h.assertTrue(denied.getMessage().endsWith("mark_overlap"),"unexpected rejection");
        }
        edit(player,station,NavigationMenu.PLATFORM_MARK,8,station.platformRevision());
        stack.getItem().useOn(context);
        world.removeBlock(track,false);
        edit(player,station,NavigationMenu.PLATFORM_SAVE,8,station.platformRevision());
        h.assertTrue(station.platform().direction()==Direction.WEST,"removed track accepted");
        edit(player,station,NavigationMenu.PLATFORM_CANCEL,0,station.platformRevision());
        world.setBlockAndUpdate(track,state);
        stack.getItem().useOn(attempted);
        h.assertTrue(NavigationRoute.fromItem(stack).stops().size()==1, "station not appended");
        int rev=station.platformRevision();
        player.getAbilities().mayBuild=false;
        edit(player,station,NavigationMenu.PLATFORM_SAVE,5,rev);
        h.assertTrue(station.platformRevision()==rev, "readonly station edit");
        player.getAbilities().mayBuild=true;
        player.setPos(0,0,0);
        edit(player,station,NavigationMenu.PLATFORM_SAVE,5,rev);
        h.assertTrue(station.platformRevision()==rev, "out of reach edit");
        var now=world.getGameTime();
        var train=UUID.randomUUID();
        var tag=new CompoundTag();
        station.berth().sample(now-20,train,1,"lead",tag,2,1,0);
        for (int i=19;i>=0;i--) station.berth().sample(now-i,train,1,"lead",tag,0,0,0);
        station.syncRailSignal();
        h.assertTrue(world.getSignal(desk,Direction.NORTH)==15 && station.flagRaised(),"no power");
        station.clearRailVisit();
        h.assertTrue(world.getSignal(desk,Direction.NORTH)==0 && !station.flagRaised(),"departure");
        VehicleStationBlock.power(world,desk,true);
        h.assertTrue(world.getSignal(desk,Direction.NORTH)==0,"stale powered state");
        station.serverTick();
        h.assertTrue(!world.getBlockState(desk).getValue(VehicleStationBlock.POWERED),"stale power not cleared");
        SableHorizon.LOG.info("RAIL_PLATFORM_TEST schedule mark, flip, stale, unauthorized, overlap, removed track, arrival and departure passed");
        h.succeed();
    }

    @GameTest(template="empty",batch="physical_platform")
    public static void parallelPlatforms(GameTestHelper h) {
        if (!ModList.get().isLoaded("simurail")) { h.succeed(); return; }
        var origin = new BlockPos(6408,100,7144);
        var rig = RailControlFixtures.rig(h,origin);
        var other = RailControlFixtures.rig(h,origin.south(6));
        var train = RailIntegration.hooks.train(rig.car());
        var neighbour = RailIntegration.hooks.train(other.car());
        var east = new RailPlatform(origin.east(10),Direction.EAST,8);
        var west = new RailPlatform(origin.east(10),Direction.WEST,8);
        var ahead = RailStop.measure(train,east);
        var behind = RailStop.measure(train,west);
        var off = RailStop.measure(neighbour,east);
        h.assertTrue(ahead.distance()>5 && ahead.distance()<9 && behind.distance() < -10,
                "wrong signed rail distances " + ahead + " / " + behind);
        h.assertTrue(!ahead.axle().equals(behind.axle()) && Double.isNaN(off.distance()),"reference axle or adjacent line");
        var desk = east.track().south(4);
        h.getLevel().setBlockAndUpdate(desk,CockpitContent.STATION.get().defaultBlockState());
        var info=(MachineInfoBlockEntity)h.getLevel().getBlockEntity(desk);
        info.changeMode("rail");
        info.configurePlatform(east);
        var id=info.station().id();
        var first=RailStop.visit(train,id,0);
        h.assertTrue(first.reserved() && !first.arrived() && !RailStop.visit(neighbour,id,0).reserved(),"parallel grant");
        RailStop.leave(train);
        h.assertTrue(!info.berth().current(h.getLevel().getGameTime()),"leaked grant");
        h.getLevel().removeBlock(east.track(),false);
        h.assertTrue(!RailStop.visit(train,id,0).reserved(),"broken track grant");
        SableHorizon.LOG.info("RAIL_PLATFORM_TEST measured physical leads east={} west={} parallel={} output=0",ahead,behind,off);
        h.succeed();
    }
}
