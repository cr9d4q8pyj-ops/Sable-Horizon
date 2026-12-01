package com.vicoleagues.sablehorizon.navigation;

import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Per-schedule outer-loop gains. Radians and seconds are used by attitude loops. */
public record NavigationPidSettings(Gains altitude, Gains horizontal, Gains tilt, Gains heading) {
    public static final double MAX_GAIN = 100;
    public static final int LOOP_COUNT = 4, TERM_COUNT = 3;
    public static final NavigationPidSettings DEFAULT = new NavigationPidSettings(
            new Gains(1.6, 0.4, 0), new Gains(1.6, 0.4, 0),
            new Gains(2, 0, 0), new Gains(1.2, 0, 0));

    public record Gains(double p, double i, double d) {
        public Gains { check(p); check(i); check(d); }
        private static void check(double value) {
            if (!Double.isFinite(value) || value < 0 || value > MAX_GAIN)
                throw new IllegalArgumentException("PID 参数必须为 0–100 的有限数值");
        }
        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putDouble("P", p); tag.putDouble("I", i); tag.putDouble("D", d);
            return tag;
        }
        static Gains load(CompoundTag tag) {
            for (String key : new String[]{"P", "I", "D"})
                if (!tag.contains(key, Tag.TAG_ANY_NUMERIC)) throw new IllegalArgumentException("PID 参数不完整");
            return new Gains(tag.getDouble("P"), tag.getDouble("I"), tag.getDouble("D"));
        }
    }

    public NavigationPidSettings {
        Objects.requireNonNull(altitude); Objects.requireNonNull(horizontal);
        Objects.requireNonNull(tilt); Objects.requireNonNull(heading);
    }
    public Gains loop(int index) {
        return switch (index) {
            case 0 -> altitude; case 1 -> horizontal; case 2 -> tilt; case 3 -> heading;
            default -> throw new IllegalArgumentException("未知 PID 控制组");
        };
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.put("Altitude", altitude.save()); tag.put("Horizontal", horizontal.save());
        tag.put("Tilt", tilt.save()); tag.put("Heading", heading.save());
        return tag;
    }
    public static NavigationPidSettings load(CompoundTag tag) {
        // An absent settings compound is the legacy route format, not zero gains.
        if (tag.isEmpty()) return DEFAULT;
        return new NavigationPidSettings(Gains.load(tag.getCompound("Altitude")), Gains.load(tag.getCompound("Horizontal")),
                Gains.load(tag.getCompound("Tilt")), Gains.load(tag.getCompound("Heading")));
    }
    public static NavigationPidSettings parse(String text) {
        String[] fields = text.split(",", -1);
        if (fields.length != LOOP_COUNT * TERM_COUNT) throw new IllegalArgumentException("需要四组完整的 P/I/D 参数");
        var gains = new Gains[LOOP_COUNT];
        for (int row = 0; row < LOOP_COUNT; row++) {
            int offset = row * TERM_COUNT;
            gains[row] = new Gains(Double.parseDouble(fields[offset]), Double.parseDouble(fields[offset + 1]), Double.parseDouble(fields[offset + 2]));
        }
        return new NavigationPidSettings(gains[0], gains[1], gains[2], gains[3]);
    }
}
