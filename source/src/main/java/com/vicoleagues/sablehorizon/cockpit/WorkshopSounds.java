package com.vicoleagues.sablehorizon.cockpit;

import net.minecraft.world.level.block.SoundType;
import static net.minecraft.world.level.block.SoundType.*;

/** The case supplies the fastening sounds. Feet and impacts hear the top surface. */
public final class WorkshopSounds {
    private WorkshopSounds() {}
    private static SoundType surface(SoundType caseType,SoundType surface,float volume,float pitch){
        return new SoundType(volume,pitch,caseType.getBreakSound(),surface.getStepSound(),
                caseType.getPlaceSound(),surface.getHitSound(),surface.getFallSound());
    }

    // METAL aliases the same stone clips as STONE on 1.21.1, including footsteps.
    public static final SoundType MOTOR=surface(NETHERITE_BLOCK,HEAVY_CORE,.90f,1.05f);
    public static final SoundType CAB=surface(COPPER,NETHERITE_BLOCK,.85f,.88f);
    public static final SoundType STATION=surface(COPPER_GRATE,COPPER_GRATE,.85f,.92f);
    public static final SoundType RADAR=surface(WOOD,COPPER,.78f,1.06f);
    public static final SoundType GAUGE=surface(LANTERN,COPPER,.65f,1.12f);
    public static final SoundType CONTROLS=surface(COPPER_BULB,WOOD,.70f,1.18f);
    public static final SoundType WING=surface(WOOL,WOOL,.82f,.92f);
    public static final SoundType HINGE=surface(BAMBOO_WOOD,WOOL,.7f,1.15f);
    public static final SoundType WHEEL=surface(CHAIN,WOOL,.72f,.82f);
}
