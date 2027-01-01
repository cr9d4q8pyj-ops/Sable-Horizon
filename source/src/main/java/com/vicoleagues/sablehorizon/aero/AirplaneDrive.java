package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.airport.FlightOrder;
import com.vicoleagues.sablehorizon.control.PilotInput;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.DoubleConsumer;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One short-lived pilot lease. All controllers share the same aerodynamic surfaces and finite engines. */
public final class AirplaneDrive {
    private UUID pilot;
    private Direction forward;
    private long expires;
    private boolean throttle, reverse;
    private double reversePower;
    public static final double REVERSE_SPEED=2.5;
    // Scale every nozzle equally after collecting total capacity. This also
    // keeps the fuel bill of a linked smart nozzle equal to its delivered force.
    private record Output(double requested,DoubleConsumer report){}
    private final ArrayList<Output> outputs=new ArrayList<>();
    public boolean reversing(){return reverse;}
    public double power(){return !throttle?0:reverse?reversePower:director.power();}
    public void reportOutput(double force,DoubleConsumer report){
        if(reverse && force>0)outputs.add(new Output(force,report));
        else report.accept(force);
    }
    private int stick;
    private int limit=100;
    public void setPowerLimit(UUID session,int percent){
        if(session==null || !session.equals(pilot) || percent<1 || percent>100)
            throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        limit=percent;
    }
    public int limit(){return limit;}
    private final FlightAssist director=new FlightAssist();
    public FlightAssist director(){return director;}
    public void mode(UUID session,int mode,int bottom,int top){
        if(session==null || !session.equals(pilot))throw new IllegalStateException("sablehorizon.controller.occupied");
        director.select(mode,dynamics,bottom,top);
        if(mode!=FlightAssist.CRUISE && (stick&3)!=1){throttle=false;left=right=0;}
    }
    public void adjust(UUID session,int channel,int direction){
        if(session==null || !session.equals(pilot))throw new IllegalStateException("sablehorizon.controller.occupied");
        director.adjust(channel,direction,dynamics);
    }
    private final SurfaceMotion surfaces=new SurfaceMotion();
    public SurfaceMotion surfaces(){return surfaces;}
    private final AirframeDynamics dynamics=new AirframeDynamics();
    private final ForceTotal thrustBatch=new ForceTotal();
    private final Vector3d thrustImpulse=new Vector3d();
    public AirframeDynamics dynamics(){return dynamics;}
    public int keys(){return stick;}
    public boolean powered(){return throttle;}
    private double left, right;
    private int detected, powered;
    private boolean collecting;
    private CockpitTelemetry telemetry = CockpitTelemetry.INITIAL;

    public Direction forward(){return forward;}
    public double left(){return left;}
    public double right(){return right;}
    public boolean piloted(){return pilot!=null;}
    public CockpitTelemetry telemetry(){return telemetry;}

    public boolean available(BlockEntity cab, UUID session){
        return session!=null && !cab.isRemoved() && cab.getLevel() instanceof ServerLevel level
                && level.getServer().isSameThread() && NavigationAccess.subAt(level,cab.getBlockPos())!=null
                && (pilot==null || session.equals(pilot) || level.getGameTime()>=expires);
    }

    public void input(BlockEntity cab, UUID session, int mask, Direction heading){
        if(!available(cab,session))throw new IllegalStateException("sablehorizon.controller.occupied");
        PilotInput.validatePlaneMask(mask);
        if(heading==null || !heading.getAxis().isHorizontal())throw new IllegalArgumentException("Invalid heading");
        if(!session.equals(pilot) || cab.getLevel().getGameTime()>=expires || forward!=heading)reset();
        pilot=session;
        expires=cab.getLevel().getGameTime()+11;
        forward=heading;
        stick=mask;
        if((mask&2)!=0)director.brake();
        if((mask&(PilotInput.REVERSE|3))!=PilotInput.REVERSE)reverse=false;
        throttle=reverse && reversePower>0 || (mask&3)==1 || director.mode()==FlightAssist.CRUISE && director.power()>0;
        if(!throttle)left=right=0;
    }

    /** Separate lease, superseded immediately by pilot input. */
    public void serve(Direction heading,FlightOrder order,long tick){
        if(pilot!=null || heading==null || !heading.getAxis().isHorizontal() || order==null)
            throw new IllegalStateException("sablehorizon.controller.occupied");
        if(!director.scheduled() || forward!=heading)reset();
        forward=heading;
        director.schedule(order);
        expires=tick+4;
    }

    public void release(UUID session){
        if(pilot!=null && pilot.equals(session))reset();
    }

    public void reset(){
        director.reset();
        surfaces.neutral();
        pilot=null;
        forward=null;
        limit=100;
        stick=0;
        reverse=false;
        reversePower=0;
        outputs.clear();
        throttle=false;
        left=right=0;
        telemetry=CockpitTelemetry.INITIAL;
    }

    // Positive is starboard. An engine exactly on the centre line is counted once.
    public static double rightShare(Vector3dc arm, Direction heading){
        double offset=arm.z()*heading.getStepX()-arm.x()*heading.getStepZ();
        return Math.abs(offset)<=1e-6 ? .5 : offset>0 ? 1 : 0;
    }

