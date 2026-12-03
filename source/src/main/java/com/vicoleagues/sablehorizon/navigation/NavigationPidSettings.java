package com.vicoleagues.sablehorizon.navigation;

import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Per-schedule height, velocity, heading and attitude tuning; internal position trim is bounded. */
public record NavigationPidSettings(Gains altitude, Gains speed, Gains tilt, Gains heading) {
    public static final double MAX_GAIN = 100;
    public static final int LOOP_COUNT = 4, TERM_COUNT = 2;
    public static final NavigationPidSettings DEFAULT = new NavigationPidSettings(
            new Gains(1.6, 0.4, 0), new Gains(3, 0, 0),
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
        Objects.requireNonNull(altitude); Objects.requireNonNull(speed);
        Objects.requireNonNull(tilt); Objects.requireNonNull(heading);
        // Small bounded position trim is internal. Only P and D are user-adjustable.
        altitude = new Gains(altitude.p(), altitude.p() == 0 ? 0 : 0.4, altitude.d());
        speed = new Gains(speed.p(), 0, speed.d());
        tilt = new Gains(tilt.p(), 0, tilt.d());
        heading = new Gains(heading.p(), 0, heading.d());
    }
    public Gains loop(int index) {
        return switch (index) {
            case 0 -> altitude; case 1 -> speed; case 2 -> heading; case 3 -> tilt;
            default -> throw new IllegalArgumentException("未知 PID 控制组");
        };
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("ControlVersion", 1);
        tag.put("Altitude", altitude.save()); tag.put("Speed", speed.save());
        tag.put("Tilt", tilt.save()); tag.put("Heading", heading.save());
        return tag;
    }
    public static NavigationPidSettings load(CompoundTag tag) {
        // An absent settings compound is the legacy route format, not zero gains.
        if (tag.isEmpty()) return DEFAULT;
        boolean legacy = !tag.contains("ControlVersion");
        if (!legacy && tag.getInt("ControlVersion") != 1)
            throw new IllegalArgumentException("未知控制参数版本");
        Gains altitude = Gains.load(tag.getCompound("Altitude"));
        Gains tilt = Gains.load(tag.getCompound("Tilt"));
        Gains heading = Gains.load(tag.getCompound("Heading"));
        Gains speed;
        if (legacy) {
            // Old Horizontal gains controlled position, so they cannot tune velocity.
            Gains.load(tag.getCompound("Horizontal"));
            speed = DEFAULT.speed();
        } else speed = Gains.load(tag.getCompound("Speed"));
        return new NavigationPidSettings(altitude, speed, tilt, heading);
    }
    public static NavigationPidSettings parse(String text) {
        String[] fields = text.split(",", -1);
        if (fields.length != LOOP_COUNT * TERM_COUNT) throw new IllegalArgumentException("需要四组完整的 P/D 参数");
        var gains = new Gains[LOOP_COUNT];
        for (int row = 0; row < LOOP_COUNT; row++) {
            int offset = row * TERM_COUNT;
            gains[row] = new Gains(Double.parseDouble(fields[offset]), 0, Double.parseDouble(fields[offset + 1]));
        }
        return new NavigationPidSettings(gains[0], gains[1], gains[3], gains[2]);
    }
}
