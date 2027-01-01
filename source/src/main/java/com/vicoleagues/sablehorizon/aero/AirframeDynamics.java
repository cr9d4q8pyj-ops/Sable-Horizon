package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Section;
import com.vicoleagues.sablehorizon.airport.FlightOrder;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Body-local sections. The cockpit accumulates point impulses in one batch per
 * physics substep. The only external references here are the arguments of step.
 * Positive stick axes mean right bank, nose up, and nose right, respectively.
 */
public final class AirframeDynamics {
    private static final double RHO=1.225, INCIDENCE=Math.toRadians(5), DIHEDRAL=Math.toRadians(8);
    private static final double SIN_V=Math.sin(DIHEDRAL), COS_V=Math.cos(DIHEDRAL);
    private final Vector3d velocity=new Vector3d(), omega=new Vector3d(), up=new Vector3d();
    private final Vector3d point=new Vector3d(), arm=new Vector3d(), flow=new Vector3d();
    private final Vector3d tangent=new Vector3d(), normal=new Vector3d(), impulse=new Vector3d();
    private final Vector3d world=new Vector3d();
    private final ForceTotal total=new ForceTotal();
    private final BlockPos.MutableBlockPos probe=new BlockPos.MutableBlockPos();
    private double clearance=Double.NaN,worldY;
    private double halfSpan,track,cruiseTrim,profileRelief;
    private double liftMoment,armTotal,rollAuthority;
    // Compare the first moment of the lifting area to the lever arms of the
    // working ailerons. Count alone cannot distinguish 6 balanced wings from
    // the same area left entirely on one side of a broken aircraft.
    public boolean unbalanced(){
        double bias=Math.abs(liftMoment);
        return armTotal>0 && (bias>.55*armTotal || bias>.18*armTotal && bias>1.25*rollAuthority);
    }
    // Based only on working lifting surfaces, not on decorative extremities.
    public double wideWing(){return Math.clamp((halfSpan-9)/12,0,1);}
    public double track(){return track;}
    private int wings,ailerons,elevators,rudders,gear,contacts,misaligned;
    private double speed,forwardSpeed,climb,pitch,bank,heading,alpha,area,weight,sideStick,pitchStick,yawStick,lift;
    private boolean braking,sensed;
    public boolean sensed(){return sensed;}
    private double brakeLoad;
    private int foreign,foreignContacts;
    private double wheelOffset,compression;
    public int nativeGear(){return gear-foreign;}
    public int nativeContacts(){return contacts-foreignContacts;}
    public double compression(){return compression;}
    public double wheelOffset(){return wheelOffset;}
    public boolean braking(){return braking;}
    public int wings(){return wings;}
    public int ailerons(){return ailerons;}
    public int elevators(){return elevators;}
    public int rudders(){return rudders;}
    public int gear(){return gear;}
    public int contacts(){return contacts;}
    public int misaligned(){return misaligned;}
    public double speed(){return speed;}
    public double forwardSpeed(){return forwardSpeed;}
    public double clearance(){return clearance;}
    public double worldY(){return worldY;}
    public boolean highAlpha(){return contacts==0 && area>0 && speed>1 && Math.abs(alpha)>=Math.toRadians(12.5);}
    public boolean lowSpeed(){return contacts==0 && area>0 && speed>1 && forwardSpeed<rotateSpeed()*.83;}
    public boolean hardSink(){
        return contacts==0 && Double.isFinite(clearance) && clearance<10 && climb<-2.4 && clearance<-climb*2.5;
    }
    public void describe(CompoundTag tag){
        tag.putInt("Wings",wings);
        tag.putBoolean("WingImbalance",unbalanced());
        tag.putInt("Ailerons",ailerons);
        tag.putInt("Elevators",elevators);
        tag.putInt("Rudders",rudders);
        tag.putInt("Gear",gear);
        if(foreign>0){
            tag.putInt("ExternalGear",foreign);
            tag.putInt("ExternalContact",foreignContacts);
        }
        tag.putInt("WrongWay",misaligned);
        tag.putInt("Rotate",tenths(rotateSpeed()));
    }
    public void instruments(CompoundTag tag){
        describe(tag);
        tag.putInt("Airspeed",tenths(speed));
        tag.putInt("Climb",tenths(climb));
        if(Double.isFinite(clearance))tag.putInt("Clearance",tenths(clearance));
        tag.putInt("Pitch",tenths(Math.toDegrees(pitch)));
        tag.putInt("Bank",tenths(Math.toDegrees(bank)));
        tag.putInt("Heading",Math.floorMod((int)Math.round(Math.toDegrees(heading)),360));
        tag.putInt("Angle",tenths(Math.toDegrees(alpha)));
        tag.putInt("Contact",contacts);
        tag.putBoolean("Stalled",stalled());
        tag.putBoolean("HighAlpha",highAlpha());
        tag.putBoolean("LowSpeed",lowSpeed());
        tag.putBoolean("HardSink",hardSink());
        tag.putInt("WorldY",tenths(worldY));
    }
    private static int tenths(double value){return (int)Math.round(value*10);}
    public double climb(){return climb;}
    public double pitch(){return pitch;}
    public double bank(){return bank;}
    public double heading(){return heading;}
    public double alpha(){return alpha;}
    public double lift(){return lift;}
    // Rotation cue for a shallow, one-degree initial pitch change. The force law is independent.
    private static final double ROTATION_CL=WingSection.liftCoefficient(INCIDENCE+Math.toRadians(1));
    public double rotateSpeed(){return area<=0?0:Math.sqrt(2*weight/(RHO*area*ROTATION_CL));}
    public boolean stalled(){return contacts==0 && area>0 && speed>1 && Math.abs(alpha)>WingSection.STALL;}
    private static double smooth(double value,double target,double dt){
        return value+(target-value)*Math.min(1,dt*7);
    }

