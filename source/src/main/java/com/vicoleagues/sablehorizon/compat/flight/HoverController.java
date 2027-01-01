package com.vicoleagues.sablehorizon.compat.flight;


import com.vicoleagues.sablehorizon.control.PilotTargets;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.navigation.FlightLimits;
import com.vicoleagues.sablehorizon.navigation.HoverGuidance;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Adapts live body state to pure guidance; the selected allocator applies forces. */
final class HoverController {
    private final HoverGuidance guidance=new HoverGuidance();
    private final Vector3d observedVelocity=new Vector3d();
    private final Vector3d velocityCorrection = new Vector3d();
    private boolean observed;
    record Feedback(Object sample, double[] targetTorque, double[] actualTorque, double[] actualForce) {}
    private Feedback previousAllocation;
    private boolean computed;
    int blockedAxes() { return guidance.blockedAxes(); }
    private PilotTargets pilot;
    private net.minecraft.core.Direction manualForward;
    private int manualKeys;
    private double speed = 6;
    private double acceleration=5;
    private long lastDiagnosticTick=Long.MIN_VALUE;
    void manual(int keys, net.minecraft.core.Direction forward, Quaterniondc rotation) {
        if (pilot == null){pilot = new PilotTargets(rotation);}
        manualKeys = keys;
        manualForward = forward;
    }
    void hold(Vector3dc position, Quaterniondc rotation) {
        manualKeys = 0;
        pilot = null;
        guidance.target(position, com.vicoleagues.sablehorizon.navigation.HeadingGuidance.upright(rotation));
    }
    private double observationAge = Double.POSITIVE_INFINITY;
    void motion(Vector3dc velocity) { observedVelocity.set(velocity);observed=true; }
    void target(Vector3dc position,Quaterniondc rotation) { pilot=null; manualKeys=0; guidance.target(position,rotation); }
    void limits(double speed,double acceleration){this.speed = speed; this.acceleration=acceleration; if(speed!=FlightLimits.UNLIMITED)guidance.limits(speed,acceleration);}
    void pid(com.vicoleagues.sablehorizon.navigation.NavigationPidSettings settings){guidance.pid(settings);}
    void compute(ServerSubLevel body,BlockEntity cab,RigidBodyHandle handle,double step,double[] force,double[] torque,
            com.vicoleagues.sablehorizon.navigation.DescentBrake brake, boolean holding, Feedback allocation) {
        Vector3d position=NavigationService.cockpitPosition(body,cab);
        Vector3d omega=handle.getAngularVelocity(new Vector3d());
        Vector3d center=body.logicalPose().transformPosition(new Vector3d(body.getMassTracker().getCenterOfMass()));
        Vector3d velocity=omega.cross(new Vector3d(position).sub(center),new Vector3d()).add(handle.getLinearVelocity(new Vector3d()));
        // In manual MAX keep the setpoint ahead of the actual hull. The allocator still
        // needs to supply the force. Avoid an unbounded velocity error when turning.
        double velocityGoal=speed==FlightLimits.UNLIMITED?Math.max(1,velocity.length()+2*acceleration):speed;
        if(speed==FlightLimits.UNLIMITED)guidance.limits(velocityGoal,acceleration);
        // Calibrate against authoritative tick motion while retaining changes
        // within the current physics tick for faster velocity damping.
        if (observed) {
            int before = guidance.blockedAxes();
            guidance.velocityCorrection(body.getLevel().getGameTime(), observedVelocity, velocity, velocityCorrection);
            int added = guidance.blockedAxes() & ~before;
            if (added != 0) {
                com.vicoleagues.sablehorizon.SableHorizon.LOG.warn(
                        "HORIZON_MOTION_GUARD vehicle={} axis={} position={} measured={} physical={} — 位移与速度持续不符，已制动异常轴，停止该方向输入半秒后可重试",
                        body.getUniqueId(), added == 3 ? "XZ" : added == 1 ? "X" : "Z", position, observedVelocity, velocity);
            }
            observationAge = 0;
            observed = false;
        }
        if (observationAge < 0.1) velocity.add(velocityCorrection);
        observationAge += step;
        {
            if (computed && allocation != null && (previousAllocation == null || allocation.sample() != previousAllocation.sample())) {
                var requested = allocation.targetTorque();
                var actual = allocation.actualTorque();
                if (requested != null && actual != null && requested.length == 3 && actual.length == 3)
                    guidance.allocation(new Vector3d(requested), new Vector3d(actual), body.getMassTracker().getInertiaTensor(), step);
            }
            previousAllocation = allocation;
        }
        computed = true;
        var gravity = dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(body.getLevel(),position);
        var offset = new Vector3d(position).sub(center);
        HoverGuidance.Demand demand;
        boolean automaticHeight = holding;
        if (pilot == null) {
            demand = guidance.compute(position, velocity, body.logicalPose().orientation(), omega,
                    body.getMassTracker().getMass(), body.getMassTracker().getInertiaTensor(), gravity, step, offset);
        } else {
            var desired = com.vicoleagues.sablehorizon.control.PilotInput.velocity(manualKeys, manualForward,
                    com.vicoleagues.sablehorizon.navigation.HeadingGuidance.upright(body.logicalPose().orientation()), velocityGoal);
            boolean altitudeHold=Math.abs(desired.y)<1e-8;
            automaticHeight = altitudeHold;
            pilot.update(com.vicoleagues.sablehorizon.control.PilotInput.turn(manualKeys),
                    body.logicalPose().orientation(),omega.y,!altitudeHold,position.y,velocity.y,acceleration,step);
            guidance.target(new Vector3d(position.x,pilot.height(),position.z),pilot.heading());
            demand = altitudeHold?guidance.computeVelocityHoldingAltitude(position,velocity,body.logicalPose().orientation(),omega,
                    body.getMassTracker().getMass(),body.getMassTracker().getInertiaTensor(),gravity,step,offset,desired)
                :guidance.computeVelocity(position,velocity,body.logicalPose().orientation(),omega,
                    body.getMassTracker().getMass(),body.getMassTracker().getInertiaTensor(),gravity,step,offset,desired);
        }
        long tick=body.getLevel().getGameTime();
        // Route limits, non-default acceleration and explicit climb/descent always take priority.
        if (automaticHeight && acceleration == com.vicoleagues.sablehorizon.navigation.FlightLimits.DEFAULT_ACCELERATION
                && gravity.y() < 0 && demand.force().y > -gravity.y() * body.getMassTracker().getMass()) {
            demand.force().y += body.getMassTracker().getMass()
                    * brake.request(velocity.y, guidance.targetHeight() - position.y, step);
        } else {
            brake.cancel();
        }
        if(tick!=lastDiagnosticTick&&(tick%100==0||Math.abs(position.y-guidance.targetHeight())>2&&tick%20==0)){
            lastDiagnosticTick=tick;double allocatedY=Double.NaN;
            if(previousAllocation!=null&&previousAllocation.actualForce()!=null&&previousAllocation.actualForce().length==3)
                allocatedY=body.logicalPose().orientation().transform(new Vector3d(previousAllocation.actualForce())).y;
            String mode=pilot==null?"POSITION_HOLD":(manualKeys & (16|32))!=0?"MANUAL_VERTICAL":"MANUAL_ALTITUDE_HOLD";
            com.vicoleagues.sablehorizon.SableHorizon.LOG.info("HORIZON_FLIGHT vehicle={} dimension={} mode={} y={} targetY={} vy={} requestedFY={} allocatedFY={} mass={} trimAy={}",
                    body.getUniqueId(),body.getLevel().dimension().location(),mode,position.y,guidance.targetHeight(),velocity.y,demand.force().y,allocatedY,
                    body.getMassTracker().getMass(),guidance.verticalTrim());
        }
        // WrenchContributor uses body coordinates, while guidance is world-frame.
        var worldToBody=new org.joml.Quaterniond(body.logicalPose().orientation()).normalize().conjugate();
        var bodyForce=worldToBody.transform(new Vector3d(demand.force()));
        var bodyTorque=worldToBody.transform(new Vector3d(demand.torque()));
        force[0]=bodyForce.x;force[1]=bodyForce.y;force[2]=bodyForce.z;
        torque[0]=bodyTorque.x;torque[1]=bodyTorque.y;torque[2]=bodyTorque.z;
    }
}
