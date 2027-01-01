package com.vicoleagues.sablehorizon.airport;

/** Short-lived references in world coordinates, never a force or a saved input. */
public record FlightOrder(Mode mode, double course, double speed, double height, double climb, double turn, double remaining) {
    public static final double MIN_CRUISE_RATIO=1.13;
    // Above this ratio we clean up the wing and allow extra braking distance.
    public static final double FAST_RATIO=1.38;
    public enum Mode { STOP, TAXI, ROLLOUT, ROLL, CLIMB, AIR, FINAL, FLARE, GLIDE }
    public FlightOrder(Mode mode,double course,double speed,double height,double climb,double turn){
        this(mode,course,speed,height,climb,turn,0);
    }
    public FlightOrder {
        if(mode==null || !Double.isFinite(course+speed+height+climb+turn+remaining) || remaining<0 || speed<0)
            throw new IllegalArgumentException("无效航班指令");
    }
    public static FlightOrder brake(double course){return new FlightOrder(Mode.STOP,course,0,0,0,0);}
    public static FlightOrder taxi(double course,double speed,double rate){
        return new FlightOrder(Mode.TAXI,course,speed,0,0,rate);
    }
}
