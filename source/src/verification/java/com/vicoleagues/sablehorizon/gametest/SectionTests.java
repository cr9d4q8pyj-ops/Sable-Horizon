package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_modes")
@PrefixGameTestTemplate(false)
public final class SectionTests {
    private static WingSection foil(double area) {
        return new WingSection(new Vector3d(0,0,1),new Vector3d(0,1,0),area);
    }
    private static WingSection.Sample sample(double speed,double degrees,double area) {
        double a=Math.toRadians(degrees);
        return foil(area).sample(new Vector3d(0,-Math.sin(a),Math.cos(a)).mul(speed),
                new Vector3d(),new Vector3d(),1.225);
    }
    @GameTest(template="empty")
    public static void polar(GameTestHelper h) {
        var a=sample(10,8,1);
        var b=sample(20,8,1);
        h.assertTrue(sample(0,8,1).force().lengthSquared()==0,"lift at rest");
        h.assertTrue(a.lift()>0 && a.drag()>0 && Math.abs(b.lift()/a.lift()-4)<1e-8
                && Math.abs(b.drag()/a.drag()-4)<1e-8,"speed scaling");
        h.assertTrue(Math.abs(a.lift()*2-sample(10,8,2).lift())<1e-7,"area scaling");
        h.assertTrue(Math.abs(a.lift()+sample(10,-8,1).lift())<1e-8,"negative angle");
        var peak=sample(10,15,1);
        var separated=sample(10,30,1);
        h.assertTrue(separated.stalled() && separated.lift()<peak.lift() && separated.drag()>peak.drag(),"stall");
        for(int deg=-180;deg<=180;deg++) {
            var r=sample(10,deg,1);
            double x=Math.toRadians(deg);
            var v=new Vector3d(0,-Math.sin(x),Math.cos(x));
            h.assertTrue(r.force().isFinite() && r.drag()>0 && Math.abs(r.force().dot(v)+r.drag())<1e-7,
                    "non-perpendicular lift or thrust at "+deg);
        }
        var rotating=foil(1).sample(new Vector3d(0,0,10),new Vector3d(0,0,-1),new Vector3d(2,0,0),1.225);
        h.assertTrue(Math.abs(rotating.alpha()-Math.atan2(2,10))<1e-8,"angular velocity missing");
        SableHorizon.LOG.info("WING polar lift10={} lift20={} drag10={} drag20={} lift15deg={} lift30deg={}",
                a.lift(),b.lift(),a.drag(),b.drag(),peak.lift(),separated.lift());
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void pointImpulse(GameTestHelper h) {
        var level=h.getLevel();
        var p=new BlockPos(9416,170,9416);
        level.setChunkForced(p.getX()>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        level.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,List.of(p),new BoundingBox3i(9416,170,9416,9417,171,9417));
        h.runAtTickTime(5,()->{
            var cab=(CockpitControl)NavigationService.cockpit(sub);
            var body=RigidBodyHandle.of(sub);
            var mass=sub.getMassTracker();
            var point=new Vector3d(mass.getCenterOfMass()).add(1,0,0);
            try {
                WingActuation.applyTestSection(sub,foil(1),point,.01);
                h.fail("airship accepted wing impulse");
            } catch (IllegalStateException expected) { h.assertTrue(expected.getMessage().startsWith("Test section"),"wrong guard"); }
            cab.stopCockpit();
            cab.tuning().mode(TransportMode.AIRPLANE);
            h.assertTrue(!cab.supportsNavigation() && cab.canPilot(java.util.UUID.randomUUID()),"airplane manual control unavailable");
            try {
                cab.holdPosition(new Vector3d(),new Quaterniond());
                h.fail("airplane accepted hover control");
            } catch (IllegalStateException expected) {h.assertTrue(!cab.animationWorking(),"hover control active");}
            for (double yaw:new double[]{0,Math.PI/2,Math.PI,-Math.PI/2}) {
                var q=new Quaterniond().rotateY(yaw);
                body.teleport(new Vector3d(9416,170,9416),q);
                SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);
                var v=q.transform(new Vector3d(0,-1.5,10));
                body.addLinearAndAngularVelocity(new Vector3d(v).sub(body.getLinearVelocity(new Vector3d())),
                        body.getAngularVelocity(new Vector3d()).negate());
                var before=body.getLinearVelocity(new Vector3d());
                var result=WingActuation.applyTestSection(sub,foil(1),point,.01);
                var observed=q.transformInverse(body.getLinearVelocity(new Vector3d()).sub(before)).mul(mass.getMass()/.01);
                var spin=q.transformInverse(body.getAngularVelocity(new Vector3d()));
                SableHorizon.LOG.info("WING impulse yaw={} expected={} actual={} omega={}",yaw,result.force(),observed,spin);
                h.assertTrue(result.lift()>0 && observed.distance(result.force())<.01,"wrong world/body frame or duplicate force");
                h.assertTrue(spin.z>0 && spin.isFinite(),"missing off-centre torque");
            }
            level.setChunkForced(p.getX()>>4,p.getZ()>>4,false);
            h.succeed();
        });
    }
}
