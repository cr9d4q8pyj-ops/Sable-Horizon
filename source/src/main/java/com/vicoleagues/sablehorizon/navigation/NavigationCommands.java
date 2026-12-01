package com.vicoleagues.sablehorizon.navigation;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.util.UUID;

/** Pause leaves the route bound; unbind also revokes offline retention. */
public final class NavigationCommands {
    public static void register(RegisterCommandsEvent event) {
        var uuid=Commands.argument("uuid",StringArgumentType.word());
        for(String action:new String[]{"pause","resume","unbind"})uuid.then(Commands.literal(action).executes(ctx->{
            var source=ctx.getSource();
            try {
                UUID id=UUID.fromString(StringArgumentType.getString(ctx,"uuid"));var binding=NavigationData.get(source.getLevel()).bindings.get(id);
                if(binding==null)throw new IllegalStateException("没有对应导航绑定");
                var player=source.getPlayer();
                if(!source.hasPermission(2)&&(player==null||!binding.owner.equals(player.getUUID())))throw new IllegalStateException("只有绑定者或管理员可操作");
                var level=source.getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,net.minecraft.resources.ResourceLocation.parse(binding.dimension)));
                if(level==null)throw new IllegalStateException("载具所在维度不可用");
                if(action.equals("unbind"))NavigationService.unbind(level,id);else NavigationService.pause(level,id,action.equals("pause"));
                source.sendSuccess(()->Component.literal("导航操作："+action),true);return 1;
            } catch(IllegalArgumentException|IllegalStateException failure) { source.sendFailure(Component.literal(failure.getMessage()));return 0; }
        }));
        event.getDispatcher().register(Commands.literal("sablehorizon").then(Commands.literal("navigation").then(uuid)));
    }
    private NavigationCommands(){}
}
