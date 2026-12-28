package com.vicoleagues.sablehorizon.navigation;

import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Concurrent world-frame tilt and yaw control with continuous maneuver authority. */
public final class AttitudeGuidance {
    public static final double YAW_RESPONSE = 3;
    public static final double MAX_YAW_RATE=Math.toRadians(30),MAX_TILT_RATE=Math.toRadians(45);
    public static final double MAX_YAW_ACCELERATION=0.7,MAX_TILT_ACCELERATION=1.5;
    private final NavigationPid tiltX=new NavigationPid(),tiltY=new NavigationPid(),tiltZ=new NavigationPid(),heading=new NavigationPid();
    public record Control(Vector3d angularAcceleration,double translationScale,double tiltAngle,double yawError){}
    public void reset(){tiltX.reset();tiltY.reset();tiltZ.reset();heading.reset();}
    public Control compute(Quaterniondc rotation,Quaterniondc target,Vector3dc omega,Vector3dc velocity,NavigationPidSettings pid,double step){
        if(!omega.isFinite()||!velocity.isFinite()||!Double.isFinite(rotation.lengthSquared())||rotation.lengthSquared()<0.5)
            throw new IllegalStateException("无效姿态测量");
        var currentUp=rotation.transform(new Vector3d(0,1,0)).normalize();
        var goalUp=target.transform(new Vector3d(0,1,0)).normalize();
        var tiltAxis=currentUp.cross(goalUp,new Vector3d());
        double sine=tiltAxis.length(),cosine=Math.clamp(currentUp.dot(goalUp),-1,1);
        double tilt=Math.atan2(sine,cosine);
        if(sine>1e-9)tiltAxis.div(sine);
        else if(cosine<0)rotation.transform(new Vector3d(1,0,0),tiltAxis).normalize();
        else tiltAxis.zero();
        double yawRate=omega.dot(goalUp);
        var tiltRate=new Vector3d(omega).fma(-yawRate,goalUp);
        var tiltError=tiltAxis.mul(tilt);
        boolean integrateTilt=tilt<Math.toRadians(30);
        var desiredTiltRate=new Vector3d(
                tiltX.update(tiltError.x,tiltRate.x,step,pid.tilt(),MAX_TILT_RATE,0.35,integrateTilt),
                tiltY.update(tiltError.y,tiltRate.y,step,pid.tilt(),MAX_TILT_RATE,0.35,integrateTilt),
                tiltZ.update(tiltError.z,tiltRate.z,step,pid.tilt(),MAX_TILT_RATE,0.35,integrateTilt));
        desiredTiltRate.fma(-desiredTiltRate.dot(goalUp),goalUp);limit(desiredTiltRate,MAX_TILT_RATE);
        var tiltAcceleration=desiredTiltRate.sub(tiltRate).mul(4);
        limit(tiltAcceleration,MAX_TILT_ACCELERATION);

        var currentForward=rotation.transform(new Vector3d(0,0,1));
        currentForward.fma(-currentForward.dot(goalUp),goalUp);
        var goalForward=target.transform(new Vector3d(0,0,1));
        goalForward.fma(-goalForward.dot(goalUp),goalUp);
        double yawError=0;
        if(currentForward.lengthSquared()>1e-8&&goalForward.lengthSquared()>1e-8){
            currentForward.normalize();goalForward.normalize();
            yawError=Math.atan2(goalUp.dot(currentForward.cross(goalForward,new Vector3d())),Math.clamp(currentForward.dot(goalForward),-1,1));
        }
        // Look ahead while the hull is tipping, so translation yields before a
        // large lean develops. Recovery torque is computed above at full authority.
        var predictedUp = new Vector3d(omega).cross(currentUp).mul(0.25).add(currentUp).normalize();
        double predictedTilt = Math.acos(Math.clamp(predictedUp.dot(goalUp), -1, 1));
        double levelAuthority = 1 - smoothStep(Math.max(tilt, predictedTilt), Math.toRadians(8), Math.toRadians(50));
        double horizontalSpeed = Math.hypot(velocity.x(), velocity.z());
        // Keep steering while accelerating/braking. Large course changes turn more
        // slowly at speed, without the old on/off switch at ten degrees.
        double movingTurn = 1 / (1 + Math.pow(horizontalSpeed / 4, 2));
        double turnAuthority = levelAuthority * (1 - (1 - movingTurn)
                * smoothStep(Math.abs(yawError), Math.toRadians(15), Math.toRadians(90)));
        double yawRequest=heading.update(yawError,yawRate,step,pid.heading(),MAX_YAW_RATE,0.35,
                Math.abs(yawError)<Math.toRadians(30)&&turnAuthority>0.99);
        double desiredYawRate=Math.clamp(yawRequest,-MAX_YAW_RATE,MAX_YAW_RATE)*turnAuthority;
        double yawAcceleration=Math.clamp((desiredYawRate-yawRate)*YAW_RESPONSE,-MAX_YAW_ACCELERATION,MAX_YAW_ACCELERATION);
        var angularAcceleration=tiltAcceleration.fma(yawAcceleration,goalUp);
        double headingAuthority = 1 - smoothStep(Math.abs(yawError), Math.toRadians(15), Math.toRadians(100));
        return new Control(angularAcceleration,Math.min(levelAuthority,headingAuthority),tilt,yawError);
    }
    private static double smoothStep(double value, double low, double high) {
        double fraction = Math.clamp((value - low) / (high - low), 0, 1);
        return fraction * fraction * (3 - 2 * fraction);
    }

    private static void limit(Vector3d vector,double maximum){double n=vector.length();if(n>maximum)vector.mul(maximum/n);}
}
