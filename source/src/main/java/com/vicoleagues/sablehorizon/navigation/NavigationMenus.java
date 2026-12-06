package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class NavigationMenus {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,SableHorizon.ID);
    public static final DeferredHolder<MenuType<?>,MenuType<NavigationMenu>> MENU=MENUS.register("navigation",()->IMenuTypeExtension.create(NavigationMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<com.vicoleagues.sablehorizon.control.PilotMenu>> PILOT =
            MENUS.register("vehicle_controller", () -> IMenuTypeExtension.create(com.vicoleagues.sablehorizon.control.PilotMenu::new));
    public static void register(IEventBus bus) { MENUS.register(bus);bus.addListener(NavigationNetwork::register); }
    public static void openBlock(ServerPlayer player,BlockPos pos,boolean radar) {
        try {
            if(!NavigationAccess.inReach(player,player.serverLevel(),pos))return;
            var entity=NavigationAccess.entity(player.serverLevel(),pos);
            if(!(entity instanceof MachineInfoBlockEntity info))return;
            if(!radar)info.station();
            open(player,radar?NavigationMenu.RADAR:NavigationMenu.STATION,pos,InteractionHand.MAIN_HAND,null);
        } catch(IllegalArgumentException|IllegalStateException failure) { player.displayClientMessage(Component.literal(failure.getMessage()),true); }
    }
    public static void openCockpit(ServerPlayer player, BlockPos pos) {
        if (!NavigationAccess.inReach(player, player.serverLevel(), pos)
                || !(NavigationAccess.entity(player.serverLevel(), pos) instanceof com.vicoleagues.sablehorizon.cockpit.CockpitControl))
            return;
        open(player, NavigationMenu.COCKPIT, pos, InteractionHand.MAIN_HAND, null);
    }
    public static void openSchedule(ServerPlayer player,InteractionHand hand) {
        var stack=player.getItemInHand(hand);if(!stack.is(CockpitContent.SCHEDULE.get()))return;
        NavigationRoute.toItem(stack,NavigationRoute.fromItem(stack));player.inventoryMenu.broadcastChanges();
        open(player,NavigationMenu.SCHEDULE,BlockPos.ZERO,hand,NavigationRoute.itemId(stack));
    }
    private static void open(ServerPlayer player,int kind,BlockPos pos,InteractionHand hand,UUID item) {
        String key=kind==NavigationMenu.RADAR?"radar_scanner":kind==NavigationMenu.STATION?"vehicle_station":kind==NavigationMenu.COCKPIT?"blaze_cockpit":"navigation_schedule";
        player.openMenu(new SimpleMenuProvider((id,inventory,viewer)->new NavigationMenu(id,inventory,kind,pos,hand,item),
                Component.translatable((kind==NavigationMenu.SCHEDULE?"item.":"block.")+SableHorizon.ID+"."+key)),buffer->{
            buffer.writeVarInt(kind);buffer.writeBlockPos(pos);buffer.writeEnum(hand);buffer.writeUUID(item==null?new UUID(0,0):item);
            buffer.writeNbt(NavigationMenu.snapshot(player,kind,pos,hand,0,""));
        });
    }
    private NavigationMenus() {}
}