    /** Optional integrations must silence their own physics before contributing capacity. */
    public double addEngine(Vector3dc arm, Vector3dc axis, double capacity){
        if(!collecting || ++detected>128)throw new IllegalStateException("Invalid airplane engine layout");
        return accumulate(arm,axis,capacity);
    }

    private double accumulate(Vector3dc arm, Vector3dc axis, double capacity){
        if(!throttle || !(capacity>0 && Double.isFinite(capacity)) || !arm.isFinite() || !axis.isFinite())return 0;
        // Never redirect a one-way nozzle. Only an axis pointing in the
        // commanded direction can contribute to the longitudinal impulse.
        double axial=axis.x()*forward.getStepX()+axis.z()*forward.getStepZ();
        double force=capacity*Math.clamp(reverse?-axial:axial,0,1)*power();
        if(force<=0)return 0;
        double share=rightShare(arm,forward);
        right+=force*share;
        left+=force*(1-share);
        powered++;
        return force;
    }

    /** Called once by the cockpit actor per physics substep, never by individual motors. */
    public boolean step(BlockEntity cab, ServerSubLevel body, RigidBodyHandle handle, double dt){
        long now=body.getLevel().getGameTime();
        if((pilot!=null || director.scheduled()) && now>=expires)reset();
        if(!(cab instanceof CockpitControl control) || control.tuning().mode()!=TransportMode.AIRPLANE
                || cab.isRemoved() || !(dt>0 && dt<=.1) || !handle.isValid()){
            reset();
            return false;
        }
        var layout=NativeEngine.Layout.read(body);
        if(layout.fault()!=null || !cab.getBlockPos().equals(layout.cockpit())){
            reset();
            telemetry=new CockpitTelemetry(layout.fault()!=null?layout.fault():"ENGINE_LAYOUT_CHANGED",0,0,0,0,false);
            return false;
        }
        Direction nose=forward==null?layout.markers().forward():forward;
        if(nose==null)nose=cab.getBlockState().getValue(CockpitBlock.FACING);
        dynamics.step(body,handle,layout.parts(),nose,stick,director,limit/100d,dt);
        // Use this substep's tyre contacts. A bounced wheel, released key,
        // expired pilot or brake command must remove reverse power immediately.
        reverse=pilot!=null && !director.scheduled() && director.mode()!=FlightAssist.CRUISE
                && (stick&(PilotInput.REVERSE|3))==PilotInput.REVERSE && !dynamics.braking()
                && dynamics.nativeContacts()>=2 && dynamics.speed()<3 && dynamics.forwardSpeed()<=.45;
        reversePower=reverse && dynamics.forwardSpeed()>-REVERSE_SPEED ? Math.min(.5,limit/100d) : 0;
        throttle=reverse ? reversePower>0 : (pilot!=null || director.scheduled()) && director.power()>0;
        surfaces.control(director,stick,nose,body.getMassTracker().getCenterOfMass(),cab.getBlockPos(),now);
        left=right=0;
        detected=layout.engines().size();
        powered=0;
        if(throttle)for(var pos:layout.engines()){
            var be=NavigationAccess.entity(body.getLevel(),pos);
            if(!(be instanceof NativeEngine engine) || be.isRemoved() || !engine.availableToAirplane()
                    || !EngineControlState.enabled(be))continue;
            var jet=engine.nozzle(body);
            double force=accumulate(jet.arm(),jet.axis(),jet.capacity());
            if(be instanceof ShaftThruster.Motor motor)reportOutput(force,motor::showForce);
        }
        collecting=true;
        try {control.collectAirplaneEngines(body,throttle);}
        finally {collecting=false;}
        if(pilot!=null || director.scheduled())director.monitor(dynamics,detected,powered,throttle && !reverse,dt);
        String state=!throttle?"WAITING":powered>0?"CONTROLLED":"NO_ENABLED_ENGINES";
        if(detected!=telemetry.detected() || powered!=telemetry.controlled() || !state.equals(telemetry.state()))
            telemetry=new CockpitTelemetry(state,detected,powered,0,0,false);
        double thrust=left+right;
        if(!Double.isFinite(thrust))throw new IllegalStateException("Invalid airplane thrust");
        if(thrust>0){
            var mass=body.getMassTracker();
            if(reverse){
                // Limit acceleration even on a light craft with oversized motors.
                double room=REVERSE_SPEED+dynamics.forwardSpeed();
                double maximum=mass.getMass()*Math.min(1.6,Math.min(room/dt,.25+2*room));
                double ratio=Math.min(1,maximum/thrust);
                reversePower*=ratio;
                left*=ratio;
                right*=ratio;
                thrust=-(left+right);
                try {for(var out:outputs)out.report().accept(out.requested()*ratio);}
                finally {outputs.clear();}
            }else director.observeThrust(thrust/mass.getMass());
            thrustImpulse.set(forward.getStepX(),0,forward.getStepZ()).mul(thrust*dt);
            thrustBatch.reset();
            thrustBatch.applyImpulseAtPoint(mass,mass.getCenterOfMass(),thrustImpulse);
            handle.applyForcesAndReset(thrustBatch);
        }
        return true;
    }
}

