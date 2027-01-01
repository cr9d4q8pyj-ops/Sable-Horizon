package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.block.BlockSubLevelLiftProvider;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Single virtual test section. No global block scan, ticker or automatic lift on existing builds. */
public final class WingActuation {
    private WingActuation() {}

    public static WingSection.Sample applyTestSection(ServerSubLevel body, WingSection wing,
                                                      Vector3dc localPoint, double dt) {
        var cab=NavigationService.cockpit(body);
        if (!(cab instanceof CockpitControl c) || c.tuning().mode()!=TransportMode.AIRPLANE
                || cab.getBlockState().getBlock() instanceof BlockSubLevelLiftProvider)
            throw new IllegalStateException("Test section needs an airplane cockpit without external lift");
        if (!(dt>0 && dt<=.1)) throw new IllegalArgumentException("Invalid physics step");
        var handle=RigidBodyHandle.of(body);
        if (!handle.isValid()) throw new IllegalStateException("Invalid body");
        var orientation=body.logicalPose().orientation();
        var airspeed=orientation.transformInverse(handle.getLinearVelocity(new Vector3d()));
        var omega=orientation.transformInverse(handle.getAngularVelocity(new Vector3d()));
        var mass=body.getMassTracker();
        var arm=new Vector3d(localPoint).sub(mass.getCenterOfMass());
        var result=wing.sample(airspeed,omega,arm,1.225);
        var total=new ForceTotal();
        total.applyImpulseAtPoint(mass,localPoint,new Vector3d(result.force()).mul(dt));
        handle.applyForcesAndReset(total);
        return result;
    }
}
