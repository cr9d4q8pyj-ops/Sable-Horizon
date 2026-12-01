package com.vicoleagues.sablehorizon.navigation;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Pure feedback calculation shared by the flight adapter and numerical verification. */
public final class HoverGuidance {
    public record Demand(Vector3d force,Vector3d torque) {}
    private final Vector3d target=new Vector3d();
    private final NavigationPid xPid=new NavigationPid(),yPid=new NavigationPid(),zPid=new NavigationPid();
    private final AttitudeGuidance stabilization=new AttitudeGuidance();
    private NavigationPidSettings pid=NavigationPidSettings.DEFAULT;
    private final Quaterniond attitude=new Quaterniond();
    private double maxSpeed=FlightLimits.DEFAULT_SPEED,maxAcceleration=FlightLimits.DEFAULT_ACCELERATION;
    public void limits(double speed,double acceleration){FlightLimits.check(speed,acceleration);maxSpeed=speed;maxAcceleration=acceleration;}
    public void pid(NavigationPidSettings settings){
        java.util.Objects.requireNonNull(settings);
        if(!pid.equals(settings)){pid=settings;resetPosition();stabilization.reset();}
    }
    private void resetPosition(){xPid.reset();yPid.reset();zPid.reset();}
    public void target(Vector3dc position,Quaterniondc orientation) {
        if(!position.isFinite()||!Double.isFinite(orientation.lengthSquared())||orientation.lengthSquared()<0.5)throw new IllegalArgumentException("无效导航目标");
        if(target.distanceSquared(position)>1e-8)resetPosition();
        var normalized=new Quaterniond(orientation).normalize();
        if(Math.abs(attitude.dot(normalized))<1-1e-10)stabilization.reset();
        target.set(position);attitude.set(normalized);
    }
    public Demand compute(Vector3dc position,Vector3dc velocity,Quaterniondc rotation,Vector3dc omega,
            double mass,Matrix3dc localInertia,Vector3dc gravity,double step) {
        if(!Double.isFinite(mass)||mass<=0)throw new IllegalStateException("无效载具质量");
        var attitudeControl=stabilization.compute(rotation,attitude,omega,velocity,pid,step);
        Vector3d error=new Vector3d(target).sub(position);
        // Start braking before the waypoint, especially with high speed / gentle acceleration.
        double brakingSpeed=Math.sqrt(2*maxAcceleration*error.length());
        double speedLimit=Math.min(maxSpeed,brakingSpeed);
        boolean near=error.lengthSquared()<4;
        boolean horizontalIntegral=near&&attitudeControl.translationScale()>0.99;
        Vector3d desiredVelocity=new Vector3d(
                xPid.update(error.x,velocity.x(),step,pid.horizontal(),speedLimit,0.5,horizontalIntegral),
                yPid.update(error.y,velocity.y(),step,pid.altitude(),speedLimit,0.5,near),
                zPid.update(error.z,velocity.z(),step,pid.horizontal(),speedLimit,0.5,horizontalIntegral));
        limit(desiredVelocity,speedLimit);
        desiredVelocity.x*=attitudeControl.translationScale();desiredVelocity.z*=attitudeControl.translationScale();
        Vector3d acceleration=desiredVelocity.sub(velocity).mul(3);limit(acceleration,maxAcceleration);
        Vector3d force=acceleration.sub(gravity).mul(mass);limit(force,1e8);
        Vector3d angularAcceleration=attitudeControl.angularAcceleration();
        Matrix3d basis=new Matrix3d().rotation(rotation);
        Matrix3d inertia=new Matrix3d(basis).mul(localInertia).mul(new Matrix3d(basis).transpose());
        Vector3d torque=inertia.transform(angularAcceleration,new Vector3d())
                .add(new Vector3d(omega).cross(inertia.transform(omega,new Vector3d())));limit(torque,1e8);
        if(!force.isFinite()||!torque.isFinite())throw new IllegalStateException("导航控制量无效");
        return new Demand(force,torque);
    }
    private static void limit(Vector3d vector,double maximum) { double length=vector.length();if(length>maximum)vector.mul(maximum/length); }
}
