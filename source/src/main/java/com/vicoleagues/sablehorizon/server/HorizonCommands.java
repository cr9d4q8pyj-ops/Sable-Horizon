package com.vicoleagues.sablehorizon.server;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class HorizonCommands {
    private HorizonCommands() {}
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sablehorizon").requires(source -> source.hasPermission(2))
                .then(Commands.literal("trainer").executes(ctx ->
                        com.vicoleagues.sablehorizon.aero.Trainer.deploy(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("anchor").then(Commands.argument("uuid", StringArgumentType.word())
                        .then(Commands.literal("allow_missing_terrain").executes(ctx -> anchor(ctx.getSource(), StringArgumentType.getString(ctx, "uuid"))))))
                .then(Commands.literal("unanchor").then(Commands.argument("uuid", StringArgumentType.word()).executes(ctx -> {
                    try {
                        int count = RetentionManager.unanchor(ctx.getSource().getLevel(), UUID.fromString(StringArgumentType.getString(ctx, "uuid")));
                        ctx.getSource().sendSuccess(() -> Component.literal("已解除 Horizon 接管：" + count + " 个结构；恢复 Sable 正常卸载策略"), true);
                        return count;
                    } catch (IllegalArgumentException exception) {
                        ctx.getSource().sendFailure(Component.literal("无效 UUID"));
                        return 0;
                    }
                }))));
    }

    private static int anchor(CommandSourceStack source, String text) {
        try {
            UUID id = UUID.fromString(text);
            var sub = SubLevelContainer.getContainer(source.getLevel()).getSubLevel(id);
            if (!(sub instanceof ServerSubLevel serverSub)) throw new IllegalStateException("当前维度没有已加载的对应结构");
            int count = RetentionManager.anchor(serverSub);
            source.sendSuccess(() -> Component.literal("已接管 " + count + " 个关联结构。本次测试允许缺失地形碰撞；不创建主世界区块票据；锚定重启后不保留。"), true);
            return count;
        } catch (IllegalArgumentException exception) {
            source.sendFailure(Component.literal("无效 UUID"));
        } catch (IllegalStateException exception) {
            source.sendFailure(Component.literal(exception.getMessage()));
        }
        return 0;
    }

    private static int status(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Sable Horizon prototype: " + CompatibilityGate.reason
                + "; 当前维度接管=" + RetentionManager.entries(source.getLevel()).size()
                + "; rail=" + CompatibilityGate.simurailReason
                + "; 跳过缺失地形 section=" + RetentionManager.skippedTerrainSections(source.getLevel())
                + " " + com.vicoleagues.sablehorizon.navigation.TerrainCache.of(source.getLevel()).summary()), false);
        return CompatibilityGate.available ? 1 : 0;
    }

    private static int list(CommandSourceStack source) {
        var container = SubLevelContainer.getContainer(source.getLevel());
        int shown = 0;
        for (var sub : container.getAllSubLevels()) {
            if (++shown > 50) break;
            var pos = sub.logicalPose().position();
            String line = String.format(Locale.ROOT, "%s %s (%.1f, %.1f, %.1f)", sub.getUniqueId(),
                    RetentionManager.shouldRetain(sub) ? "HORIZON" : "SABLE", pos.x, pos.y, pos.z);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        for (var entry : RetentionManager.entries(source.getLevel())) {
            source.sendSuccess(() -> Component.literal(entry.id + " ticks=" + entry.ticks
                    + " unloadedTicks=" + entry.unloadedTicks
                    + " state=" + (entry.frozenReason == null ? "ACTIVE" : "FROZEN:" + entry.frozenReason)
                    + " displacement=" + String.format(Locale.ROOT, "%.3f", entry.position.distance(entry.firstPosition))), false);
        }
        return shown;
    }
}
