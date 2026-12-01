package com.vicoleagues.sablehorizon.compat;

/** Contains no Minecraft/Sable types: safe during early mixin discovery. */
public final class CompatibilityGate {
    public static volatile boolean available;
    public static volatile String reason = "compatibility check has not completed";
    public static volatile boolean simurailAvailable;
    public static volatile String simurailReason = "Simurail is absent or has not been checked";
    private CompatibilityGate() {}
}
