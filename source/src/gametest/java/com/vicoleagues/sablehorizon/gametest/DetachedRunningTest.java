package com.vicoleagues.sablehorizon.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/** Disposable native-physics server fixture; excluded from the distributable JAR. */
@GameTestHolder(SableHorizon.ID)
@PrefixGameTestTemplate(false)
public final class DetachedRunningTest {
    @GameTest(template = "empty", timeoutTicks = 6600)
    public static void detachedPhysicsAndCreateMill(GameTestHelper helper) {
        if (Boolean.getBoolean("sablehorizon.disableMixins")) {
            helper.assertFalse(CompatibilityGate.available, "disabled hooks must remain unavailable");
            helper.succeed();
            return;
        }
        helper.assertTrue(CompatibilityGate.available, CompatibilityGate.reason);
        var level = helper.getLevel();
        var container = SubLevelContainer.getContainer(level);
        // This fixture is a freely falling machine, not an airship. Allow it to fall
        // below the usual deletion height during the five-minute physics test.
        double previousMin = SableConfig.SUB_LEVEL_REMOVE_MIN.get();
        SableConfig.SUB_LEVEL_REMOVE_MIN.set(-1.0E9);
        BlockPos motorPos = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos millPos = motorPos.above();
        level.setBlockAndUpdate(motorPos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP));
        level.setBlockAndUpdate(millPos, AllBlocks.MILLSTONE.getDefaultState());
        ServerSubLevel machine = SubLevelAssemblyHelper.assembleBlocks(level, motorPos,
                List.of(motorPos, millPos), new BoundingBox3i(motorPos.getX(), motorPos.getY(), motorPos.getZ(),
                        millPos.getX() + 1, millPos.getY() + 1, millPos.getZ() + 1));
        BlockPos localMotor = machine.getPlot().getCenterBlock();
        BlockPos localMill = localMotor.above();
        helper.runAtTickTime(5, () -> {
            CreativeMotorBlockEntity motor = (CreativeMotorBlockEntity) level.getBlockEntity(localMotor);
            motor.generatedSpeed.setValue(64);
            ((MillstoneBlockEntity) level.getBlockEntity(localMill)).inputInv.setStackInSlot(0, new ItemStack(Items.WHEAT, 64));
            RigidBodyHandle.of(machine).teleport(new Vector3d(65536, 200, 65536), machine.logicalPose().orientation());
            container.physicsSystem().updatePose(machine);
            machine.updateLastPose();
            NavigationFixtures.bind(helper,machine);
        });
        long duration = Long.getLong("sablehorizon.testTicks", 6000);
        helper.assertTrue(duration >= 100 && duration <= 6000, "testTicks must be 100..6000");
        // Verify a real unregistered structure still uses Sable's native unload path.
        final ServerSubLevel[] control = new ServerSubLevel[1];
        helper.runAtTickTime(10, () -> {
            // Exercise the independent holding-map unload path as well as the
            // physics manager: save the pointer, then deliver an unload event.
            var holding = container.getHoldingChunkMap();
            holding.saveAll();
            var position = machine.logicalPose().position();
            holding.updateChunkStatus(new ChunkPos(BlockPos.containing(position.x, position.y, position.z)), false);
            holding.processChanges();
            helper.assertTrue(container.getSubLevel(machine.getUniqueId()) != null, "holding-map unload removed the retained structure");
            BlockPos p = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
            control[0] = SubLevelAssemblyHelper.assembleBlocks(level, p, List.of(p),
                    new BoundingBox3i(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1));
            RigidBodyHandle.of(control[0]).teleport(new Vector3d(66048, 200, 65536), control[0].logicalPose().orientation());
        });
        helper.runAtTickTime(20, () -> helper.assertTrue(container.getSubLevel(control[0].getUniqueId()) == null,
                "unregistered control must unload normally"));
        helper.onEachTick(() -> {
            if (helper.getTick() < 8 || helper.getTick() >= duration + 10) return;
            helper.assertTrue(container.getSubLevel(machine.getUniqueId()) != null, "retained machine was unloaded");
            var bounds = machine.boundingBox().chunkBoundsFrom();
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    helper.assertTrue(level.getChunkSource().getChunkNow(x, z) == null, "overworld chunk unexpectedly loaded");
                    helper.assertFalse(PhysicsChunkTicketManager.isChunkLoadedEnough(level, x, z), "overworld chunk unexpectedly ticking");
                }
            }
            helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(), "unexpected Sable force-loading ticket");
        });
        helper.runAtTickTime(duration + 10, () -> {
            var entry = RetentionManager.entries(level).stream().filter(e -> e.id.equals(machine.getUniqueId())).findFirst().orElseThrow();
            helper.assertTrue(entry.unloadedTicks >= duration, "not enough ticks in unloaded terrain: " + entry.unloadedTicks);
            helper.assertTrue(entry.position.distance(entry.firstPosition) > 10, "native physics did not move the structure");
            MillstoneBlockEntity mill = (MillstoneBlockEntity) level.getBlockEntity(localMill);
            int outputs = 0;
            for (int i = 0; i < mill.outputInv.getSlots(); i++) outputs += mill.outputInv.getStackInSlot(i).getCount();
            helper.assertTrue(outputs > 0, "Create mill did not process items after detachment; speed=" + mill.getSpeed());
            SableHorizon.LOG.info("HORIZON_TEST retainedTicks={} unloadedTicks={} millOutputs={} speed={} position={}",
                    entry.ticks, entry.unloadedTicks, outputs, mill.getSpeed(), entry.position);
            RetentionManager.unanchor(level, machine.getUniqueId());
        });
        helper.runAtTickTime(duration + 15, () -> {
            helper.assertTrue(container.getSubLevel(machine.getUniqueId()) == null, "unanchored machine must return to native unloading");
            SableConfig.SUB_LEVEL_REMOVE_MIN.set(previousMin);
            helper.succeed();
        });
    }
}
