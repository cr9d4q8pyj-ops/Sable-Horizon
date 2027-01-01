package com.vicoleagues.sablehorizon.gametest;

/**
 * A recording of keyboard and wheel positions, for tests only. Elapsed ticks
 * are the sole input. There is no access to the aircraft or the physics engine.
 */
public final class ManualCircuit {
    public static final int FINISH=845;
    public static int keys(int t){
        int keys=t<20?0:t<708?1:2;
        if(t>=120&&t<132)keys|=32;  // rotate
        if(t>=210&&t<250)keys|=8|128;
        if(t>=427&&t<475)keys|=4;
        if(t>=276&&t<291 || t>=354&&t<368 || t>=715&&t<727)keys|=32;
        return keys;
    }
    public static int power(int t){return t<406?100:t<480?65:40;}
    private ManualCircuit(){}
}
