package com.vicoleagues.sablehorizon.compat.flight;

import ace.flight.physics.FlightPhysicsController;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.navigation.HoverGuidance;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Adapts live body state to pure guidance; only the upstream allocator applies forces. */
final class HoverController {
    private final HoverGuidance guidance=new HoverGuidance();
    private final Vector3d observedVelocity=new Vector3d();
    private final Vector3d velocityCorrection = new Vector3d();
    private boolean observed;
    private ace.flight.physics.AllocationResult previousAllocation;
    private boolean computed;
    private double observationAge = Double.POSITIVE_INFINITY;
    void motion(Vector3dc velocity) { observedVelocity.set(velocity);observed=true; }
    void target(Vector3dc position,Quaterniondc rotation) { guidance.target(position,rotation); }
    void limits(double speed,double acceleration){guidance.limits(speed,acceleration);}
    void pid(com.vicoleagues.sablehorizon.navigation.NavigationPidSettings settings){guidance.pid(settings);}
    void compute(ServerSubLevel body,BlockEntity cab,RigidBodyHandle handle,double step,double[] force,double[] torque) {
        Vector3d position=NavigationService.cockpitPosition(body,cab);
        Vector3d omega=handle.getAngularVelocity(new Vector3d());
        Vector3d center=body.logicalPose().transformPosition(FlightPhysicsController.getMassCenter(body));
        Vector3d velocity=omega.cross(new Vector3d(position).sub(center),new Vector3d()).add(handle.getLinearVelocity(new Vector3d()));
        // Calibrate against authoritative tick motion while retaining changes
        // within the current physics tick for faster velocity damping.
        if (observed) {
            velocityCorrection.set(observedVelocity).sub(velocity);
            observationAge = 0;
            observed = false;
        }
        if (observationAge < 0.1) velocity.add(velocityCorrection);
        observationAge += step;
        if (cab instanceof FlightCockpit cockpit) {
            var allocation = cockpit.getLastResult();
            if (computed && allocation != null && allocation != previousAllocation) {
                var requested = allocation.targetTorque();
                var actual = allocation.actualTorque();
                if (requested != null && actual != null && requested.length == 3 && actual.length == 3)
                    guidance.allocation(new Vector3d(requested), new Vector3d(actual), FlightPhysicsController.getInertiaTensor(body), step);
            }
            previousAllocation = allocation;
        }
        computed = true;
        var demand=guidance.compute(position,velocity,body.logicalPose().orientation(),omega,
                FlightPhysicsController.getMass(body),FlightPhysicsController.getInertiaTensor(body),
                dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(body.getLevel(),position),step,new Vector3d(position).sub(center));
        // WrenchContributor uses body coordinates, while guidance is world-frame.
        var worldToBody=new org.joml.Quaterniond(body.logicalPose().orientation()).normalize().conjugate();
        var bodyForce=worldToBody.transform(new Vector3d(demand.force()));
        var bodyTorque=worldToBody.transform(new Vector3d(demand.torque()));
        force[0]=bodyForce.x;force[1]=bodyForce.y;force[2]=bodyForce.z;
        torque[0]=bodyTorque.x;torque[1]=bodyTorque.y;torque[2]=bodyTorque.z;
    }
}
