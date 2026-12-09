package com.vicoleagues.sablehorizon.navigation;

/** Navigation requests, in blocks/s and blocks/s²; never grants extra engine force. */
public final class FlightLimits {
    public static final double MIN_SPEED=0.1,MAX_SPEED=128;
    public static final double DEFAULT_SPEED=6,DEFAULT_ACCELERATION=5;
    public static void check(double speed,double acceleration){
        if(!Double.isFinite(speed)||speed<0.1||speed>128)throw new IllegalArgumentException("最高航速需为 0.1–128 格/秒");
        if(!Double.isFinite(acceleration)||acceleration<0.1||acceleration>32)throw new IllegalArgumentException("最大加速度需为 0.1–32 格/秒²");
    }
    private FlightLimits(){}
}
