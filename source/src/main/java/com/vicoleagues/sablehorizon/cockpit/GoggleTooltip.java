package com.vicoleagues.sablehorizon.cockpit;

import com.simibubi.create.foundation.utility.CreateLang;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

/** Use Create's font-aware icon gutter instead of placing text under its goggles icon. */
final class GoggleTooltip {
    static void add(List<Component> tooltip,Component line){
        if(FMLEnvironment.dist==Dist.CLIENT)CreateLang.builder().add(line).forGoggles(tooltip);
        else tooltip.add(Component.literal("    ").append(line)); // Server-side diagnostics must not access a client font.
    }
    private GoggleTooltip(){}
}
