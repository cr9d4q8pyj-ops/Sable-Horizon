package com.vicoleagues.sablehorizon.cockpit;

import net.minecraft.world.level.block.entity.BlockEntity;

/** Stored on the engine, so an absent flag means enabled and a replacement starts enabled. */
public final class EngineControlState {
    private static final String DISABLED="sablehorizon:cockpit_control_disabled";
    public static boolean enabled(BlockEntity engine){return !engine.getPersistentData().getBoolean(DISABLED);}
    public static void enabled(BlockEntity engine,boolean enabled){
        if(enabled)engine.getPersistentData().remove(DISABLED);
        else engine.getPersistentData().putBoolean(DISABLED,true);
        engine.setChanged();
    }
    private EngineControlState() {}
}
