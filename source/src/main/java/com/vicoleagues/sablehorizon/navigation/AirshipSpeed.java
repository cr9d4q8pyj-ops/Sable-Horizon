package com.vicoleagues.sablehorizon.navigation;

/** The same half-acceleration planning budget as HoverGuidance. Times in seconds.
 * Horizon includes a scan interval, the controller ramp and a small hull clearance. */
public final class AirshipSpeed {
    private AirshipSpeed(){}
    private static final double REACTION=.85, GAP=4;
    public static double distance(double velocity,double acceleration){
        return GAP+REACTION*velocity+velocity*velocity/acceleration;
    }
    public static double safe(double distance,double acceleration){
        double loss=REACTION*acceleration*.5;
        return Math.sqrt(loss*loss+acceleration*Math.max(0,distance-GAP))-loss;
    }
    public static double horizon(double setting,double current,double acceleration){
        // Grow with the actual hull, even if the pilot reduces the command on the move.
        double next=FlightLimits.cap(setting,current+Math.max(2,acceleration*1.5));
        return Math.max(12,distance(Math.max(current,next),acceleration));
    }
    public static double command(double setting,double current,double acceleration){
        return FlightLimits.cap(setting,current+Math.max(4,acceleration*2));
    }
}
