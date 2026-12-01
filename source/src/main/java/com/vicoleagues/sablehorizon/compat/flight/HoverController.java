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
    private boolean observed;
    void motion(Vector3dc velocity) { observedVelocity.set(velocity);observed=true; }
    void target(Vector3dc position,Quaterniondc rotation) { guidance.target(position,rotation); }
    void limits(double speed,double acceleration){guidance.limits(speed,acceleration);}
    void pid(com.vicoleagues.sablehorizon.navigation.NavigationPidSettings settings){guidance.pid(settings);}
    void compute(ServerSubLevel body,BlockEntity cab,RigidBodyHandle handle,double step,double[] force,double[] torque) {
        Vector3d position=NavigationService.cockpitPosition(body,cab);
        Vector3d omega=handle.getAngularVelocity(new Vector3d());
        Vector3d center=body.logicalPose().transformPosition(FlightPhysicsController.getMassCenter(body));
        Vector3d velocity=omega.cross(new Vector3d(position).sub(center),new Vector3d()).add(handle.getLinearVelocity(new Vector3d()));
        // Average translation for low-speed arrival behavior, but retain current
        // physics-substep angular velocity for the fast attitude damping loop.
        if(observed)velocity.set(observedVelocity);
        var demand=guidance.compute(position,velocity,body.logicalPose().orientation(),omega,
                FlightPhysicsController.getMass(body),FlightPhysicsController.getInertiaTensor(body),
                dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(body.getLevel(),position),step);
        // WrenchContributor uses body coordinates, while guidance is world-frame.
        var worldToBody=new org.joml.Quaterniond(body.logicalPose().orientation()).normalize().conjugate();
        var bodyForce=worldToBody.transform(new Vector3d(demand.force()));
        var bodyTorque=worldToBody.transform(new Vector3d(demand.torque()));
        force[0]=bodyForce.x;force[1]=bodyForce.y;force[2]=bodyForce.z;
        torque[0]=bodyTorque.x;torque[1]=bodyTorque.y;torque[2]=bodyTorque.z;
    }
}
