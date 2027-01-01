package com.vicoleagues.sablehorizon.cockpit;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** Small display snapshot; it carries no engine references or control authority. */
public record CockpitTelemetry(String state, int detected, int controlled, int busy, int shortages, boolean markerReference) {
    public static final CockpitTelemetry INITIAL = new CockpitTelemetry("WAITING", 0, 0, 0, 0, false);
    /** Display activity is derived only from the synchronized snapshot.
     * A connected, spinning shaft alone does not mean the aircraft is applying thrust. */
    public boolean working() {
        return controlled>0 && ("CONTROLLED".equals(state) || "HOLDING".equals(state)
                || "RAIL_FORWARD".equals(state) || "RAIL_REVERSE".equals(state));
    }
    public void write(CompoundTag root) {
        var tag = new CompoundTag();
        tag.putString("State", state); tag.putInt("Detected", detected);
        tag.putInt("Controlled", controlled); tag.putInt("Busy", busy);
        tag.putInt("Shortages", shortages);
        tag.putBoolean("MarkerReference", markerReference);
        root.put("HorizonGoggles", tag);
    }
    public static CockpitTelemetry read(CompoundTag root) {
        if (!root.contains("HorizonGoggles")) return INITIAL;
        var tag = root.getCompound("HorizonGoggles");
        return new CockpitTelemetry(tag.getString("State"), clamp(tag.getInt("Detected")), clamp(tag.getInt("Controlled")), clamp(tag.getInt("Busy")),
                tag.getInt("Shortages") & ((1 << ThrustFeedback.Hint.values().length) - 1), tag.getBoolean("MarkerReference"));
    }
    private static int clamp(int count) { return Math.clamp(count, 0, 128); }
    public boolean append(List<Component> tooltip) {
        GoggleTooltip.add(tooltip,Component.translatable("block.sablehorizon.blaze_cockpit").withStyle(ChatFormatting.GOLD));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.state", Component.translatable("sablehorizon.cockpit.state." + state)).withStyle(ChatFormatting.GRAY));
        if (state.startsWith("RAIL_")) {
            GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.rail.goggles",controlled,detected)
                    .withStyle(working()?ChatFormatting.AQUA:ChatFormatting.GRAY));
            return true;
        }
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.detected", detected).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.controlled", controlled).withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.busy", busy).withStyle(ChatFormatting.GRAY));
        if (shortages != 0) {
            String reference = markerReference ? "marker" : "cockpit";
            GoggleTooltip.add(tooltip, Component.translatable("sablehorizon.shortage." + reference).withStyle(ChatFormatting.GOLD));
            for (var hint : ThrustFeedback.Hint.values()) {
                if ((shortages & hint.bit()) != 0) {
                    String key = "sablehorizon.shortage." + hint.name().toLowerCase(java.util.Locale.ROOT);
                    GoggleTooltip.add(tooltip, Component.translatable(key).withStyle(ChatFormatting.YELLOW));
                }
            }
        }
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove").withStyle(ChatFormatting.GRAY));
        return true;
    }
}
