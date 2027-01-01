package com.vicoleagues.sablehorizon.gametest;

import com.crystaelix.simurail.content.SimurailBlocks;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;
import com.simibubi.create.content.trains.track.TrackShape;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

final class RailControlFixtures {
    record Rig(ServerSubLevel car, BlockEntity cab, PhysicsBogeyBlockEntity a, PhysicsBogeyBlockEntity b) {
        RailControl drive() { return ((CockpitControl)cab).tuning().rail(); }
        BlockPos c() { return cab.getBlockPos(); }
        BlockPos first() { return a.getBlockPos(); }
        BlockPos last() { return b.getBlockPos(); }
        boolean marked(boolean left, boolean right) {
            return drive().selected(a) == left && drive().selected(b) == right;
        }
    }

    static Rig rig(GameTestHelper h, BlockPos rail) {
        var level = h.getLevel();
        var track = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE,TrackShape.XO);
        for (int x=-22;x<=22;x++) level.setBlock(rail.offset(x,0,0),track,Block.UPDATE_CLIENTS);
        TrackPropagator.onRailAdded(level,rail,track);
        var p=rail.above();
        var axle=SimurailBlocks.PHYSICS_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
        level.setBlockAndUpdate(p.west(2),axle);
        level.setBlockAndUpdate(p.east(2),axle);
        level.setBlockAndUpdate(p.above(),CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.WEST));
        var car=SubLevelAssemblyHelper.assembleBlocks(level,p.west(2),List.of(p.west(2),p.east(2),p.above()),
                new BoundingBox3i(p.getX()-2,p.getY(),p.getZ(),p.getX()+3,p.getY()+2,p.getZ()+1));
        car.setName("Pine Test");
        var center=car.getPlot().getCenterBlock();
        var cab=level.getBlockEntity(center.east(2).above());
        ((CockpitControl)cab).tuning().mode(TransportMode.RAIL);
        var a=(PhysicsBogeyBlockEntity) level.getBlockEntity(center);
        var b=(PhysicsBogeyBlockEntity) level.getBlockEntity(center.east(4));
        for (var wheel:List.of(a,b)) {
            wheel.init();
            // Initialize actual contacts before the first tick, as in the original retention fixtures.
            try {
                var update=wheel.getAxle(true).getClass().getDeclaredMethod("updateTrack",ServerSubLevel.class,double.class);
                update.setAccessible(true);
                update.invoke(wheel.getAxle(true),car,.1);
                update.invoke(wheel.getAxle(false),car,.1);
            } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
            h.assertTrue(wheel.getAxle(true).hasTrack() && wheel.getAxle(false).hasTrack(),"no physical contacts");
        }
        return new Rig(car,cab,a,b);
    }

    private static ServerPlayer operator(GameTestHelper h, BlockPos pos) {
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"PineRail"));
        p.setGameMode(GameType.SURVIVAL);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(CockpitContent.LINKER.get()));
        p.setPos(pos.getX()+.5,pos.getY()+2,pos.getZ()+.5);
        return p;
    }
    private static CompoundTag draft(ServerPlayer p) { return EngineLinker.preview(p.getMainHandItem()); }
    private static int marks(ServerPlayer p) { return draft(p).getLongArray("Marks").length; }
    private static void click(ServerPlayer p, BlockPos pos, boolean shift) {
        p.setShiftKeyDown(shift);
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        var event=new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,pos,hit);
        NeoForge.EVENT_BUS.post(event);
        if(!event.isCanceled())throw new AssertionError("uncaught rail interaction");
    }
    private static void air(ServerPlayer p, boolean shift) {
        p.setShiftKeyDown(shift);
        p.getMainHandItem().use(p.level(),p,InteractionHand.MAIN_HAND);
    }
    private static void reject(GameTestHelper h, Runnable task, String reason) {
        try { task.run(); }
        catch (IllegalStateException expected) {
            h.assertTrue(expected.getMessage().endsWith("."+reason),"expected "+reason+" got "+expected.getMessage());
            return;
        }
        h.fail("missed "+reason);
    }

    static void linker(GameTestHelper h) {
        var rail=new BlockPos(6408,100,6200);
        var r=rig(h,rail);
        var next=rig(h,rail.south(5));
        var p=operator(h,rail);
        click(p,r.first(),false);
        h.assertTrue(marks(p)==1 && draft(p).getBoolean("Rail") && !r.drive().bound(),"single/preview");
        click(p,r.first(),false);
        h.assertTrue(marks(p)==0,"toggle");
        click(p,r.first(),true);
        click(p,r.c(),false);
        h.assertTrue(!r.drive().bound() && draft(p).contains("Corner"),"incomplete box");
        click(p,r.last(),true);
        h.assertTrue(marks(p)==2,"inclusive box");
        air(p,true);
        h.assertTrue(marks(p)==0 && !draft(p).hasUUID("Token"),"cancel");
        click(p,r.c(),true);
        h.assertTrue(marks(p)==2,"all selected neighbor");
        click(p,next.c(),false);
        h.assertTrue(marks(p)==2 && !r.drive().bound() && !next.drive().bound(),"crossed to identically named train");
        click(p,r.last(),false);
        // The server holds a one-wheel draft even if the item claims the other wheel too.
        CustomData.update(DataComponents.CUSTOM_DATA,p.getMainHandItem(),tag ->
                tag.getCompound("sablehorizon:linker").putLongArray("Marks",new long[]{r.last().asLong(),next.first().asLong()}));
        click(p,r.c(),false);
        h.assertTrue(r.marked(true,false) && !next.drive().bound() && marks(p)==0,"only or spoofed preview");
        air(p,false);
        click(p,r.last(),false);
        click(p,r.c(),false);
        h.assertTrue(r.marked(true,true),"add");
        air(p,false);
        click(p,r.first(),false);
        click(p,r.c(),false);
        h.assertTrue(r.marked(false,true) && !r.a.getPersistentData().hasUUID(RailClutch.LINK),"remove");
        click(p,r.c(),true);
        click(p,r.c(),false);
        h.assertTrue(!r.drive().bound() && r.marked(false,false) && !r.b.getPersistentData().hasUUID(RailClutch.LINK),"clear group");
        air(p,false);
        click(p,r.c(),true);
        var state=h.getLevel().getBlockState(r.last());
        h.getLevel().removeBlock(r.last(),false);
        h.getLevel().setBlockAndUpdate(r.last(),state);
        click(p,r.c(),false);
        h.assertTrue(!r.drive().bound() && marks(p)==2,"replacement adopted an old draft");
        SableHorizon.LOG.info("RAIL_DESK_TEST single toggle box clear only add remove parallel spoof and stale passed");
        h.succeed();
    }

    static void handover(GameTestHelper h) {
        var rail=new BlockPos(6408,100,6512);
        var r=rig(h,rail);var p=operator(h,rail);var other=operator(h,rail);
        var d=r.drive();
        var train=RailIntegration.hooks.train(r.car);
        d.apply(p,train,Set.of(r.first(),r.last()),true);
        var tag=new CompoundTag();d.save(tag);
        var service=new CompoundTag();
        service.putUUID("Revision",UUID.randomUUID());
        var row=new NavigationRoute.Stop(UUID.randomUUID(),580).save();
        row.putString("Leg","test");
        var tape=new CompoundTag();tape.putInt("Version",1);tape.put("Moves",new net.minecraft.nbt.ListTag());
        row.put("Tape",tape);
        var stops=new net.minecraft.nbt.ListTag();stops.add(row);service.put("Stops",stops);
        tag.getCompound("HorizonRail").put("Service",service);d.load(tag);
        d.apply(p,train,Set.of(r.last()),false);
        var saved=new CompoundTag();d.save(saved);
        var after=saved.getCompound("HorizonRail").getCompound("Service");
        h.assertTrue(RailSchedule.rows(after).equals(stops) && !after.getUUID("Revision").equals(service.getUUID("Revision")),"traction erased recording");
        var pos=r.c().east();
        h.getLevel().setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.EAST));
        var cab=h.getLevel().getBlockEntity(pos);
        var control=(CockpitControl)cab;control.tuning().mode(TransportMode.RAIL);
        var next=control.tuning().rail();
        var view=new CompoundTag();next.describe(p,cab,view);
        var token=view.getString("LayoutId");
        h.assertTrue(view.getInt("RailCabs")==2 && view.getString("RailIssue").endsWith("standby") && !token.isEmpty(),"inactive cab "+view);
        reject(h,()->next.configure(other,cab,token,1,0),"owner");
        reject(h,()->next.configure(p,cab,"stale",1,0),"stale");
        h.assertTrue(RailIntegration.hooks.train(r.car).cab()==r.cab,"unauthorized handover");
        next.configure(p,cab,token,1,0);
        h.assertTrue(!d.bound() && next.selected(r.b) && !next.selected(r.a)
                && RailIntegration.hooks.train(r.car).cab()==cab,"split brain");
        reject(h,()->next.configure(p,cab,token,1,0),"stale");
        var check=new CompoundTag();next.save(check);
        h.assertTrue(RailSchedule.rows(check.getCompound("HorizonRail").getCompound("Service")).equals(stops),"lost schedule on transfer");
        reject(h,()->d.drive(p,r.cab,1),"standby");
        var pane=NavigationMenu.snapshot(p,NavigationMenu.RADAR,BlockPos.ZERO,InteractionHand.MAIN_HAND,0,"");
        boolean found=false;
        for(int page=0;page<Math.max(1,(pane.getInt("Total")+5)/6);page++){
            var radar=NavigationMenu.snapshot(p,NavigationMenu.RADAR,BlockPos.ZERO,InteractionHand.MAIN_HAND,page,"");
            for(var item:radar.getList("Rows",10)){
                var itemData=(CompoundTag)item;
                if(!itemData.getString("Vehicle").equals(r.car.getUniqueId().toString()))continue;
                h.assertTrue(!found && TransportMode.load(itemData)==TransportMode.RAIL && !itemData.contains("RecallCost")
                    && itemData.getInt("Cabs")==2 && itemData.getInt("Selected")==1,"bad radar report "+itemData);
                found=true;
            }
        }
        h.assertTrue(found && RailIntegration.hooks.railway(r.car),"no consist");
        var map=new CompoundTag();MapNetwork.addTrains(h.getLevel(),map);
        h.assertTrue(ClientMapData.compile(map).trains().stream().anyMatch(t->t.data().getString("Vehicle").equals(r.car.getUniqueId().toString())),"no train on Xaero");
        var joined=RailIntegration.hooks.train(r.car);
        next.apply(p,joined,Set.of(),true);
        var detached=new CompoundTag();next.save(detached);
        h.assertTrue(!next.bound() && !detached.contains("HorizonRail") &&
                detached.getCompound("HorizonRailDraft").contains("Service"),"detached cab can drive or lost service");
        next.load(detached);
        h.assertTrue(!next.editable(other) && RailIntegration.hooks.train(r.car).cab()==cab,"dormant cab lost authority");
        reject(h,()->next.apply(other,joined,Set.of(r.first()),true),"owner");
        next.apply(p,joined,Set.of(r.first()),true);
        var linked=new CompoundTag();next.save(linked);
        h.assertTrue(!linked.contains("HorizonRailDraft") &&
             RailSchedule.rows(linked.getCompound("HorizonRail").getCompound("Service")).equals(stops),"relink lost saved route");
        SableHorizon.LOG.info("RAIL_HANDOVER_TEST one driver, recorded leg retained after relinking and transfer, stale and unauthorized rejected");
        h.succeed();
    }

    static void interlocks(GameTestHelper h) {
        var rail=new BlockPos(6408,100,6328);
        var r=rig(h,rail);
        var p=operator(h,rail);
        var other=operator(h,rail);
        var d=r.drive();
        var train=RailIntegration.hooks.train(r.car);
        var both=Set.of(r.first(),r.last());
        p.getAbilities().mayBuild=false;
        click(p,r.c(),true);
        h.assertTrue(marks(p)==0,"read-only selection");
        reject(h,()->d.apply(p,train,both,true),"owner");
        p.getAbilities().mayBuild=true;
        p.setPos(0,100,0);
        reject(h,()->d.apply(p,train,both,true),"owner");
        p.setPos(rail.getX()+.5,102,rail.getZ()+.5);
        r.b.getOptions().enabled=false;
        reject(h,()->d.apply(p,train,both,true),"disabled");
        h.assertTrue(!d.bound() && !r.a.getPersistentData().hasUUID(RailClutch.LINK),"partial commit");
        r.b.getOptions().enabled=true;
        d.apply(p,train,both,true);
        reject(h,()->d.apply(other,train,Set.of(),false),"owner");
        reject(h,()->d.drive(other,r.cab,1),"owner");
        reject(h,()->d.drive(p,r.cab,4),"input");
        reject(h,()->d.drive(p,r.cab,1),"power");
        var view=new CompoundTag();
        d.describe(p,r.cab,view);
        h.assertTrue(view.getInt("RailAxles")==4 && view.getInt("RailPowered")==0
                && view.getString("RailIssue").endsWith(".power") && !view.getBoolean("RailReady"),"unpowered telemetry "+view);
        var menu=new NavigationMenu(1,p.getInventory(),NavigationMenu.COCKPIT,r.c(),InteractionHand.MAIN_HAND,null);
        menu.action(p,NavigationMenu.MODE,"airship",0,0);
        h.assertTrue(((CockpitControl)r.cab).tuning().railway(),"mode while bound");
        var copy=new CompoundTag();
        d.save(copy);
        var restored=RailIntegration.hooks.controller();
        restored.load(copy);
        h.assertTrue(restored.selected(r.a) && restored.selected(r.b) && !restored.editable(other),"reload membership");
        r.b.getOptions().enabled=false;
        reject(h,()->d.drive(p,r.cab,-1),"disabled");
        h.assertTrue(r.marked(true,true),"fault destroyed saved selection");
        SableHorizon.LOG.info("RAIL_DESK_TEST permissions range atomic edit no power mode lock and reload passed");
        h.succeed();
    }
}
