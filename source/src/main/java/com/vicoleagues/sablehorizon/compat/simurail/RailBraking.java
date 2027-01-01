package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.navigation.RailProfile;

/** All speeds in blocks/s and distances measured along track from the leading axle.
 * A target is approached under shaft power. Only the physical brakes can stop the train. */
public final class RailBraking {
    private RailBraking() {}
    // Direct-drive Create motors stop at 256 RPM. External power still passes through
    // the clutch, which can only reduce the actual signed input.
    public static final int MOTOR_RPM=256;
    public static final double STANDARD_FACTOR=.25;
    public static double top(double factor){
        return Double.isFinite(factor) && factor>0 ? factor*MOTOR_RPM : 0;
    }
    public static double perUnit(double factor){return top(factor)>0 ? 1.125/factor : 0;}
    public static int traction(double speed,double factor){
        if(!(speed>0) || top(factor)==0)return 0;
        // A loaded workshop train makes about .222 blocks/s per RPM on the stock .25 drive.
        return Math.clamp((int)Math.floor(speed*perUnit(factor)),1,MOTOR_RPM);
    }
    public static double lead(double speed) {
        return Double.isFinite(speed) && speed>=0 ? .22+speed*.35+speed*speed/4 : Double.POSITIVE_INFINITY;
    }
    // Keep the old low-speed reserve. Above it, leave room for the softest selectable curve.
    public static double reserve(double speed){
        return speed<=6?lead(speed):Math.max(lead(speed),.22+speed*.4+speed*speed/2.1);
    }
    /** A booked automatic stop already plans for its own service brake.
     * Keep an independent emergency stop before the buffer. The reservation
     * horizon protects other trains and must not cancel a valid schedule. */
    public static double bufferDistance(double speed,boolean automatic){
        double braking=automatic?lead(speed):reserve(speed);
        return Math.max(Math.max(8,4+speed*1.25),speed>6?4+braking:0);
    }
    public static double critical(double factor,double curvature) {
        if(!Double.isFinite(factor) || factor<0 || !Double.isFinite(curvature))return 0;
        return Math.abs(curvature)<=1.e-6?Double.POSITIVE_INFINITY:Math.sqrt(factor/Math.abs(curvature));
    }
    public static double approach(double target,double distance,double rate){
        return Math.sqrt(target*target+2*rate*Math.max(0,distance));
    }

    static double stoppingLimit(double distance,RailProfile profile){
        if(distance<=.22)return 0;
        double cap=approach(0,distance-.2,profile.brakingRate());
        return distance<1.2?Math.min(cap,.68):cap;
    }
    public static int rpm(double distance, double speed, double limit) {
        return rpm(distance,speed,limit,RailProfile.LEGACY);
    }

    public static int rpm(double distance,double speed,double limit,RailProfile profile) {
        return rpm(distance,speed,limit,profile,STANDARD_FACTOR);
    }
    public static int rpm(double distance,double speed,double limit,RailProfile profile,double factor) {
        if(!Double.isFinite(distance) || !Double.isFinite(speed) || !Double.isFinite(limit)
                || speed<0 || limit<=0 || distance<=.22) return 0;
        // The trial bogeys deliver ~0.222 blocks/s per RPM. Slow well before reaching the mark,
        // creep through the last metre and brake if gravity or a heavier consist pushes us faster.
        double permitted=Math.min(Math.min(limit,Math.min(top(factor),profile.cruiseSpeed())),stoppingLimit(distance,profile));
        if (speed>permitted+.35) return 0;
        return traction(permitted,factor);
    }
}
