package com.vicoleagues.sablehorizon.cockpit;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** No Flight Control classes in this entry point: the dependency remains optional. */
public final class EngineControlHooks {
    private static final ResourceLocation TOOL=ResourceLocation.fromNamespaceAndPath("create_flight_control","flight_control_tool_gun");
    public static void rightClick(PlayerInteractEvent.RightClickBlock event){
        var stack=event.getItemStack();
        if(stack.is(CockpitContent.LINKER.get())){
            EngineLinker.click(event);
            return;
        }
        if(stack.isEmpty())stack=event.getEntity().getItemInHand(event.getHand()==InteractionHand.MAIN_HAND?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND);
        if(!TOOL.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))||!CockpitContent.flightAvailable())return;
        FlightAdapter.rightClick(event,stack);
    }
    public static void tooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event){
        if(TOOL.equals(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem())))
            event.getToolTip().add(net.minecraft.network.chat.Component.translatable("sablehorizon.engine.tool_hint").withStyle(net.minecraft.ChatFormatting.AQUA));
    }
    private EngineControlHooks() {}
}
