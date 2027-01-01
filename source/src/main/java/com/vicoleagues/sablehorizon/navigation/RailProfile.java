package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;

/** Integer tenths in the cab and on the wire. No client-provided velocity or force. */
public record RailProfile(int cruise, int acceleration, int brake, int assistance, int margin) {
    public static final int MIN=10, MAX=9999, UNLIMITED=0x3fff, SAFE=0, NORMAL=1, EXPERT=2;
    public static final RailProfile LEGACY=new RailProfile(58,0,0,NORMAL,75);

    public RailProfile {
        if(!valid(cruise) || acceleration<0 || acceleration>3 || brake<0 || brake>3
                || assistance<SAFE || assistance>EXPERT || margin<50 || margin>95)
            throw new IllegalStateException("sablehorizon.rail.input");
    }

    public static boolean valid(int n){return n==UNLIMITED || n>=MIN && n<=MAX;}
    public boolean unlimited(){return cruise==UNLIMITED;}

    // Retain the original low 21 bits verbatim. The six extra bits belong only to cruise.
    public int pack(){return (cruise&255) | acceleration<<8 | brake<<10 | assistance<<12 | margin<<14 | (cruise>>>8)<<21;}
    public static RailProfile unpack(int bits) {
        if((bits>>>27)!=0)throw new IllegalStateException("sablehorizon.rail.input");
        return new RailProfile((bits&255) | (bits>>>21)<<8,bits>>8&3,bits>>10&3,bits>>12&3,bits>>14&127);
    }
    public static RailProfile read(CompoundTag data) {
        if(data.isEmpty())return LEGACY;
        return new RailProfile(data.getInt("Cruise"),data.getInt("Acceleration"),data.getInt("Brake"),
                data.getInt("Assistance"),data.getInt("Margin"));
    }
    public CompoundTag save() {
        var data=new CompoundTag();
        data.putInt("Cruise",cruise);
        data.putInt("Acceleration",acceleration);
        data.putInt("Brake",brake);
        data.putInt("Assistance",assistance);
        data.putInt("Margin",margin);
        return data;
    }

    /** Raw request only. Server commands and instruments intersect it with the physical drive. */
    public double cruiseSpeed(){return unlimited()?Double.POSITIVE_INFINITY:cruise/10.0;}
    public double legSpeed(CompoundTag leg){
        int limit=leg.getInt("LegSpeed");
        if(limit==0)return cruiseSpeed();
        if(limit<MIN || limit>MAX)throw new IllegalStateException("sablehorizon.rail.input");
        return Math.min(cruiseSpeed(),limit/10.0);
    }
    public double accelerationRate(){
        return switch(acceleration){case 1->.8;case 2->1.6;case 3->2.8;default->Double.POSITIVE_INFINITY;};
    }
    public double brakingRate(){
        return switch(brake){case 1->1.05;case 2->1.4;case 3->1.85;default->1.6;};
    }
    public boolean protect(boolean automatic){return automatic || assistance==SAFE;}
    public double safeRatio(){return margin/100.0;}
}
