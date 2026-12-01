package com.vicoleagues.sablehorizon.cockpit;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** Small display snapshot; it carries no engine references or control authority. */
public record CockpitTelemetry(String state, int detected, int controlled, int busy) {
    public static final CockpitTelemetry INITIAL = new CockpitTelemetry("WAITING", 0, 0, 0);
    public void write(CompoundTag root) {
        var tag = new CompoundTag();
        tag.putString("State", state); tag.putInt("Detected", detected);
        tag.putInt("Controlled", controlled); tag.putInt("Busy", busy);
        root.put("HorizonGoggles", tag);
    }
    public static CockpitTelemetry read(CompoundTag root) {
        if (!root.contains("HorizonGoggles")) return INITIAL;
        var tag = root.getCompound("HorizonGoggles");
        return new CockpitTelemetry(tag.getString("State"), clamp(tag.getInt("Detected")), clamp(tag.getInt("Controlled")), clamp(tag.getInt("Busy")));
    }
    private static int clamp(int count) { return Math.clamp(count, 0, 128); }
    public boolean append(List<Component> tooltip) {
        GoggleTooltip.add(tooltip,Component.translatable("block.sablehorizon.blaze_cockpit").withStyle(ChatFormatting.GOLD));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.state", Component.translatable("sablehorizon.cockpit.state." + state)).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.detected", detected).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.controlled", controlled).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.busy", busy).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove").withStyle(ChatFormatting.GRAY));
        return true;
    }
}
