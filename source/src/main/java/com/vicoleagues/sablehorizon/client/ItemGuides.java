package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = SableHorizon.ID, value = Dist.CLIENT)
public final class ItemGuides {
    private static final Map<String, Integer> LINES = Map.of(
            "blaze_cockpit", 4, "radar_scanner", 3, "vehicle_station", 4,
            "look_here", 3, "navigation_schedule", 4, "vehicle_controller", 4);

    @SubscribeEvent
    public static void append(ItemTooltipEvent event) {
        var id = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        if (!id.getNamespace().equals(SableHorizon.ID)) return;
        Integer count = LINES.get(id.getPath());
        if (count == null) return;
        if (!Screen.hasShiftDown()) {
            event.getToolTip().add(Component.translatable("sablehorizon.guide.shift").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        for (int line = 1; line <= count; line++) {
            event.getToolTip().add(Component.translatable("sablehorizon.guide." + id.getPath() + "." + line)
                    .withStyle(ChatFormatting.GRAY));
        }
    }
    private ItemGuides() {}
}
