package com.vicoleagues.sablehorizon.cockpit;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.util.UUID;

public final class CockpitCommands {
    public static void register(RegisterCommandsEvent event) {
        var force = Commands.literal("force");
        var fx = Commands.argument("fx", DoubleArgumentType.doubleArg(-1e8, 1e8));
        var fy = Commands.argument("fy", DoubleArgumentType.doubleArg(-1e8, 1e8));
        var fz = Commands.argument("fz", DoubleArgumentType.doubleArg(-1e8, 1e8));
        var tx = Commands.argument("tx", DoubleArgumentType.doubleArg(-1e8, 1e8));
        var ty = Commands.argument("ty", DoubleArgumentType.doubleArg(-1e8, 1e8));
        var tz = Commands.argument("tz", DoubleArgumentType.doubleArg(-1e8, 1e8)).executes(ctx -> {
            try {
                var cab = find(ctx.getSource().getLevel(), StringArgumentType.getString(ctx, "uuid"));
                var binding=com.vicoleagues.sablehorizon.navigation.NavigationData.get(ctx.getSource().getLevel()).bindings.get(UUID.fromString(StringArgumentType.getString(ctx,"uuid")));
                if(binding!=null&&!binding.paused)throw new IllegalStateException("请先暂停导航再使用手动力指令");
                cab.requestWrench(new double[]{DoubleArgumentType.getDouble(ctx,"fx"),DoubleArgumentType.getDouble(ctx,"fy"),DoubleArgumentType.getDouble(ctx,"fz")},
                        new double[]{DoubleArgumentType.getDouble(ctx,"tx"),DoubleArgumentType.getDouble(ctx,"ty"),DoubleArgumentType.getDouble(ctx,"tz")});
                ctx.getSource().sendSuccess(() -> Component.literal(cab.cockpitStatus() + "；指令有效 100 tick"), true); return 1;
            } catch (IllegalArgumentException | IllegalStateException failure) { ctx.getSource().sendFailure(Component.literal(failure.getMessage())); return 0; }
        });
        force.then(fx.then(fy.then(fz.then(tx.then(ty.then(tz))))));
        event.getDispatcher().register(Commands.literal("sablehorizon").requires(s -> s.hasPermission(2)).then(Commands.literal("cockpit")
                .then(Commands.argument("uuid", StringArgumentType.word())
                    .then(Commands.literal("status").executes(ctx -> operate(ctx, false)))
                    .then(Commands.literal("stop").executes(ctx -> operate(ctx, true))).then(force))));
    }
    private static CockpitControl find(net.minecraft.server.level.ServerLevel level, String id) {
        var sub = SubLevelContainer.getContainer(level).getSubLevel(UUID.fromString(id));
        if (sub == null) throw new IllegalStateException("当前维度没有对应的已加载结构");
        CockpitControl found = null;
        for (var actor : sub.getPlot().getBlockEntityActors()) if (actor instanceof CockpitControl cab) {
            if (found != null) throw new IllegalStateException("同一结构请只保留一个驾驶室");
            found = cab;
        }
        if (found == null) throw new IllegalStateException("该结构没有驾驶室");
        found.cockpitTick(); return found;
    }
    private static int operate(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx, boolean stop) {
        try {
            var cab = find(ctx.getSource().getLevel(), StringArgumentType.getString(ctx,"uuid"));
            if (stop) cab.stopCockpit();
            ctx.getSource().sendSuccess(() -> Component.literal(cab.cockpitStatus()), false); return 1;
        } catch (IllegalArgumentException | IllegalStateException failure) { ctx.getSource().sendFailure(Component.literal(failure.getMessage())); return 0; }
    }
    private CockpitCommands() {}
}
