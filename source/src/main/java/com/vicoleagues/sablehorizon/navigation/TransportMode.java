package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import net.minecraft.nbt.CompoundTag;

/** Stable names in saved data and menu packets. Hover operations remain exclusive to airships. */
public enum TransportMode {
    AIRSHIP("airship","飞艇"), AIRPLANE("airplane","飞机"), RAIL("rail","铁道");

    public static final String KEY = "HorizonTransport";
    public final String id;
    public final String label;

    TransportMode(String id, String label) { this.id=id; this.label=label; }

    public void save(CompoundTag out) { out.putString(KEY,id); }
    public static TransportMode load(CompoundTag tag) {
        for (var mode : values()) if (mode.id.equals(tag.getString(KEY))) return mode;
        return AIRSHIP; // 0.8.0
    }
    public static TransportMode selection(String id) {
        for (var mode : values()) if (mode.id.equals(id)) {
            if (mode==RAIL && !CompatibilityGate.simurailAvailable)
                throw new IllegalStateException("请安装兼容的模拟铁道");
            return mode;
        }
        throw new IllegalArgumentException("未知交通模式");
    }

    public void requireAirship() {
        if (this==AIRPLANE) throw new IllegalStateException("飞机使用跑道航班，不支持飞艇悬停");
        if (this!=AIRSHIP) throw new IllegalStateException("铁道模式请使用转向架编组和驾驶室，不支持飞艇航线");
    }
}
