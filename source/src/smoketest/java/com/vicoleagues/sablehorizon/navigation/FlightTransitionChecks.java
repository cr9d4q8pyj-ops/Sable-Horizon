package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitTuning;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Fixed state samples only; no game, physics integration or native engine allocator. */
public final class FlightTransitionChecks {
    private static final Vector3d DOCK=new Vector3d(40.5,74.5,30.5),ZERO=new Vector3d();
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static FlightLeg.Step sample(FlightLeg leg,Vector3d point,Vector3d velocity,Vector3d omega,double degrees){
        return leg.tick(point,velocity,omega,128,DOCK,100,true,Math.toRadians(degrees));
    }
    private static FlightLeg descending(){
        var leg=new FlightLeg();
        for(int i=0;i<4;i++){
            var target=leg.target(new Vector3d(0,128,0),128,DOCK);
            for(int j=0;j<5;j++)sample(leg,target,new Vector3d(.25,0,0),new Vector3d(0,.06,0),3);
        }
        check(leg.phase()==FlightLeg.Phase.DESCENDING,"Residual motion/three-degree error blocked transit");
        return leg;
    }
    private static void gates(){
        for(int failure=0;failure<4;failure++){
            var leg=new FlightLeg();var point=new Vector3d(0,128,0);leg.target(point,128,DOCK);
            var velocity=new Vector3d();var omega=new Vector3d();double angle=0;
            switch(failure){case 0->point.y+=1.01;case 1->velocity.x=.51;case 2->omega.y=.101;case 3->angle=5.01;}
            for(int i=0;i<40;i++)sample(leg,point,velocity,omega,angle);
            check(leg.phase()==FlightLeg.Phase.CLIMBING,"Unsafe transit bypassed gate "+failure);
        }
        for(int failure=0;failure<4;failure++){
            var leg=descending();var point=new Vector3d(DOCK);var velocity=new Vector3d();var omega=new Vector3d();double angle=0;
            switch(failure){case 0->point.y+=1.01;case 1->velocity.x=.201;case 2->omega.y=.051;case 3->angle=1.01;}
            for(int i=0;i<40;i++)check(!sample(leg,point,velocity,omega,angle).arrived(),"False arrival at boundary "+failure);
            check(leg.phase()==FlightLeg.Phase.DESCENDING,"Docking precision was relaxed "+failure);
        }
        var leg=descending();FlightLeg.Step step=null;
        var point=new Vector3d(DOCK).add(.4,0,0);var velocity=new Vector3d(.15,0,0);var omega=new Vector3d(0,.03,0);
        for(int i=0;i<19;i++)check(!sample(leg,point,velocity,omega,.9).arrived(),"Arrived before one stable second");
        check(sample(leg,point,velocity,omega,.9).arrived(),"Reasonable dock motion never arrived");
        for(int i=0;i<30;i++)sample(leg,point,velocity,omega,.9);
        int waited=leg.waited();
        for(int i=0;i<10;i++)sample(leg,new Vector3d(DOCK).add(2,0,0),ZERO,ZERO,3);
        check(leg.waited()==waited,"Small disturbance erased completed dwell time");
        leg=FlightLeg.load(leg.save());check(leg.waited()==waited,"Dwell progress lost on load");
        for(int i=0;i<19;i++)check(!sample(leg,point,velocity,omega,.9).departed(),"Departed before recovering stability");
        int departures=0;
        for(int i=0;i<120;i++){
            step=sample(leg,point,velocity,omega,.9);check(!step.arrived(),"Repeated arrival pulse after drift/load");
            if(step.departed()){departures++;break;}
        }
        check(departures==1,"Dwell never completed after disturbance");
    }
    private static Quaterniond tilted(double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Quaterniond().rotationY(.7).mul(new Quaterniond(Math.sin(half),0,0,Math.cos(half)));
    }
    private static void recovery(){
        var recovery=new FlightRecovery();var point=new Vector3d(5,100,10);var rotation=tilted(40);
        recovery.tick(point,ZERO,rotation,ZERO);
        check(recovery.active(),"Severe tilt did not enter recovery");
        check(recovery.target().equals(point),"Recovery did not capture its hover point");
        recovery.tick(new Vector3d(point).add(4,0,0),ZERO,rotation,ZERO);
        check(recovery.target().equals(point),"Recovery target chased a drifting vessel");
        var saved=recovery.save();var restored=new FlightRecovery();restored.load(saved);
        check(restored.active()&&restored.target().equals(point),"Recovery did not survive save/load");
        var guidance=new HoverGuidance();guidance.target(restored.target(),restored.orientation());
        var demand=guidance.compute(point,ZERO,rotation,ZERO,1,new Matrix3d(),new Vector3d(0,-9.81,0),.05);
        var tiltAxis=rotation.transform(new Vector3d(0,1,0)).cross(new Vector3d(0,1,0));
        check(demand.force().y>0&&demand.torque().dot(tiltAxis)>0,"Recovery lost lift compensation or corrective torque");
        var upright=restored.orientation();
        for(int i=0;i<19;i++)restored.tick(point,ZERO,upright,ZERO);
        check(restored.active(),"Recovery ended before one stable second");
        restored.tick(point,ZERO,tilted(3),ZERO);
        for(int i=0;i<19;i++)restored.tick(point,ZERO,upright,ZERO);
        check(restored.active(),"Recovery ignored a new disturbance");
        restored.tick(point,ZERO,upright,ZERO);check(!restored.active(),"Recovery never released stable vessel");
        var yaw=new FlightRecovery();yaw.tick(point,ZERO,new Quaterniond().rotationY(2),new Vector3d(0,.5,0));
        check(!yaw.active(),"Normal yaw turn triggered loss-of-control protection");
        yaw.tick(point,ZERO,new Quaterniond(),new Vector3d(.8,0,0));check(yaw.active(),"Rapid tipping was ignored");
        yaw.clear();check(!yaw.active(),"Manual clearing left recovery active");
        yaw.start(point,new Quaterniond());check(yaw.active(),"No-progress recovery could not start while level");
        for(int i=0;i<200;i++)yaw.tick(point,ZERO,tilted(10),ZERO);
        check(yaw.active(),"Recovery timed out and cut control before stable");
        var data=new NavigationData();var a=UUID.randomUUID();var b=UUID.randomUUID();
        data.station(new NavigationData.Station(a,"minecraft:overworld",new BlockPos(0,64,0),"A"));
        data.station(new NavigationData.Station(b,"minecraft:overworld",new BlockPos(40,64,0),"B"));
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a,100),new NavigationRoute.Stop(b,100)));
        var binding=new NavigationData.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"minecraft:overworld",route);
        binding.recovery.start(point,rotation);binding.next=1;data.bindings.put(binding.vehicle,binding);
        var loaded=NavigationData.load(data.save(new CompoundTag(),null),null).bindings.get(binding.vehicle);
        check(loaded.recovery.active()&&loaded.next==1&&loaded.route.equals(route),"Recovery changed flight binding/progress");
    }
    private static void pdSources(){
        var tuning=new CockpitTuning();var template=NavigationPidSettings.parse("1,2,3,4,5,6,7,8");
        check(tuning.source(false).equals("default")&&tuning.source(true).equals("schedule"),"Incorrect initial PD source");
        var local=NavigationPidSettings.parse("8,7,6,5,4,3,2,1");tuning.set(local);
        check(tuning.source(true).equals("cockpit")&&tuning.effective(template).equals(local),"Cockpit PD does not take priority");
        var saved=new CompoundTag();tuning.save(saved);var restored=new CockpitTuning();restored.load(saved);
        check(restored.source(false).equals("cockpit")&&restored.effective(NavigationPidSettings.DEFAULT).equals(local),"Saved source lost on load/rebind");
    }
    public static void main(String[] args){gates();recovery();pdSources();System.out.println("FLIGHT_TRANSITIONS passed: transit residuals, strict dock boundaries, resumable dwell, one arrival edge, fixed recovery target, leveling force/torque, persistence, stable recovery release, PD source/priority.");}
}
