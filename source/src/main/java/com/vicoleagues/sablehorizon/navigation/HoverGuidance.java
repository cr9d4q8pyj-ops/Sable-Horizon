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
    private final MotionGuard guardX = new MotionGuard(), guardZ = new MotionGuard();

    public int blockedAxes() {
        return (guardX.blocked() ? 1 : 0) | (guardZ.blocked() ? 2 : 0);
    }

    public void velocityCorrection(long tick, Vector3dc measured, Vector3dc physical, Vector3d out) {
        out.set(guardX.correction(tick, measured.x(), physical.x(), maxSpeed),
                measured.y() - physical.y(),
                guardZ.correction(tick, measured.z(), physical.z(), maxSpeed));
    }

    private final AttitudeGuidance stabilization=new AttitudeGuidance();
    private NavigationPidSettings pid=NavigationPidSettings.DEFAULT;
    private static final NavigationPidSettings.Gains HORIZONTAL_POSITION = new NavigationPidSettings.Gains(1.6, 0.4, 0);
    private final Vector3d previousVelocity = new Vector3d();
    private final Vector3d measuredAcceleration = new Vector3d();
    private final Vector3d previousAcceleration = new Vector3d();
    private boolean velocityInitialized;
    private double allocationAuthority = 1;
    private double verticalTrim;
    public double targetHeight(){return target.y;}
    public double verticalTrim(){return verticalTrim;}

    /** Previous native solver result, expressed in one consistent coordinate frame. */
    public void allocation(Vector3dc requestedTorque, Vector3dc allocatedTorque, Matrix3dc localInertia, double step) {
        if (!requestedTorque.isFinite() || !allocatedTorque.isFinite() || !Double.isFinite(step) || step <= 0)
            return;
        Matrix3d inverseInertia = new Matrix3d(localInertia).invert();
        var requested = inverseInertia.transform(new Vector3d(requestedTorque));
        var residual = inverseInertia.transform(new Vector3d(requestedTorque).sub(allocatedTorque));
        if (!requested.isFinite() || !residual.isFinite()) return;
        // Normalize by angular acceleration, so tiny craft and massive airships
        // use the same tolerance. Also catch unwanted torque when target torque is zero.
        double shortage = Math.clamp(Math.max(0, residual.length() - 0.03)
                / Math.max(requested.length(), 0.1), 0, 1);
        // Leave small allocation residuals alone; smoothly unload maneuver demand
        // when the shared engines cannot produce the requested correction torque.
        double targetAuthority = 1 - Math.clamp((shortage - 0.1) / 0.65, 0, 1);
        double tau = targetAuthority < allocationAuthority ? 0.12 : 0.8;
        allocationAuthority += (targetAuthority - allocationAuthority) * (1 - Math.exp(-step / tau));
    }
    private final Quaterniond attitude=new Quaterniond();
    private double maxSpeed=FlightLimits.DEFAULT_SPEED,maxAcceleration=FlightLimits.DEFAULT_ACCELERATION;
    public void limits(double speed,double acceleration){FlightLimits.check(speed,acceleration);if(speed<=0)throw new IllegalArgumentException("实际制导速度必须为正数");maxSpeed=speed;maxAcceleration=acceleration;verticalTrim=Math.clamp(verticalTrim,-maxAcceleration,maxAcceleration);}
    public void pid(NavigationPidSettings settings){
        java.util.Objects.requireNonNull(settings);
        if(!pid.equals(settings)){pid=settings;resetPosition();stabilization.reset();}
    }
    private void resetPosition(){xPid.reset();yPid.reset();zPid.reset();}
    public void target(Vector3dc position,Quaterniondc orientation) {
        if(!position.isFinite()||!Double.isFinite(orientation.lengthSquared())||orientation.lengthSquared()<0.5)throw new IllegalArgumentException("无效导航目标");
        if(Math.abs(target.y-position.y())>1e-8)yPid.reset();
        if(Math.abs(target.x-position.x())+Math.abs(target.z-position.z())>1e-8){xPid.reset();zPid.reset();}
        var normalized=new Quaterniond(orientation).normalize();
        if(Math.abs(attitude.dot(normalized))<1-1e-10)stabilization.reset();
        target.set(position);attitude.set(normalized);
    }
    public Demand compute(Vector3dc position,Vector3dc velocity,Quaterniondc rotation,Vector3dc omega,
            double mass,Matrix3dc localInertia,Vector3dc gravity,double step) {
        return compute(position, velocity, rotation, omega, mass, localInertia, gravity, step, new Vector3d());
    }
    public Demand compute(Vector3dc position,Vector3dc velocity,Quaterniondc rotation,Vector3dc omega,
            double mass,Matrix3dc localInertia,Vector3dc gravity,double step,Vector3dc cockpitOffset) {
        return compute(position, velocity, rotation, omega, mass, localInertia, gravity, step, cockpitOffset, null,false);
    }
    public Demand computeVelocity(Vector3dc position, Vector3dc velocity, Quaterniondc rotation, Vector3dc omega,
            double mass, Matrix3dc inertia, Vector3dc gravity, double step, Vector3dc offset, Vector3dc desiredVelocity) {
        return compute(position, velocity, rotation, omega, mass, inertia, gravity, step, offset, desiredVelocity,false);
    }
    public Demand computeVelocityHoldingAltitude(Vector3dc position,Vector3dc velocity,Quaterniondc rotation,Vector3dc omega,
            double mass,Matrix3dc inertia,Vector3dc gravity,double step,Vector3dc offset,Vector3dc desiredVelocity){
        return compute(position,velocity,rotation,omega,mass,inertia,gravity,step,offset,desiredVelocity,true);
    }
    private Demand compute(Vector3dc position, Vector3dc velocity, Quaterniondc rotation, Vector3dc omega,
            double mass, Matrix3dc localInertia, Vector3dc gravity, double step, Vector3dc cockpitOffset, Vector3dc manualVelocity,boolean holdAltitude) {
        if(!Double.isFinite(step)||step<=0||!position.isFinite()||!velocity.isFinite())throw new IllegalStateException("无效飞行测量");
        if(!Double.isFinite(mass)||mass<=0)throw new IllegalStateException("无效载具质量");
        var attitudeControl=stabilization.compute(rotation,attitude,omega,velocity,pid,step);
        Vector3d error=new Vector3d(target).sub(position);
        double maneuverAuthority = attitudeControl.translationScale() * allocationAuthority;
        // Braking remains available during recovery, but yields some shared engine
        // capacity to attitude control. Plan the approach for that smaller budget.
        double brakingAuthority = 0.2 + 0.8 * maneuverAuthority;
        double plannedAcceleration = 0.5 * maxAcceleration * brakingAuthority;
        double rampAllowance = 0.5 * plannedAcceleration;
        double brakingSpeed = Math.sqrt(rampAllowance * rampAllowance
                + 2 * plannedAcceleration * error.length()) - rampAllowance;
        double speedLimit=Math.min(maxSpeed,brakingSpeed);
        boolean near=error.lengthSquared()<4;
        boolean horizontalIntegral=near&&maneuverAuthority>0.99;
        // Long horizontal legs must not dilute altitude correction or disable its trim.
        double verticalRamp = 0.5 * plannedAcceleration;
        double verticalLimit = Math.min(maxSpeed, Math.sqrt(verticalRamp * verticalRamp
                + 2 * plannedAcceleration * Math.abs(error.y)) - verticalRamp);
        Vector3d desiredVelocity=new Vector3d(
                xPid.update(error.x,velocity.x(),step,HORIZONTAL_POSITION,speedLimit,0.5,horizontalIntegral),
                Math.clamp(yPid.update(error.y,velocity.y(),step,pid.altitude(),verticalLimit,0.5,Math.abs(error.y)<2),-verticalLimit,verticalLimit),
                zPid.update(error.z,velocity.z(),step,HORIZONTAL_POSITION,speedLimit,0.5,horizontalIntegral));
        double horizontalBudget=Math.sqrt(Math.max(0,speedLimit*speedLimit-desiredVelocity.y*desiredVelocity.y));
        double horizontalSpeed=Math.hypot(desiredVelocity.x,desiredVelocity.z);
        if(horizontalSpeed>horizontalBudget){double scale=horizontalBudget/horizontalSpeed;desiredVelocity.x*=scale;desiredVelocity.z*=scale;}
        if (manualVelocity != null) {
            if (!manualVelocity.isFinite()) throw new IllegalArgumentException("Invalid manual velocity");
            double altitudeVelocity=desiredVelocity.y;
            desiredVelocity.set(manualVelocity);
            if(holdAltitude){
                desiredVelocity.y=altitudeVelocity;
                double budget=Math.sqrt(Math.max(0,maxSpeed*maxSpeed-altitudeVelocity*altitudeVelocity));
                double horizontal=Math.hypot(desiredVelocity.x,desiredVelocity.z);
                if(horizontal>budget&&horizontal>0){desiredVelocity.x*=budget/horizontal;desiredVelocity.z*=budget/horizontal;}
            }else limit(desiredVelocity, maxSpeed);
        }
        desiredVelocity.x = guardX.command(desiredVelocity.x, step);
        desiredVelocity.z = guardZ.command(desiredVelocity.z, step);
        double dt = Math.min(step, 0.05);
        if (velocityInitialized) {
            Vector3d sample = new Vector3d(velocity).sub(previousVelocity).div(step);
            measuredAcceleration.lerp(sample, 1 - Math.exp(-step / 0.12));
        } else {
            measuredAcceleration.zero();
            previousAcceleration.zero();
            velocityInitialized = true;
        }
        previousVelocity.set(velocity);
        // D differentiates measured velocity, never a changed waypoint/setpoint.
        double verticalVelocityError=desiredVelocity.y-velocity.y();
        Vector3d acceleration = desiredVelocity.sub(velocity).mul(pid.speed().p())
                .fma(-pid.speed().d(), measuredAcceleration);
        // Learn the steady vertical bias (balloon lift, actuator bias, etc.) instead
        // of balancing it with a persistent climbing speed. Do not wind up when a
        // requested climb/descent already saturates the acceleration budget.
        double candidate=Math.clamp(verticalTrim+pid.speed().p()*.35*verticalVelocityError*dt,-maxAcceleration,maxAcceleration);
        double combined=acceleration.y+candidate;
        if(pid.speed().p()==0)verticalTrim=0;
        else if(Math.abs(combined)<=maxAcceleration||combined*verticalVelocityError<=0)verticalTrim=candidate;
        double verticalAcceleration=Math.clamp(acceleration.y+verticalTrim,-maxAcceleration,maxAcceleration);
        acceleration.y=0;
        // Altitude correction has its own budget. Heading/translation throttling
        // must not turn off vertical stabilization while moving horizontally.
        Vector3d horizontalVelocity=new Vector3d(velocity.x(),0,velocity.z());
        Vector3d braking = new Vector3d();
        if (horizontalVelocity.lengthSquared() > 1e-8) {
            double opposition = Math.min(0, acceleration.dot(horizontalVelocity) / horizontalVelocity.lengthSquared());
            braking.set(horizontalVelocity).mul(opposition);
        }
        acceleration.sub(braking).mul(maneuverAuthority);
        limit(acceleration, maxAcceleration * maneuverAuthority);
        braking.mul(brakingAuthority);limit(braking, maxAcceleration * brakingAuthority);
        acceleration.add(braking);
        limit(acceleration,Math.sqrt(Math.max(0,maxAcceleration*maxAcceleration-verticalAcceleration*verticalAcceleration)));
        acceleration.y=verticalAcceleration;
        Vector3d change = new Vector3d(acceleration).sub(previousAcceleration);
        limit(change, 2 * maxAcceleration * dt);
        acceleration.set(previousAcceleration).add(change);
        limit(acceleration, maxAcceleration);
        previousAcceleration.set(acceleration);
        Vector3d angularAcceleration=attitudeControl.angularAcceleration();
        // Targets refer to the cockpit, while net force translates the center of
        // mass. Account for tangential/centripetal acceleration during correction.
        Vector3d pointAcceleration = new Vector3d(angularAcceleration).cross(cockpitOffset)
                .add(new Vector3d(omega).cross(new Vector3d(omega).cross(cockpitOffset)));
        Vector3d force=acceleration.sub(pointAcceleration).sub(gravity).mul(mass);limit(force,1e8);
        Matrix3d basis=new Matrix3d().rotation(rotation);
        Matrix3d inertia=new Matrix3d(basis).mul(localInertia).mul(new Matrix3d(basis).transpose());
        Vector3d torque=inertia.transform(angularAcceleration,new Vector3d())
                .add(new Vector3d(omega).cross(inertia.transform(omega,new Vector3d())));limit(torque,1e8);
        if(!force.isFinite()||!torque.isFinite())throw new IllegalStateException("导航控制量无效");
        return new Demand(force,torque);
    }
    private static void limit(Vector3d vector,double maximum) { double length=vector.length();if(length>maximum)vector.mul(maximum/length); }
}
