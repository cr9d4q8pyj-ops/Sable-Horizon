package com.vicoleagues.sablehorizon.aero;

import net.minecraft.util.StringRepresentable;
import net.minecraft.network.chat.Component;

/** One mounting height and one hard stop so existing builds can mix tyre diameters. */
public enum GearSize implements StringRepresentable {
    SMALL("small",4,2), MEDIUM("medium",5,3), LARGE("large",7,4);

    private final String id;
    private final int radius, travel;
    GearSize(String id,int radius,int travel){this.id=id;this.radius=radius;this.travel=travel;}
    @Override public String getSerializedName(){return id;}
    public double radius(){return radius/16.0;}
    public double travel(){return travel/16.0;}
    public Component title(){return Component.translatable("sablehorizon.gear."+id);}
    public GearSize next(){return switch(this){case SMALL->MEDIUM;case MEDIUM->LARGE;case LARGE->SMALL;};}

    /** Spring and compression / rebound damping. Each strut only pushes, and only within
     * its stroke. Sable resolves the remaining load at the mechanical stop (gap = 0).
     * Rate scales with aircraft weight per wheel rather than a particular airframe mass. */
    public double support(double gap,double vertical,double gravity,double dt){
        if(!Double.isFinite(gap+vertical+gravity+dt) || gap>=travel() || gap<=.001 || dt<=0 || gravity<=0)return 0;
        double compression=Math.clamp(1-gap/travel(),0,1);
        double stiffness=.50*gravity/travel();
        double damping=Math.min(.75/dt,2*Math.sqrt(stiffness)*1.18);
        double accel=.50*gravity*compression - damping*vertical*Math.min(1,compression*4);
        // A progressive bumper slows the last part of compression. Keep
        // the free half of the stroke and the static centre height unchanged.
        double bumper=Math.max(0,(compression-.55)/.45);
        accel+=.48*gravity*bumper*bumper;
        // The mechanical stop takes over the final 1/64 block. Avoid preloading
        // a rigid contact twice when parked, or kicking the nose on rotation.
        // Check valve opens on extension. The strut absorbs downward motion,
        // without launching a lightly loaded nose wheel during takeoff.
        double active=Math.min(1,gap*64)*Math.clamp(-vertical*4,0,1);
        return Math.clamp(accel,0,gravity*4)*active;
    }
}
