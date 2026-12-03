package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.navigation.NavigationPidSettings;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** A cockpit-local override survives a rebind and optional flight-control removal. */
public final class CockpitTuning {
    private NavigationPidSettings override;

    public NavigationPidSettings effective(NavigationPidSettings routeSettings) {
        return override == null ? routeSettings : override;
    }

    public String source(boolean bound) {
        return override!=null?"cockpit":bound?"schedule":"default";
    }

    public void set(NavigationPidSettings settings) {
        override = java.util.Objects.requireNonNull(settings);
    }

    public void save(CompoundTag tag) {
        if (override != null) tag.put("HorizonCockpitPD", override.save());
    }

    public void load(CompoundTag tag) {
        override = null;
        if (!tag.contains("HorizonCockpitPD", Tag.TAG_COMPOUND)) return;
        try {
            override = NavigationPidSettings.load(tag.getCompound("HorizonCockpitPD"));
        } catch (IllegalArgumentException invalid) {
            com.vicoleagues.sablehorizon.SableHorizon.LOG.warn("Ignored invalid cockpit PD settings");
        }
    }
}
