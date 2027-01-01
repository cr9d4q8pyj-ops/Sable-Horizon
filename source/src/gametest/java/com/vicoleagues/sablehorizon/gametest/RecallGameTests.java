package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import org.joml.*;

@GameTestHolder("sablehorizon_v061")
@PrefixGameTestTemplate(false)
public final class RecallGameTests {
    private record Rig(ServerSubLevel sub,FlightCockpit cab){}
    private static Rig rig(GameTestHelper helper){
        var level=helper.getLevel();var center=helper.absolutePos(new BlockPos(3,5,3));var blocks=new ArrayList<BlockPos>();
        blocks.add(center);level.setBlockAndUpdate(center,CockpitContent.CAB.get().defaultBlockState());
        var engine=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        for(var direction:Direction.values()){
            var pos=center.relative(direction);blocks.add(pos);
            level.setBlockAndUpdate(pos,engine.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,direction));
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(center.getX()-1,center.getY()-1,center.getZ()-1,center.getX()+2,center.getY()+2,center.getZ()+2));
        NavigationFixtures.bind(helper,sub);
        return new Rig(sub,(FlightCockpit)NavigationService.cockpit(sub));
    }
    private static ServerPlayer player(GameTestHelper helper){
        var level=helper.getLevel();var profile=new com.mojang.authlib.GameProfile(UUID.randomUUID(),"recall-test");
        var player=new ServerPlayer(level.getServer(),level,profile,net.minecraft.server.level.ClientInformation.createDefault());
        player.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(),new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),player,
                net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){}
        };
        return player;
    }
    @GameTest(template="empty",timeoutTicks=160,batch="recall")
    public static void recallUsesStationAndCorrectPearlCost(GameTestHelper helper){
        var rig=rig(helper);var level=helper.getLevel();var player=player(helper);
        helper.runAtTickTime(10,()->{
            var data=NavigationData.get(level);var binding=data.bindings.get(rig.sub.getUniqueId());
            NavigationService.bind(level,rig.sub,player.getUUID(),UUID.randomUUID(),binding.route);
            binding=data.bindings.get(rig.sub.getUniqueId());
            // GameTest's random spawn can exceed Rapier float precision for half blocks.
            var stationPos=new BlockPos(8000,120,9000);level.setBlockAndUpdate(stationPos,CockpitContent.STATION.get().defaultBlockState());
            var info=(MachineInfoBlockEntity)level.getBlockEntity(stationPos);info.configureStation(24,90);var station=info.station();var stationId=station.id();
            player.getInventory().add(new ItemStack(Items.ENDER_PEARL,16));
            helper.assertTrue(VehicleRecall.recall(player,rig.sub.getUniqueId(),stationId)==1,"Valid flight did not cost one pearl");
            helper.assertTrue(player.getInventory().countItem(Items.ENDER_PEARL)==15,"Incorrect normal recall deduction");
            var actual=NavigationService.cockpitPosition(rig.sub,rig.cab);var target=station.target();
            SableHorizon.LOG.info("RECALL_POSE error={} delta={} pivot={} center={} orientation={}",actual.distance(target),actual.sub(target,new Vector3d()),rig.sub.logicalPose().rotationPoint(),rig.sub.getMassTracker().getCenterOfMass(),rig.sub.logicalPose().orientation());
            helper.assertTrue(actual.distance(target)<.001,"Recall cockpit offset error="+actual.distance(target)+", delta="+actual.sub(target,new Vector3d()));
            var front=rig.sub.logicalPose().orientation().transform(new Vector3d(0,0,-1));
            helper.assertTrue(front.distance(station.settings().heading())<.001,"Recall ignored station heading");
            helper.assertTrue(RigidBodyHandle.of(rig.sub).getLinearVelocity(new Vector3d()).length()<.001,"Recall retained old velocity");
            helper.assertTrue(binding.paused&&rig.cab.working,"Recall did not enter paused standby");
            binding.fault="TEST_FAULT";
            helper.assertTrue(VehicleRecall.recall(player,rig.sub.getUniqueId(),stationId)==5,"Faulted flight did not cost five pearls");
            NavigationService.unbind(level,rig.sub.getUniqueId());RadarContacts.get(player.server).sample(level);
            helper.assertTrue(VehicleRecall.recall(player,rig.sub.getUniqueId(),stationId)==5,"Unbound vehicle did not cost five pearls");
            boolean visible=false;
            for(int page=0;;page++){
                var radar=NavigationMenu.snapshot(player,NavigationMenu.RADAR,BlockPos.ZERO,net.minecraft.world.InteractionHand.MAIN_HAND,page,"");
                visible=radar.getList("Rows",net.minecraft.nbt.Tag.TAG_COMPOUND).stream()
                    .anyMatch(row->((net.minecraft.nbt.CompoundTag)row).getString("Vehicle").equals(rig.sub.getUniqueId().toString()));
                if(visible||(page+1)*NavigationMenu.PAGE_SIZE>=radar.getInt("Total"))break;
            }
            helper.assertTrue(visible,"Unbound vehicle disappeared from radar");
            player.getInventory().clearContent();var before=new Vector3d(rig.sub.logicalPose().position());boolean rejected=false;
            try{VehicleRecall.recall(player,rig.sub.getUniqueId(),stationId);}catch(IllegalStateException expected){rejected=true;}
            helper.assertTrue(rejected&&before.distance(rig.sub.logicalPose().position())<.001,"Insufficient pearls moved vehicle");
            player.getAbilities().instabuild=true;
            helper.assertTrue(VehicleRecall.recall(player,rig.sub.getUniqueId(),stationId)==0,"Creative recall was not free");
            rig.cab.stopCockpit();
            SableHorizon.LOG.info("RECALL_TEST valid/faulted/unbound/creative costs, insufficient funds, radar and station pose passed");helper.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=220,batch="standby_restore")
    public static void standbySurvivesSavedCockpitReload(GameTestHelper helper){
        var rig=rig(helper);var level=helper.getLevel();var saved=new net.minecraft.nbt.CompoundTag[1];var point=new Vector3d();
        helper.runAtTickTime(10,()->{
            var handle=RigidBodyHandle.of(rig.sub);handle.teleport(new Vector3d(30000,180,40000),new Quaterniond());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(rig.sub);rig.sub.updateLastPose();
            point.set(NavigationService.cockpitPosition(rig.sub,rig.cab));var session=UUID.randomUUID();rig.cab.pilot(session,0,Direction.NORTH);rig.cab.stopPilot(session);
            saved[0]=rig.cab.saveWithFullMetadata(level.registryAccess());helper.assertTrue(saved[0].contains("Standby"),"Standby target not saved");
            rig.cab.stopCockpit();rig.cab.loadWithComponents(saved[0],level.registryAccess());
            helper.assertTrue(!rig.cab.working,"Loading replayed a live command before engines were scanned");
        });
        helper.runAtTickTime(15,()->helper.assertTrue(rig.cab.working&&rig.cab.telemetry().state().equals("HOLDING"),"Saved standby did not reclaim engines"));
        helper.runAtTickTime(150,()->{
            helper.assertTrue(NavigationService.cockpitPosition(rig.sub,rig.cab).distance(point)<.7,"Restored standby drifted away");
            var session=UUID.randomUUID();rig.cab.pilot(session,1,Direction.NORTH);
            var active=rig.cab.saveWithFullMetadata(level.registryAccess());rig.cab.stopCockpit();rig.cab.loadWithComponents(active,level.registryAccess());
        });
        helper.runAtTickTime(155,()->{
            helper.assertTrue(rig.cab.working&&rig.cab.telemetry().state().equals("HOLDING")&&rig.cab.canPilot(UUID.randomUUID()),"Reload replayed pilot input or retained old pilot lock");
            NavigationService.unbind(level,rig.sub.getUniqueId());helper.succeed();
            SableHorizon.LOG.info("STANDBY_RELOAD_TEST saved hold and interrupted pilot restored neutral standby");
        });
    }
    @GameTest(template="empty",timeoutTicks=100,batch="unloaded_recall")
    public static void radarRecallsNativeUnloadedVehicle(GameTestHelper helper){
        var rig=rig(helper);var level=helper.getLevel();var player=player(helper);var id=rig.sub.getUniqueId();
        var stationPos=new BlockPos(8010,120,9000);level.setBlockAndUpdate(stationPos,CockpitContent.STATION.get().defaultBlockState());
        var stationId=((MachineInfoBlockEntity)level.getBlockEntity(stationPos)).station().id();
        helper.runAtTickTime(10,()->{
            NavigationService.unbind(level,id);RadarContacts.get(player.server).sample(level);
            RigidBodyHandle.of(rig.sub).teleport(new Vector3d(50000,180,70000),new Quaterniond());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(rig.sub);rig.sub.updateLastPose();
            var point=new Vector3d(rig.sub.logicalPose().position());
            SubLevelContainer.getContainer(level).getHoldingChunkMap().moveToUnloaded(rig.sub,new net.minecraft.world.level.ChunkPos(BlockPos.containing(point.x,point.y,point.z)));
        });
        helper.runAtTickTime(15,()->{
            helper.assertTrue(!(SubLevelContainer.getContainer(level).getSubLevel(id) instanceof ServerSubLevel),"Fixture body was not unloaded");
            var contacts=RadarContacts.get(player.server);var serialized=contacts.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess());
            helper.assertTrue(serialized.getList("Contacts",net.minecraft.nbt.Tag.TAG_COMPOUND).stream().anyMatch(tag->((net.minecraft.nbt.CompoundTag)tag).getUUID("Id").equals(id)&&((net.minecraft.nbt.CompoundTag)tag).contains("HoldingChunk")),"Radar lost native holding chunk on unload");
            SubLevelContainer.getContainer(level).getHoldingChunkMap().saveAll();
            helper.assertTrue(contacts.contacts.get(id).pointer!=null,"Radar did not receive the final native disk pointer");
            player.getAbilities().instabuild=true;VehicleRecall.recall(player,id,stationId);
            var restored=(ServerSubLevel)SubLevelContainer.getContainer(level).getSubLevel(id);var cab=NavigationService.cockpit(restored);
            helper.assertTrue(cab!=null&&NavigationService.cockpitPosition(restored,cab).distance(NavigationData.get(level).stations.get(stationId).target())<.001,"Saved unbound vehicle did not recall to station");
            ((CockpitControl)cab).stopCockpit();SableHorizon.LOG.info("UNLOADED_RECALL_TEST native storage and persistent radar pointer passed");helper.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=500,batch="cruise_altitude")
    public static void longCruiseRejectsVerticalDisturbance(GameTestHelper helper){
        var rig=rig(helper);var level=helper.getLevel();
        for(int x=3749;x<=3762;x++)for(int z=4374;z<=4375;z++)level.getChunk(x,z);
        helper.runAtTickTime(10,()->{
            var stations=new ArrayList<UUID>();
            for(int i=0;i<2;i++){
                var pos=new BlockPos(62000+i*1000,120,70000);level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
                stations.add(((MachineInfoBlockEntity)level.getBlockEntity(pos)).station().id());
            }
            var route=new NavigationRoute(List.of(new NavigationRoute.Stop(stations.get(0),100),new NavigationRoute.Stop(stations.get(1),100)),180);
            // The fixture was first bound at Y=128. Rebinding a book cannot override
            // an existing cockpit profile. Set Y=180 at the cockpit before departure.
            rig.cab.tuning().remember(route,false);
            NavigationService.bind(level,rig.sub,new UUID(0,0),UUID.randomUUID(),new NavigationRoute(route.stops()));
            helper.assertTrue(NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).route.cruiseHeight()==180,
                    "New timetable replaced the cockpit altitude");
            var handle=RigidBodyHandle.of(rig.sub);handle.teleport(new Vector3d(60000,180,70000),new Quaterniond());
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(rig.sub);rig.sub.updateLastPose();
            var binding=NavigationData.get(level).bindings.get(rig.sub.getUniqueId());var leg=new net.minecraft.nbt.CompoundTag();
            leg.putInt("Schema",2);leg.putString("Phase","CRUISING");leg.putDouble("DepartureX",60000);leg.putDouble("DepartureZ",70000);binding.flight=FlightLeg.load(leg);
        });
        helper.runAtTickTime(80,()->RigidBodyHandle.of(rig.sub).addLinearAndAngularVelocity(new Vector3d(0,.6,0),new Vector3d()));
        helper.runAtTickTime(400,()->{
            var binding=NavigationData.get(level).bindings.get(rig.sub.getUniqueId());var point=NavigationService.cockpitPosition(rig.sub,rig.cab);
            helper.assertTrue(binding.fault.isEmpty()&&binding.flight.phase()==FlightLeg.Phase.CRUISING,"Cruise fixture stopped or changed phase");
            helper.assertTrue(point.x>60040,"Height correction stopped cruise");
            helper.assertTrue(java.lang.Math.abs(point.y-180)<.3,"Real cruise kept climbing after vertical disturbance: "+point.y);
            SableHorizon.LOG.info("CRUISE_PHYSICS_TEST long cruise recovered to Y={} after upward velocity disturbance",point.y);
            NavigationService.unbind(level,rig.sub.getUniqueId());helper.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=420,batch="manual_altitude")
    public static void manualForwardHoldsAltitudeWithUpdraft(GameTestHelper helper){
        var rig=rig(helper);var level=helper.getLevel();var session=UUID.randomUUID();var start=new Vector3d();
        helper.runAtTickTime(20,()->{
            NavigationService.pause(level,rig.sub.getUniqueId(),true);
            var handle=RigidBodyHandle.of(rig.sub);handle.teleport(new Vector3d(2000,180,3000),new Quaterniond());
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(rig.sub);rig.sub.updateLastPose();
            start.set(NavigationService.cockpitPosition(rig.sub,rig.cab));rig.cab.configureNavigation(6,5);
        });
        for(int tick=21;tick<=360;tick++)helper.runAtTickTime(tick,()->{
            rig.cab.pilot(session,1,Direction.NORTH);
            RigidBodyHandle.of(rig.sub).addLinearAndAngularVelocity(new Vector3d(0,.05,0),new Vector3d());
        });
        helper.runAtTickTime(361,()->{
            var actual=NavigationService.cockpitPosition(rig.sub,rig.cab);
            helper.assertTrue(java.lang.Math.abs(actual.y-start.y)<.6,"Manual forward gained altitude under updraft: "+(actual.y-start.y));
            helper.assertTrue(java.lang.Math.hypot(actual.x-start.x,actual.z-start.z)>20,"Altitude holding stopped forward movement");
            SableHorizon.LOG.info("MANUAL_ALTITUDE_TEST 17s forward with sustained upward impulses: startY={} finalY={}",start.y,actual.y);
            NavigationService.unbind(level,rig.sub.getUniqueId());helper.succeed();
        });
    }

}
