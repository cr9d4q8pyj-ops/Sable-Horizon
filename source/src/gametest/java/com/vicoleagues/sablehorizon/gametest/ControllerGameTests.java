package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.control.*;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.*;

@GameTestHolder("sablehorizon_v060")
@PrefixGameTestTemplate(false)
public final class ControllerGameTests {
    private static void at(GameTestHelper helper, long tick, Runnable action) {
        helper.runAtTickTime(tick, () -> {
            try { action.run(); }
            catch (RuntimeException failure) {
                SableHorizon.LOG.error("V060 test failed at tick " + tick, failure);
                throw failure;
            }
        });
    }
    private record Rig(ServerSubLevel sub, BlockPos cab, FlightCockpit control) {}
    private static Rig assemble(GameTestHelper helper) {
        helper.assertTrue(CockpitContent.flightAvailable(), "Flight Control required for these tests");
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 3, 3));
        var engine = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        level.setBlockAndUpdate(pos, CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(), engine.defaultBlockState());
        level.setBlockAndUpdate(pos.west(), engine.defaultBlockState());
        var sub = SubLevelAssemblyHelper.assembleBlocks(level, pos, List.of(pos, pos.east(), pos.west()),
                new BoundingBox3i(pos.getX()-1,pos.getY()-1,pos.getZ()-1,pos.getX()+2,pos.getY()+2,pos.getZ()+2));
        var cab = sub.getPlot().getCenterBlock();
        NavigationFixtures.bind(helper, sub);
        return new Rig(sub, cab, (FlightCockpit) level.getBlockEntity(cab));
    }
    private static void place(GameTestHelper helper, Rig rig, Vector3d cockpit) {
        var level = helper.getLevel();
        var offset = NavigationService.cockpitPosition(rig.sub, rig.control).sub(rig.sub.logicalPose().position());
        rig.sub.logicalPose().orientation().transformInverse(offset);
        var translation = new Vector3d(cockpit).sub(offset);
        var handle = RigidBodyHandle.of(rig.sub);
        handle.teleport(translation, new Quaterniond());
        handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                handle.getAngularVelocity(new Vector3d()).negate());
        SubLevelContainer.getContainer(level).physicsSystem().updatePose(rig.sub);
        rig.sub.updateLastPose();
    }

    @GameTest(template="empty", timeoutTicks=80, batch="controller")
    public static void stationRemainsPoweredUntilDeparture(GameTestHelper helper) {
        var level = helper.getLevel();
        var rig = assemble(helper);
        var binding = NavigationData.get(level).bindings.get(rig.sub.getUniqueId());
        var station = NavigationData.get(level).stations.get(binding.route.stops().getFirst().station());
        var info = (MachineInfoBlockEntity) level.getBlockEntity(station.pos());
        var tag = new CompoundTag();
        tag.putInt("Schema", 2); tag.putString("Phase", "HOLDING");
        tag.putDouble("DepartureX", station.target().x); tag.putDouble("DepartureZ", station.target().z);
        binding.flight = FlightLeg.load(tag);
        binding.orientation.identity();
        for (int i = 5; i <= 25; i++) {
            final int tick = i;
            at(helper, i, () -> {
                place(helper, rig, station.target());
                info.serverTick();
                helper.assertTrue(level.getBlockState(station.pos()).getSignal(level, station.pos(), Direction.NORTH) == 15,
                        "Docked vehicle lost continuous redstone at tick " + tick);
            });
        }
        at(helper, 26, () -> {
            place(helper, rig, station.target().add(4,0,0));
            info.serverTick();
            helper.assertTrue(!level.getBlockState(station.pos()).getValue(VehicleStationBlock.POWERED), "Departed vehicle kept signal high");
            NavigationService.unbind(level, rig.sub.getUniqueId());
            SableHorizon.LOG.info("V060_STATION sustained redstone and departure passed");
            helper.succeed();
        });
    }

    @GameTest(template="empty", timeoutTicks=100, batch="controller")
    public static void controllerPausesAndResumesFromSelectedStop(GameTestHelper helper) {
        var level = helper.getLevel();
        var rig = assemble(helper);
        var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "controller-test");
        var player = new ServerPlayer(level.getServer(), level, profile, net.minecraft.server.level.ClientInformation.createDefault());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        // This fixture has no client handshake. Drop outgoing packets at the listener,
        // while exercising real server menus, permissions and controller ownership.
        player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(), connection, player,
                net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet, net.minecraft.network.PacketSendListener listener) {}
        };
        var binding = NavigationData.get(level).bindings.get(rig.sub.getUniqueId());
        NavigationService.bind(level, rig.sub, player.getUUID(), UUID.randomUUID(), binding.route);
        var menus = new PilotMenu[1];
        var controllerPos = rig.cab.north();
        at(helper, 30, () -> {
            var point = new Vector3d(20480, 180, 32768);
            place(helper, rig, point);
            player.setPos(point.x, point.y, point.z);
            for (var side : Direction.values()) {
                var pos = rig.cab.relative(side);
                var old = level.getBlockState(pos);
                level.setBlockAndUpdate(pos, CockpitContent.PILOT.get().defaultBlockState());
                PilotMenu.open(player, pos, false);
                helper.assertTrue(player.containerMenu instanceof PilotMenu, "Controller failed on " + side);
                level.setBlockAndUpdate(pos, old);
            }
            level.setBlockAndUpdate(controllerPos, CockpitContent.PILOT.get().defaultBlockState());
            PilotMenu.open(player, controllerPos, false);
            menus[0] = (PilotMenu) player.containerMenu;
            menus[0].action(player, PilotMenu.INPUT, "", 0, 0);
            helper.assertTrue(!NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).paused, "Opening controls paused flight");
        });
        at(helper, 31, () -> {
            menus[0].action(player, PilotMenu.INPUT, "", 1, 0);
            helper.assertTrue(NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).paused, "Manual input did not pause");
            helper.assertTrue(rig.control.working && !rig.control.canPilot(UUID.randomUUID()), "Pilot ownership not exclusive");
        });
        at(helper, 32, () -> {
            menus[0].action(player, PilotMenu.INPUT, "", 0, 0);
            PilotMenu.open(player, controllerPos, true);
            helper.assertTrue(NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).paused, "Closing controls resumed flight");
            helper.assertTrue(rig.control.working && rig.control.telemetry().state().equals("HOLDING"), "Closing controls did not enter stabilized standby");
            menus[0] = (PilotMenu) player.containerMenu;
            menus[0].action(player, PilotMenu.SAVE_KEYS, "73,75,74,76,341,32,85,79", 0, 0);
            helper.assertTrue(((PilotBlockEntity) level.getBlockEntity(controllerPos)).keys()[0] == 73, "Key save failed");
        });
        at(helper, 33, () -> {
            menus[0].action(player, PilotMenu.RESUME, "", 1, 0);
            var current = NavigationData.get(level).bindings.get(rig.sub.getUniqueId());
            helper.assertTrue(!current.paused && current.next == 1, "Selected stop resume failed");
            player.closeContainer();
        });
        at(helper, 34, () -> {
            PilotMenu.open(player, controllerPos, false);
            menus[0] = (PilotMenu) player.containerMenu;
            menus[0].action(player, PilotMenu.INPUT, "", 4, 0);
            helper.assertTrue(rig.control.working, "Could not begin a fresh manual session");
            var block = level.getBlockEntity(controllerPos);
            var tag = block.saveWithFullMetadata(level.registryAccess());
            var restored = (PilotBlockEntity) net.minecraft.world.level.block.entity.BlockEntity.loadStatic(
                    controllerPos, block.getBlockState(), tag, level.registryAccess());
            helper.assertTrue(restored != null && restored.keys()[0] == 73, "Key bindings were lost on save/load");
        });
        at(helper, 49, () -> {
            helper.assertTrue(rig.control.working && rig.control.telemetry().state().equals("HOLDING"), "Missing heartbeat did not enter stabilized standby");
            helper.assertTrue(NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).paused, "Timeout resumed the flight");
            menus[0].action(player, PilotMenu.INPUT, "", 4, 0);
            helper.assertTrue(rig.control.working, "Fresh input after timeout failed");
            level.setBlockAndUpdate(controllerPos, Blocks.AIR.defaultBlockState());
            menus[0].broadcastChanges();
            helper.assertTrue(rig.control.working && rig.control.telemetry().state().equals("HOLDING"), "Removing controller did not preserve stabilized standby");
            helper.assertTrue(NavigationData.get(level).bindings.get(rig.sub.getUniqueId()).paused, "Removing controller resumed flight");
            player.closeContainer();
        });
        at(helper, 65, () -> {
            helper.assertTrue(rig.control.working && rig.control.telemetry().state().equals("HOLDING"),
                    "Standby stopped before the player's next instruction");
            level.setBlockAndUpdate(controllerPos, CockpitContent.PILOT.get().defaultBlockState());
            var point = NavigationService.cockpitPosition(rig.sub, rig.control);
            player.setPos(point.x, point.y, point.z);
            PilotMenu.open(player, controllerPos, false);
            helper.assertTrue(player.containerMenu instanceof PilotMenu, "Could not open controls while standing next to cockpit");
            menus[0] = (PilotMenu) player.containerMenu;
            menus[0].action(player, PilotMenu.INPUT, "", 1, 0);
            helper.assertTrue(rig.control.telemetry().state().equals("CONTROLLED"), "Could not take control from standby");
            player.closeContainer();
            helper.assertTrue(rig.control.telemetry().state().equals("HOLDING"), "Exiting a second session lost standby");
        });
        at(helper, 66, () -> {
            var point = NavigationService.cockpitPosition(rig.sub, rig.control);
            player.setPos(point.x, point.y, point.z);
            PilotMenu.open(player, controllerPos, true);
            menus[0] = (PilotMenu) player.containerMenu;
            menus[0].action(player, PilotMenu.RESUME, "", 0, 0);
            var current = NavigationData.get(level).bindings.get(rig.sub.getUniqueId());
            helper.assertTrue(!current.paused && current.next == 0, "Configuration could not resume from standby");
            player.closeContainer();
            NavigationService.unbind(level, rig.sub.getUniqueId());
            SableHorizon.LOG.info("V060_CONTROLLER six faces, keys, timeout/removal standby, re-entry and selected-stop resume passed");
            helper.succeed();
        });
    }
}
