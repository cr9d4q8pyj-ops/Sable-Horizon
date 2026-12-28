package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.NativeCockpit;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.*;
import org.joml.*;

@GameTestHolder("sablehorizon_native")
@PrefixGameTestTemplate(false)
public final class LinkerTests {
    private static void click(ServerPlayer p, BlockPos pos, boolean sneak) {
        p.setShiftKeyDown(sneak);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var event = new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit);
        NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled()) throw new AssertionError("tool did not intercept block");
    }
    private static void air(ServerPlayer p, boolean sneak) {
        p.setShiftKeyDown(sneak);
        p.getMainHandItem().use(p.level(), p, InteractionHand.MAIN_HAND);
    }
    @GameTest(template="empty", timeoutTicks=150, batch="native_linker")
    public static void groupControlsRealNozzles(GameTestHelper h) {
        var level = h.getLevel();
        level.setChunkForced(337, 256, true);
        var sub = IndependentTests.assemble(h, 5400, false);
        var cab = (NativeCockpit) NavigationService.cockpit(sub);
        var c = cab.getBlockPos();
        var target = new Vector3d(5400, 180, 4104);
        var p = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "OrbitLink"));
        p.setGameMode(GameType.SURVIVAL);
        var stack = new ItemStack(CockpitContent.LINKER.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        IndependentTests.start(sub, target);
        cab.holdPosition(target, new Quaterniond());
        h.runAtTickTime(35, () -> {
            p.setPos(5400, 181, 4106);
            h.assertTrue(cab.telemetry().controlled() == 14, "default changed");
            click(p, c.west(), true);
            click(p, c, false);
            h.assertTrue(EngineLinker.preview(stack).contains("Corner"), "incomplete box committed");
            click(p, c.east(), true);
            h.assertTrue(EngineLinker.preview(stack).getLongArray("Marks").length == 2, "inclusive box");
            var north = NavigationAccess.entity(level, c.north());
            h.assertTrue(EngineControlState.enabled(north), "draft cut thrust");
            click(p, c, false);
            h.assertTrue(!EngineControlState.enabled(north), "only did not exclude");
            var saved = north.saveWithFullMetadata(level.registryAccess());
            var restored = BlockEntity.loadStatic(c.north(), north.getBlockState(), saved, level.registryAccess());
            h.assertTrue(restored != null && !EngineControlState.enabled(restored), "exclusion was not saved");
        });
        h.runAtTickTime(40, () -> {
            h.assertTrue(cab.telemetry().controlled() == 2, "allocator ignored box");
            air(p, false);
            click(p, c, true);
            click(p, c.north(), false);
            h.assertTrue(EngineLinker.preview(stack).getLongArray("Marks").length == 13, "unmark");
            click(p, c, false);
        });
        h.runAtTickTime(45, () -> {
            h.assertTrue(cab.telemetry().controlled() == 13, "add failed");
            air(p, false);
            click(p, c.west(), false);
            click(p, c.east(), false);
            click(p, c, false);
        });
        h.runAtTickTime(50, () -> {
            h.assertTrue(cab.telemetry().controlled() == 11, "remove failed");
            click(p, c, true);
            air(p, true);
            click(p, c, false);
            h.assertTrue(!EngineLinker.preview(stack).contains("Token"), "clear failed");
            p.setPos(5500, 180, 4104);
            click(p, c, true);
            h.assertTrue(!EngineLinker.preview(stack).contains("Token"), "range bypass");
            p.setPos(5400, 181, 4106);
            click(p, c, true);
            level.setBlockAndUpdate(c.west(), Blocks.AIR.defaultBlockState());
            click(p, c, false);
            h.assertTrue(EngineControlState.enabled(NavigationAccess.entity(level, c.south())), "stale layout committed");
            h.assertTrue(EngineLinker.preview(stack).contains("Token"), "stale selection consumed");
            cab.stopCockpit();
            level.setChunkForced(337, 256, false);
            h.succeed();
        });
    }
}