    void step(ServerSubLevel body,RigidBodyHandle handle,List<Section> layout,Direction nose,int mask,
              FlightAssist director,double cap,double dt){
        boolean grounded=contacts>0;
        sensed=true;
        wings=ailerons=elevators=rudders=gear=contacts=misaligned=0;
        halfSpan=area=lift=wheelOffset=compression=0;
        liftMoment=armTotal=rollAuthority=0;
        foreign=foreignContacts=0;
        clearance=Double.NaN;
        if(layout.isEmpty()){
            cruiseTrim=profileRelief=0;
            director.brake();
            director.update(this,mask,cap,true,0,0,0,dt);
            speed=forwardSpeed=worldY=climb=pitch=bank=heading=alpha=sideStick=pitchStick=yawStick=0;
            return;
        }
        final var mass=body.getMassTracker();
        final var center=mass.getCenterOfMass();
        final var pose=body.logicalPose();
        final var q=pose.orientation();
        worldY=pose.transformPosition(world.set(center)).y;
        handle.getLinearVelocity(velocity);
        climb=velocity.y;
        speed=velocity.length();
        track=Math.atan2(velocity.x,-velocity.z);
        q.transformInverse(velocity);
        q.transformInverse(handle.getAngularVelocity(omega));
        q.transformInverse(up.set(0,1,0));
        if(!velocity.isFinite() || !omega.isFinite() || !up.isFinite() || mass.isInvalid() || !Double.isFinite(worldY)){
            director.reset();
            return;
        }
        weight=mass.getMass()*DimensionPhysicsData.getGravity(body.getLevel(),pose.position(),world).length();
        tangent.set(nose.getStepX(),0,nose.getStepZ());
        normal.set(-tangent.z,0,tangent.x);
        pitch=Math.asin(Math.clamp(tangent.dot(up),-1,1));
        bank=Math.atan2(-normal.dot(up),up.y);
        forwardSpeed=velocity.dot(tangent);
        alpha=speed<.25 ? 0 : Math.atan2(-velocity.y,forwardSpeed)+INCIDENCE;
        q.transform(tangent,world);
        heading=Math.atan2(world.x,-world.z);
        braking=(mask&2)!=0;
        double bottom=Double.POSITIVE_INFINITY,lowest=Double.POSITIVE_INFINITY;
        for(int i=0;i<layout.size();i++){
            var part=layout.get(i);
            lowest=Math.min(lowest,part.pos().getY());
            if(part.external()!=null){
                var wheel=part.external();
                gear++;foreign++;
                if(wheel.axle()==nose.getAxis())misaligned++;
                if(wheel.grounded()){contacts++;foreignContacts++;}
                bottom=Math.min(bottom,part.pos().getY()+wheel.bottom());
                continue;
            }
            if(part.face()!=nose)misaligned++;
            else if(part.kind()==Kind.WING || part.kind()==Kind.AILERON){
                double x=part.pos().getX()+.5-center.x(), z=part.pos().getZ()+.5-center.z();
                double side=normal.x*x+normal.z*z;
                double moment=side*liftingArea(part);
                halfSpan=Math.max(halfSpan,Math.abs(side));
                liftMoment+=moment;
                armTotal+=Math.abs(moment);
                if(part.kind()==Kind.AILERON)rollAuthority+=Math.abs(moment);
            }
            if(part.kind()==Kind.GEAR){gear++;bottom=Math.min(bottom,part.pos().getY());}
            else if(part.face()==nose)switch(part.kind()){
                case WING -> {wings++;area+=liftingArea(part);}
                case AILERON -> {ailerons++;area+=liftingArea(part);}
                case ELEVATOR -> elevators++;
                case RUDDER -> rudders++;
                default -> {}
            }
        }
        wheelOffset=gear==0?0:center.y()-bottom;
        director.update(this,mask,cap,grounded,omega.dot(tangent),omega.dot(normal),-omega.y,dt);
        brakeLoad=braking?1:director.wheelBrake();
        braking=brakeLoad>0;
        sideStick=smooth(sideStick,director.roll(),dt);
        pitchStick=smooth(pitchStick,director.pitch(),dt);
        yawStick=smooth(yawStick,director.yaw(),dt);
        // Height relative to the surface under the centre, referenced to the wheel plane.
        // Reading a loaded column avoids a downward ray through the aircraft.
        if(gear==0)bottom=lowest;
        {
            pose.transformPosition(world.set(center.x(),bottom,center.z()));
            probe.set(world.x,world.y,world.z);
            var chunk=body.getLevel().getChunkSource().getChunkNow(probe.getX()>>4,probe.getZ()>>4);
            if(chunk!=null){
                int ground=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,probe.getX()&15,probe.getZ()&15);
                if(ground>=body.getLevel().getMinBuildHeight())clearance=Math.max(0,world.y-ground-1);
            }
        }
        // A clean cruise wing has less profile drag than its low-speed
        // configuration. Keep induced drag, cross-flow losses and all torques.
        double vref=rotateSpeed();
        boolean cruise=director.scheduled() || director.mode()==FlightAssist.CRUISE;
        double clean=0;
        if(cruise && vref>0 && forwardSpeed>vref && !grounded){
            double request=Math.clamp((director.targetSpeed()/vref-FlightOrder.FAST_RATIO)/.45,0,1);
            clean=Math.min(request,(forwardSpeed/vref-1)/.10);
        }
        cruiseTrim+=Math.clamp(clean-cruiseTrim,-1.8*dt,1.8*dt);
        profileRelief=.022*cruiseTrim*cruiseTrim*(3-2*cruiseTrim);
        if(cruise && director.targetSpeed()>0){
            double excess=speed-director.targetSpeed()-.35;
            double brake=Math.clamp(excess*.008,0,.026);
            profileRelief-=brake*cruiseTrim;
        }
        total.reset();
        for(int i=0;i<layout.size();i++){
            var section=layout.get(i);
            if(section.external()!=null)continue;
            var pos=section.pos();
            var kind=section.kind();
            boolean aligned=section.face()==nose;
            point.set(pos.getX()+.5,pos.getY()+(kind==Kind.GEAR?0:.5),pos.getZ()+.5);
            point.sub(center,arm);
            omega.cross(arm,flow).add(velocity);
            tangent.set(section.face().getStepX(),0,section.face().getStepZ());
            if(kind==Kind.GEAR){
                tyre(body,mass,section.size(),aligned,dt);
                continue;
            }
            normal.set(-tangent.z,0,tangent.x);
            double side=Math.clamp(normal.dot(arm),-1,1);
            double incidence, surface;
            if(kind==Kind.RUDDER){
                incidence=aligned?-yawStick*Math.toRadians(12):0;
                surface=.50;
            }else if(kind==Kind.ELEVATOR){
                normal.set(0,1,0);
                incidence=aligned?-pitchStick*Math.toRadians(9):0;
                surface=.42;
            }else{
                if(Math.abs(side)>.1)normal.mul(-Math.copySign(SIN_V,side)).add(0,COS_V,0);
                else normal.set(0,1,0);
                incidence=INCIDENCE;
                if(kind==Kind.AILERON && aligned)incidence-=side*sideStick*Math.toRadians(10);
                surface=liftingArea(section);
            }
            foil(mass,incidence,surface,dt);
        }
        if(total.getLocalForce().isFinite() && total.getLocalTorque().isFinite()
                && (total.getLocalForce().lengthSquared()+total.getLocalTorque().lengthSquared()>1e-18))
            handle.applyForcesAndReset(total);
    }

    // Keep both physical centres and both blocks' mass. A pair shares wake.
    private static double liftingArea(Section part){
        double area=part.kind()==Kind.WING?.56:.55;
        return part.paired()?area*.8:area;
    }

    /** Same polar as WingSection, with a rotated chord. Reuse scratch vectors per cockpit. */
    private void foil(MassData mass,double incidence,double surface,double dt){
        double u=flow.dot(tangent), w=flow.dot(normal);
        double v=Math.sqrt(u*u+w*w);
        if(v<1e-5)return;
        double angle=Math.atan2(-w,u)+incidence;
        double cl=WingSection.liftCoefficient(angle), cd=WingSection.dragCoefficient(cl,Math.sin(angle))-profileRelief;
        // Limit the slope above the trainer's flight envelope so a long simulation step
        // cannot reverse a very light aircraft's velocity in a single damping impulse.
        double qS=.5*RHO*v*Math.min(v,.60/dt)*surface;
        double l=qS*cl, d=qS*cd;
        lift+=l*normal.y;
        impulse.set(tangent).mul((-w*l-u*d)/v).fma((u*l-w*d)/v,normal).mul(dt);
        total.applyImpulseAtPoint(mass,point,impulse);
    }

    /** Local suspension stroke ends at the Sable collision box. Only loaded static
     * terrain supports a strut. Never apply any of these forces to an Offroad wheel. */
    private void tyre(ServerSubLevel body,MassData mass,GearSize size,boolean aligned,double dt){
        if(up.y<.6)return;
        body.logicalPose().transformPosition(world.set(point));
        probe.set(world.x,world.y-size.travel()-.001,world.z);
        var level=body.getLevel();
        var chunk=level.getChunkSource().getChunkNow(probe.getX()>>4,probe.getZ()>>4);
        if(chunk==null)return;
        var state=chunk.getBlockState(probe);
        var shape=state.getCollisionShape(level,probe);
        if(shape.isEmpty())return;
        double top=shape.max(Direction.Axis.Y,world.z-probe.getZ(),world.x-probe.getX());
        double gap=world.y-probe.getY()-top;
        if(!(gap>=-.11 && gap<size.travel()))return;
        double stroke=Math.min(1,1-gap/size.travel());
        compression=Math.max(compression,stroke);
        double suspension=size.support(gap,flow.dot(up),weight/mass.getMass(),dt);
        contacts++;
        boolean steer=aligned && tangent.dot(arm)>.25;
        tangent.fma(-tangent.dot(up),up).normalize();
        if(steer)tangent.rotateAxis(SurfaceMotion.steeringRadians(yawStick,speed),up.x,up.y,up.z);
        tangent.cross(up,normal);
        double longitudinal=flow.dot(tangent), lateral=flow.dot(normal);
        double resistance=.2+5.8*brakeLoad;
        double drag=Math.clamp(longitudinal*9,-resistance,resistance);
        double grip=Math.clamp(lateral*11,-7,7);
        // Fade in the contact patch at the free end of travel.
        double load=Math.min(1,stroke*3);
        impulse.set(tangent).mul(-drag*load).fma(-grip*load,normal).fma(suspension,up)
                .mul(mass.getMass()*dt/nativeGear());
        total.applyImpulseAtPoint(mass,point,impulse);
    }
}
