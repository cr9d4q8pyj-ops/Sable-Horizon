package com.vicoleagues.sablehorizon.navigation;

/** Settings in blocks/s and blocks/s². MAX is a mode. Never pass it as a target velocity. */
public final class FlightLimits {
    public static final double MIN_SPEED=.1,MAX_SPEED=9999.9,UNLIMITED=-1;
    public static final double TURN_ROOM=85;
    public static final double DEFAULT_SPEED=6,DEFAULT_ACCELERATION=5;
    public static boolean valid(double speed){return speed==UNLIMITED || speed>=MIN_SPEED && speed<=MAX_SPEED;}
    public static double parse(String text){
        if("MAX".equalsIgnoreCase(text))return UNLIMITED;
        double requested=Double.parseDouble(text);
        if(!valid(requested) || requested==UNLIMITED)throw new NumberFormatException("航速请输入正数或 MAX");
        return requested;
    }
    public static String display(double speed){
        return speed==UNLIMITED?"MAX":java.math.BigDecimal.valueOf(speed).stripTrailingZeros().toPlainString();
    }
    public static double cap(double setting,double available){
        return setting==UNLIMITED?available:Math.min(setting,available);
    }
    /** Maximum speed that fits a tangent turn within the available room. The
     * 21° planning bank leaves authority for track corrections and wind. */
    public static double turnSpeed(double reference,double angle,double room){
        if(angle<.025)return Double.POSITIVE_INFINITY;
        double radius=room/Math.tan(.5*Math.min(Math.PI-.001,angle));
        return Math.max(reference*1.24,Math.sqrt(9.81*Math.tan(Math.toRadians(21))*radius));
    }
    public static void check(double speed,double acceleration){
        if(!valid(speed))throw new IllegalArgumentException("航速需为 0.1–9999.9 格/秒或 MAX");
        if(!Double.isFinite(acceleration)||acceleration<0.1||acceleration>32)throw new IllegalArgumentException("最大加速度需为 0.1–32 格/秒²");
    }
    private FlightLimits(){}
}
