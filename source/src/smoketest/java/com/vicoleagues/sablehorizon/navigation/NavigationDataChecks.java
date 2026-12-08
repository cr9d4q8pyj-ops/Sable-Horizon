package com.vicoleagues.sablehorizon.navigation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Standalone data/math checks. Does not instantiate a server, world, loader or client. */
public final class NavigationDataChecks {
    private static void check(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
    public static void main(String[] arguments) {
        var a=UUID.randomUUID();var b=UUID.randomUUID();var vehicle=UUID.randomUUID();
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(a,100),new NavigationRoute.Stop(b,200)),144);
        check(NavigationRoute.load(route.save()).equals(route),"route serialization changed order or wait times");
        var legacy=route.save();legacy.remove("CruiseY");check(NavigationRoute.load(legacy).cruiseHeight()==128,"legacy route has no default height");
        boolean heightRejected=false;try{new NavigationRoute(route.stops(),Integer.MAX_VALUE);}catch(IllegalArgumentException expected){heightRejected=true;}check(heightRejected,"unbounded cruise altitude accepted");
        check(!new NavigationRoute(List.of(new NavigationRoute.Stop(a,0),new NavigationRoute.Stop(a,0))).hasTwoStations(),"same station twice counted as two stations");
        boolean rejected=false;try { new NavigationRoute.Stop(a,-1); }catch(IllegalArgumentException expected){rejected=true;}check(rejected,"negative wait accepted");
        var tooMany=new ArrayList<NavigationRoute.Stop>();for(int i=0;i<33;i++)tooMany.add(new NavigationRoute.Stop(a,0));
        rejected=false;try{new NavigationRoute(tooMany);}catch(IllegalArgumentException expected){rejected=true;}check(rejected,"unbounded route accepted");
        var data=new NavigationData();var sa=new NavigationData.Station(a,"minecraft:overworld",new BlockPos(3,64,-2),"A");
        var sb=new NavigationData.Station(b,"minecraft:overworld",new BlockPos(12,64,7),"B");data.station(sa);data.station(sb);
        check(sa.target().equals(new Vector3d(3.5,74.5,-1.5)),"target is not exactly station center + 10 Y");
        check(data.valid("minecraft:overworld",route),"valid route rejected");
        check(!data.valid(sa.dimension(),new NavigationRoute(route.stops(),70)),"cruise below docking height accepted");
        data.station(new NavigationData.Station(b,sb.dimension(),sa.pos(),"Same location"));check(!data.valid(sa.dimension(),route),"two IDs at one location counted as two physical stations");data.station(sb);
        data.station(new NavigationData.Station(a,sa.dimension(),sa.pos(),"Renamed"));check(data.valid(sa.dimension(),route),"rename broke station identity");
        var binding=new NavigationData.Binding(vehicle,UUID.randomUUID(),UUID.randomUUID(),sa.dimension(),route);binding.next=1;binding.paused=true;data.bindings.put(vehicle,binding);
        var saved=data.save(new CompoundTag(),null);var restored=NavigationData.load(saved,null);
        check(restored.bindings.get(vehicle).next==1&&restored.bindings.get(vehicle).paused,"progress/pause did not survive serialization");
        check(restored.valid(sa.dimension(),restored.bindings.get(vehicle).route),"restored route lost station references");
        var invalid=new CompoundTag();invalid.putString("Name","bad");saved.getList("Stations",Tag.TAG_COMPOUND).add(invalid);
        check(NavigationData.load(saved,null).stations.size()==2,"bad station prevented good stations from loading");
        restored.removeStation(a);check(!restored.valid(sa.dimension(),route),"deleted station remained valid");
        data.station(new NavigationData.Station(b,"minecraft:the_nether",sb.pos(),"Other dimension"));check(!data.valid(sa.dimension(),route),"cross-dimensional route accepted");
        System.out.println("DATA_CHECKS passed: route bounds, UUID identity, save/load, bad-entry isolation, same-dimension validation, exact target offset.");
        packets();
        flightPhases();
        poseMotion();
        heading();
        guidance(1.0/20);guidance(1.0/120);
        phasedGuidance(1.0/20);phasedGuidance(1.0/120);
    }
    private static void heading(){
        for(var local:net.minecraft.core.Direction.Plane.HORIZONTAL)for(var target:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var travel=new Vector3d(target.getStepX(),0,target.getStepZ());
            var rotation=HeadingGuidance.orientation(local,travel,new Quaterniond());
            var forward=rotation.transform(new Vector3d(local.getStepX(),0,local.getStepZ()));
            check(forward.distance(travel)<1e-9,"heading reversed: "+local+" -> "+target);
            check(rotation.transform(new Vector3d(0,1,0)).distance(new Vector3d(0,1,0))<1e-9,"heading introduced pitch/roll");
        }
        var previous=new Quaterniond().rotationY(0.7);
        check(HeadingGuidance.orientation(net.minecraft.core.Direction.NORTH,new Vector3d(0,10,0),previous).equals(previous),"vertical travel changed yaw");
        check(HeadingGuidance.orientation(null,new Vector3d(5,0,0),previous).equals(previous),"legacy craft lost bound orientation");
        System.out.println("HEADING_CHECKS passed: all 16 local/world headings, upright pose, zero-horizontal and missing-marker fallback.");
    }
    private static void poseMotion() {
        var motion=new PoseMotion();var point=new Vector3d(23000.5,146,34000.5);var rotation=new Quaterniond();
        var residual=new Vector3d(0,-0.13,0.09);var zero=new Vector3d();
        check(motion.sample(point,rotation,10,residual,zero).velocity().equals(residual),"first motion sample did not use native fallback");
        check(motion.sample(point,rotation,11,residual,zero).velocity().length()==0,"stationary authoritative pose inherited substep residual velocity");
        point.x+=0.01;rotation.rotateY(0.005);
        var moving=motion.sample(point,rotation,12,zero,zero);
        check(Math.abs(moving.velocity().x-0.2)<1e-8,"observed motion failed to detect actual translation");
        check(Math.abs(moving.omega().length()-0.1)<1e-8,"observed motion failed to detect actual rotation");
        check(motion.sample(point,rotation,50,residual,zero).velocity().equals(residual),"motion sampling gap created false zero speed");
        System.out.println("POSE_MOTION_CHECKS passed: native fallback on first/gapped samples, stationary pose residual rejection, real translation and rotation detection.");
    }
    private static void flightPhases() {
        var leg=new FlightLeg();var point=new Vector3d(2,80,3);var zero=new Vector3d();var dock=new Vector3d(20.5,74.5,30.5);
        var step=leg.tick(point,zero,zero,128,dock,100);
        check(step.target().equals(new Vector3d(2,128,3)),"initial climb drifted horizontally toward destination");
        point.set(step.target());
        for(int i=0;i<5;i++)step=leg.tick(point,zero,zero,128,dock,100);
        check(leg.phase()==FlightLeg.Phase.CRUISING&&step.target().equals(new Vector3d(dock.x,128,dock.z)),"cruise did not wait for initial altitude");
        leg=FlightLeg.load(leg.save());check(leg.phase()==FlightLeg.Phase.CRUISING,"cruise phase was not restored");
        point.set(step.target());
        for(int i=0;i<5;i++)step=leg.tick(point,zero,zero,128,dock,100);
        check(leg.phase()==FlightLeg.Phase.DESCENDING&&step.target().equals(dock),"descent began before reaching destination X/Z");
        point.set(dock);int arrivals=0;
        for(int i=0;i<40;i++) { step=leg.tick(point,zero,zero,128,dock,100);if(step.arrived())arrivals++; }
        check(arrivals==1&&!step.departed(),"arrival was repeated or station wait was skipped");
        point.y+=1;for(int i=0;i<5;i++)check(!leg.tick(point,zero,zero,128,dock,100).arrived(),"drift generated another arrival");point.set(dock);
        leg=FlightLeg.load(leg.save());
        for(int i=0;i<120;i++) { step=leg.tick(point,zero,zero,128,dock,100);check(!step.arrived(),"restored docked leg repeated arrival pulse"); }
        check(step.departed(),"docked leg never completed waiting");
        leg.restart();check(leg.target(point,128,dock).equals(new Vector3d(point.x,128,point.z)),"next leg did not start with a vertical climb");
        System.out.println("FLIGHT_PHASE_CHECKS passed: climb before cruise, descend only above destination, phase save/load, one arrival edge, drift/restart does not replay arrival.");
    }
    private static void phasedGuidance(double physicsStep) {
        var guidance=new HoverGuidance();var leg=new FlightLeg();var position=new Vector3d(0,70,0);var velocity=new Vector3d();var zero=new Vector3d();
        var gravity=new Vector3d(0,-9.81,0);var inertia=new Matrix3d().scaling(300);var attitude=new Quaterniond();
        var docks=List.of(new Vector3d(20.5,74.5,-6.5),new Vector3d(-12.5,80.5,17.5));
        int next=0,arrivals=0,gameTicks=0;double maxDockError=0;
        var phases=java.util.EnumSet.noneOf(FlightLeg.Phase.class);
        while(arrivals<3&&gameTicks++<6000) {
            phases.add(leg.phase());var dock=docks.get(next);
            var step=leg.tick(position,velocity,zero,96,dock,40);
            if(step.arrived()) {
                // This legacy simulation has no direction marker and skips the two turn gates.
                check(phases.containsAll(java.util.EnumSet.of(FlightLeg.Phase.CLIMBING,FlightLeg.Phase.CRUISING,FlightLeg.Phase.DESCENDING)),"a leg skipped a flight phase");
                arrivals++;maxDockError=Math.max(maxDockError,position.distance(dock));
            }
            if(step.departed()) {next=(next+1)%docks.size();leg.restart();phases.clear();}
            guidance.target(leg.target(position,96,docks.get(next)),attitude);
            for(int i=0;i<Math.round(0.05/physicsStep);i++) {
                var demand=guidance.compute(position,velocity,attitude,zero,500,inertia,gravity,physicsStep);
                velocity.fma(physicsStep,new Vector3d(demand.force()).div(500).add(gravity));position.fma(physicsStep,velocity);
            }
        }
        check(arrivals==3,"phased guidance did not complete A-B-A: "+arrivals);
        System.out.println("PHASED_GUIDANCE_CHECK physicsStep="+physicsStep+" A-B-A completed in "+gameTicks+" game ticks; arrival max error="+maxDockError+" blocks (ideal model only).");
    }
    private static void packets() {
        var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
        try {
            var action=new NavigationNetwork.Action(7,NavigationMenu.RENAME,"中央港",0,0);
            NavigationNetwork.Action.CODEC.encode(buffer,action);check(NavigationNetwork.Action.CODEC.decode(buffer).equals(action),"action packet round-trip failed");
            buffer.clear();var tag=new CompoundTag();tag.putString("Name","中央港");
            var snapshot=new NavigationNetwork.Snapshot(7,tag);NavigationNetwork.Snapshot.CODEC.encode(buffer,snapshot);
            check(NavigationNetwork.Snapshot.CODEC.decode(buffer).equals(snapshot),"snapshot packet round-trip failed");
            buffer.clear();boolean rejected=false;
            try{NavigationNetwork.Action.CODEC.encode(buffer,new NavigationNetwork.Action(7,1,"x".repeat(257),0,0));}catch(RuntimeException expected){rejected=true;}
            check(rejected,"oversized action text was accepted");
            buffer.clear();var huge=new CompoundTag();huge.putByteArray("Huge",new byte[70000]);NavigationNetwork.Snapshot.CODEC.encode(buffer,new NavigationNetwork.Snapshot(7,huge));
            rejected=false;try{NavigationNetwork.Snapshot.CODEC.decode(buffer);}catch(RuntimeException expected){rejected=true;}check(rejected,"oversized snapshot NBT was accepted");
            System.out.println("PACKET_CHECKS passed: action/snapshot round-trip, bounded text and 64 KiB NBT rejection. No connection or server was created.");
        } finally { buffer.release(); }
    }
    private static void guidance(double step) {
        var guidance=new HoverGuidance();var position=new Vector3d(0,70,0);var velocity=new Vector3d();var omega=new Vector3d();
        var rotation=new Quaterniond().rotateZ(0.2);var gravity=new Vector3d(0,-9.81,0);double mass=500;
        var inertia=new Matrix3d().scaling(300,300,300);double maximumError=0;
        for(var target:List.of(new Vector3d(3.5,74.5,-1.5),new Vector3d(12.5,74.5,7.5),new Vector3d(3.5,74.5,-1.5))) {
            guidance.target(target,new Quaterniond());
            for(int tick=0;tick<(int)(30/step);tick++) {
                var demand=guidance.compute(position,velocity,rotation,omega,mass,inertia,gravity,step);
                velocity.fma(step,new Vector3d(demand.force()).div(mass).add(gravity));position.fma(step,velocity);
                omega.fma(step,new Vector3d(demand.torque()).div(300));rotation.integrate(step,omega.x,omega.y,omega.z).normalize();
            }
            maximumError=Math.max(maximumError,position.distance(target));
            check(position.distance(target)<0.05&&velocity.length()<0.05,"guidance did not settle: "+position+" -> "+target);
            check(rotation.angle()<0.01,"attitude did not settle");
        }
        System.out.println("GUIDANCE_CHECK step="+step+" three legs settled; maximum final error="+maximumError+" blocks (ideal Newtonian simulation, not Minecraft acceptance).");
    }
}
