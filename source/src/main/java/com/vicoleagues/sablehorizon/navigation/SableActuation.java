package com.vicoleagues.sablehorizon.navigation;

import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One bounded body-frame impulse batch. Caller owns the motors and supplies current capacities. */
public final class SableActuation {
    private SableActuation() {}

    public static ThrustAllocator.Result apply(ServerSubLevel body, RigidBodyHandle handle,
            ThrustAllocator.Jet[] jets, Vector3dc force, Vector3dc torque, double dt) {
        if (!Double.isFinite(dt) || dt <= 0) throw new IllegalArgumentException("Invalid physics step");
        var mass = body.getMassTracker();
        var plan = ThrustAllocator.solve(jets, force, torque);
        var impulses = new ForceTotal();
        for (int i = 0; i < jets.length; i++) {
            var point = new Vector3d(mass.getCenterOfMass()).add(jets[i].arm());
            impulses.applyImpulseAtPoint(mass, point, new Vector3d(plan.commands()[i]).mul(dt));
        }
        handle.applyForcesAndReset(impulses);
        return plan;
    }
}
