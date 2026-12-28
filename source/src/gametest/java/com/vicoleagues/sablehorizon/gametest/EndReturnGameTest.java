package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_v060")
@PrefixGameTestTemplate(false)
public final class EndReturnGameTest {
    private static ServerPlayer player(ServerLevel level, BlockPos start) {
        var profile = new GameProfile(UUID.randomUUID(), "end-return-test");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection,
                player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        player.setPos(start.getBottomCenter());
        level.addNewPlayer(player);
        return player;
    }

    // Aeronautics is runtime-only. Its server tick counter lets this test measure the actual burner.
    private static int burnerTickCounter(net.minecraft.world.level.block.entity.BlockEntity burner) {
        try {
            var counter = burner.getClass().getDeclaredField("ticksSinceSync");
            counter.setAccessible(true);
            return counter.getInt(burner);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Expected the Aeronautics hot-air burner", failure);
        }
    }

    @GameTest(template="empty", timeoutTicks=600, batch="horizon_end_return")
    public static void movingBedInAnEmptyOverworld(GameTestHelper helper) {
        var level = helper.getLevel();
        var end = level.getServer().getLevel(Level.END);
        var center = helper.absolutePos(new BlockPos(3, 8, 3));
        var traveler = player(level, center.above(5));
        var blocks = new ArrayList<BlockPos>();
        level.setBlockAndUpdate(center, CockpitContent.CAB.get().defaultBlockState());
        blocks.add(center);
        var engine = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        for (var direction : Direction.values()) {
            var pos = center.relative(direction);
            level.setBlockAndUpdate(pos, engine.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING, direction));
            blocks.add(pos);
        }
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            var pos = center.offset(x, 2, z);
            level.setBlockAndUpdate(pos, Blocks.SMOOTH_STONE.defaultBlockState());
            blocks.add(pos);
        }
        var bed = center.above(3);
        var state = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlock(bed.south(), state.setValue(BedBlock.PART, BedPart.FOOT), 2);
        level.setBlock(bed, state.setValue(BedBlock.PART, BedPart.HEAD), 2);
        level.setBlockAndUpdate(bed.north(), Blocks.FURNACE.defaultBlockState());
        var burnerBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("aeronautics:adjustable_burner"));
        level.setBlockAndUpdate(bed.east(), burnerBlock.defaultBlockState());
        blocks.addAll(List.of(bed, bed.south(), bed.north(), bed.east()));
        var sub = SubLevelAssemblyHelper.assembleBlocks(level, center, blocks, new BoundingBox3i(
                center.getX()-1, center.getY()-1, center.getZ()-1, center.getX()+2, center.getY()+4, center.getZ()+2));
        var cab = NavigationService.cockpit(sub);
        var bedPos = cab.getBlockPos().above(3);
        helper.assertTrue(level.getBlockState(bedPos).is(Blocks.RED_BED), "Bed missing after assembly");
        var furnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(bedPos.north());
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        furnace.setItem(1, new ItemStack(Items.COAL, 2));
        traveler.setRespawnPosition(Level.OVERWORLD, bedPos, 0, false, false);
        var data = NavigationData.get(level);
        var stops = new ArrayList<NavigationRoute.Stop>();
        for(int cx=499;cx<=502;cx++)for(int cz=561;cz<=563;cz++)level.getChunk(cx,cz);
        for (int dx : List.of(0, 12)) {
            var station = new NavigationData.Station(UUID.randomUUID(), Level.OVERWORLD.location().toString(),
                    new BlockPos(8000 + dx, 135, 9000), "End return " + dx);
            data.station(station);
            stops.add(new NavigationRoute.Stop(station.id(), 40));
        }
        var route = new NavigationRoute(stops, 146);
        var container = SubLevelContainer.getContainer(level);
        helper.runAtTickTime(5, () -> {
            var offset = NavigationService.cockpitPosition(sub, cab).sub(sub.logicalPose().position());
            RigidBodyHandle.of(sub).teleport(new Vector3d(8000.5, 146, 9000.5).sub(offset), sub.logicalPose().orientation());
            container.physicsSystem().updatePose(sub);
            sub.updateLastPose();
            NavigationService.bind(level, sub, traveler.getUUID(), UUID.randomUUID(), route);
        });
        helper.runAtTickTime(30, () -> {
            // GameTest normally force-loads its template, which masks the vanilla 300-tick idle branch.
            var bounds = helper.getBounds();
            var first = new ChunkPos(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ));
            var last = new ChunkPos(BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ));
            ChunkPos.rangeClosed(first, last).forEach(pos -> level.setChunkForced(pos.x, pos.z, false));
            traveler.teleportTo(end, 0.5, 90, 0.5, 0, 0);
            helper.assertTrue(traveler.serverLevel() == end && level.players().isEmpty() && !ForcedChunkManager.hasForcedChunks(level),
                    "Overworld never became idle");
        });
        var burns = new int[3];
        var burner = level.getBlockEntity(bedPos.east());
        int[] burnerStart = new int[1];
        int[] earlyBurnerStart = new int[1];
        int[] earlyBurnerTicks = new int[1];
        double[] minY = {Double.POSITIVE_INFINITY};
        helper.onEachTick(() -> {
            if (helper.getTick() < 31 || helper.getTick() >= 450) return;
            var point = NavigationService.cockpitPosition(sub, cab);
            minY[0] = Math.min(minY[0], point.y);
            var binding = data.bindings.get(sub.getUniqueId());
            helper.assertTrue(container.getSubLevel(sub.getUniqueId()) == sub && binding != null && !binding.stopped()
                    && !binding.paused && point.y > 135, "Flight lost while player away: " + point);
        });
        helper.runAtTickTime(31, () -> earlyBurnerStart[0] = burnerTickCounter(burner));
        helper.runAtTickTime(111, () -> {
            earlyBurnerTicks[0] = burnerTickCounter(burner) - earlyBurnerStart[0];
            helper.assertTrue(earlyBurnerTicks[0] == 80,
                    "Burner got " + earlyBurnerTicks[0] + " of 80 ticks in the first idle window");
        });
        helper.runAtTickTime(350, () -> {
            burns[0] = furnace.saveWithoutMetadata(level.registryAccess()).getInt("BurnTime");
            burnerStart[0] = burnerTickCounter(burner);
        });
        helper.runAtTickTime(430, () -> {
            burns[1] = furnace.saveWithoutMetadata(level.registryAccess()).getInt("BurnTime");
            helper.assertTrue(burnerTickCounter(burner) - burnerStart[0] == 80, "Burner did not tick exactly 80 times");
            var target = ((net.minecraft.world.level.block.EndPortalBlock) Blocks.END_PORTAL).getPortalDestination(end, traveler, BlockPos.ZERO);
            var bedWorld = sub.logicalPose().transformPosition(Vec3.atCenterOf(bedPos));
            helper.assertTrue(target != null && target.newLevel() == level && !target.missingRespawnBlock()
                    && target.pos().distanceTo(bedWorld) < 3, "End portal missed live ship bed: " + target + " vs " + bedWorld);
            traveler.changeDimension(target);
            helper.assertTrue(traveler.serverLevel() == level && traveler.position().distanceTo(bedWorld) < 3,
                    "Player did not return aboard");
            SableHorizon.LOG.info("END_RETURN shipMinY={} bedY={} returnY={} earlyMachineTicks={} machineTicksInLast80={}",
                    minY[0], bedWorld.y, traveler.getY(), earlyBurnerTicks[0], burns[0] - burns[1]);
        });
        helper.runAtTickTime(450, () -> {
            burns[2] = furnace.saveWithoutMetadata(level.registryAccess()).getInt("BurnTime");
            helper.assertTrue(burns[1] - burns[2] == 20, "Incorrect onboard tick rate after return: " + (burns[1] - burns[2]));
            helper.assertTrue(burns[0] - burns[1] == 80, "Onboard machinery got " + (burns[0] - burns[1]) + " of 80 idle ticks");
            // The first End exit recreates the player through PlayerList after the credits.
            traveler.teleportTo(end, 0.5, 90, 0.5, 0, 0);
            traveler.showEndCredits();
            var players = level.getServer().getPlayerList();
            var replacement = players.respawn(traveler, true, net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION);
            traveler.connection.player = replacement;
            var bedWorld = sub.logicalPose().transformPosition(Vec3.atCenterOf(bedPos));
            helper.assertTrue(replacement.serverLevel() == level && replacement.position().distanceTo(bedWorld) < 3,
                    "Credits respawn missed live ship bed");
            SableHorizon.LOG.info("END_CREDITS bedY={} returnY={} onboardTicksAfterReturn={}",
                    bedWorld.y, replacement.getY(), burns[1] - burns[2]);
            var old = new Vector3d(sub.logicalPose().position());
            RigidBodyHandle.of(sub).teleport(new Vector3d(old.x(), -405, old.z()), sub.logicalPose().orientation());
            container.physicsSystem().updatePose(sub);
            var belowBed = sub.logicalPose().transformPosition(Vec3.atCenterOf(bedPos));
            var belowTarget = replacement.findRespawnPositionAndUseSpawnBlock(false, net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING);
            helper.assertTrue(belowBed.y < -400 && belowTarget.newLevel() == level
                    && belowTarget.pos().y >= level.getMinBuildHeight(), "Unsafe ship respawn target: " + belowTarget.pos());
            var tracked = (dev.ryanhcode.sable.mixinterface.respawn_point.ServerPlayerRespawnExtension) replacement;
            helper.assertTrue(tracked.sable$getQueuedFreeze() == null && tracked.sable$getRespawnPoint() != null
                    && bedPos.equals(replacement.getRespawnPosition()), "Unsafe anchor queued or saved bed lost");
            SableHorizon.LOG.info("END_VOID_PROBE forcedHullY=-405 bedY={} respawnY={}", belowBed.y, belowTarget.pos().y);
            RigidBodyHandle.of(sub).teleport(old, sub.logicalPose().orientation());
            container.physicsSystem().updatePose(sub);
            var restored = replacement.findRespawnPositionAndUseSpawnBlock(false, net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING);
            helper.assertTrue(restored.pos().distanceTo(sub.logicalPose().transformPosition(Vec3.atCenterOf(bedPos))) < 3
                    && tracked.sable$getQueuedFreeze() != null, "Bed not usable again after the hull recovered");
            NavigationService.unbind(level, sub.getUniqueId());
            players.remove(replacement);
            helper.succeed();
        });
    }

}
