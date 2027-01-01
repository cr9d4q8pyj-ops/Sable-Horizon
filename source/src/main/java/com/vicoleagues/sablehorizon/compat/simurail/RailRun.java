package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.Station;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;
import static com.vicoleagues.sablehorizon.navigation.RailSchedule.rows;

/** A live service, reconstructed from the actual consist. No motor command or bypass
 * authority is stored in the timetable. A saved allocation is rechecked on reload. */
final class RailRun {
    final RailDispatch desk;
    final RailDrive drive;
    final RailService controller;
    final RailJunctions turns;
    final CompoundTag service;
    final UUID id;
    final ServerLevel level;
    final int length;
    final Vector3d heading=new Vector3d();
    Train train;
    long seen, since, serial;
    boolean hold, first, committed, approach, backingUp;
    double speed, distance=Double.NaN, ceiling=Double.POSITIVE_INFINITY;
    int queue;
    String waitReason="";
    Station target;
    RailJunctions.Probe probe;
    private UUID token=UUID.randomUUID();
    private long nextSurvey;
    private int index=-1;
    private final Deque<Event> history=new ArrayDeque<>();
    private record Event(UUID station,long plan,long actual,boolean depart) {}
    private long planned, due, actual;
    private UUID lastStop;

    RailRun(RailDispatch desk,Train consist,RailDrive drive,RailService controller,RailJunctions turns,CompoundTag tag) {
        this.desk=desk;this.drive=drive;this.controller=controller;this.turns=turns;service=tag;
        id=consist.root().getUniqueId();level=consist.root().getLevel();
        var bodies=new HashSet<ServerSubLevel>();
        bodies.add(consist.root());
        for(var wheel:consist.bogeys().keySet())bodies.add(NavigationAccess.subAt(level,wheel));
        double size=0;
        for(var car:bodies) {
            if(car==null)throw fault("connection");
            var b=car.getPlot().getBoundingBox();
            size+=Math.max(b.maxX()-b.minX(),b.maxZ()-b.minZ())+1;
        }
        length=(int)Math.ceil(size)+bodies.size()-1;
    }

    String token(){return token.toString();}
    void change(){token=UUID.randomUUID();}
    int priority(){return Math.clamp(service.getInt("Priority"),0,3);}
    CompoundTag row(){return rows(service).getCompound(service.getInt("Next"));}
    Station station(UUID key) {
        var s=NavigationData.get(level).stations.get(key);
        return s!=null && level.dimension().location().toString().equals(s.dimension())
                && s.settings().mode()==TransportMode.RAIL && s.settings().platform()!=null ? s:null;
    }
    Station scheduled(){return RailService.target(train,row());}
    private void resetLeg() {
        index=service.getInt("Next");serial=++desk.serial;since=seen;
        first=committed=approach=backingUp=false;queue=0;probe=null;target=null;
        actual=planned=0;distance=Double.NaN;nextSurvey=0;
        change();
    }
    void changedRoute(){
        service.remove("Assigned");service.remove("AssignedTrack");service.remove("Pinned");
        train.cab().setChanged();target=null;nextSurvey=0;committed=false;change();
    }
    private void assign(Station s,boolean pin) {
        if(!s.id().equals(row().getUUID("Station")) || pin) {
            service.putUUID("Assigned",s.id());service.putLong("AssignedTrack",s.settings().platform().track().asLong());
        } else { service.remove("Assigned");service.remove("AssignedTrack"); }
        service.putBoolean("Pinned",pin);
        train.cab().setChanged();
        if(target!=null && !s.id().equals(target.id()))RailStop.leave(train);
        target=s;change();
    }
    private boolean available(Station s) {
        var mark=s.settings().platform();
        return mark.intact(level) && NavigationAccess.entity(level,s.pos()) instanceof MachineInfoBlockEntity info
                && info.identifies(s.id()) && mark.equals(info.platform()) && !info.berth().occupiedByOther(seen,id)
                && !desk.reserved(this,s.id()) && !RailBlocks.occupied(level,mark.track(),mark.direction(),2,train);
    }
    RailJunctions.Probe inspect(Station s, CompoundTag leg,int passed) {
        var mark=s.settings().platform();
        return turns.probe(train,heading,mark.track(),mark.direction(),leg.getCompound("Tape"),passed,seen);
    }
    private Station choose(Station scheduled,Station current,CompoundTag leg,int passed) {
        var base=scheduled.settings().platform();
        Station best=null;
        double min=Double.POSITIVE_INFINITY;
        for(var option:NavigationData.get(level).stations.values()) {
            if(station(option.id())==null || !DispatchQueue.compatible(base,option.settings().platform(),length)
                    || !available(option))continue;
            try {
                var route=inspect(option,leg,passed);
                if(route.distance()<0 || !option.id().equals(current.id()) &&
                        (route.locked() || route.distance()<RailBraking.reserve(speed)+6))continue;
                if(route.issue().equals("section_closed") || route.issue().equals("switch_blocked"))continue;
                double score=route.distance()+desk.waiting(this,option.id())*160
                        +(Double.isFinite(route.blockedAt())?90:0)-(option.id().equals(current.id())?12:0);
                if(score<min || score==min && best!=null && option.id().compareTo(best.id())<0){min=score;best=option;}
            } catch (IllegalStateException unavailable) { /* Another direction, a cut or an incompatible tape. */ }
        }
        return best;
    }
    void redirect(UUID requested) {
        var next=station(requested);
        if(next==null || !DispatchQueue.compatible(scheduled().settings().platform(),next.settings().platform(),length))
            throw fault("platform_invalid");
        if(locked() || !available(next))throw fault("dispatch_locked");
        var check=inspect(next,row(),service.getInt("Passed"));
        if(check.locked() || Double.isFinite(check.blockedAt()) || check.distance()<RailBraking.reserve(speed)+6)
            throw fault("dispatch_locked");
        assign(next,true);probe=check;
    }

    boolean locked() {return committed || service.getBoolean("Held") || turns.crossing() || probe!=null && probe.locked();}
    boolean running(){return controller.automatic() || drive.manual();}
    DispatchQueue.Request request(){
        return new DispatchQueue.Request(committed,first,priority(),since,
                Double.isFinite(distance)?estimate(distance,row(),true):Long.MAX_VALUE,serial);
    }
    private void stop(String why,double at) {
        ceiling=Math.min(ceiling,Math.max(0,at));
        waitReason=why;
    }
    private Station allocation(Station booked) {
        boolean assigned=service.hasUUID("Assigned");
        var current=assigned?station(service.getUUID("Assigned")):booked;
        var base=booked.settings().platform();
        if(current==null || assigned && (current.settings().platform().track().asLong()!=service.getLong("AssignedTrack")
                || !DispatchQueue.compatible(base,current.settings().platform(),length)))throw fault("station_edited");
        boolean flexible=row().getBoolean("AutoPlatform");
        if(flexible && base.group().isEmpty())throw fault("group_invalid");
        if(!flexible && !assigned && base.length()<length)throw fault("platform_short");
        if(service.getBoolean("Held") || !controller.automatic() || controller.recording())return current;
        if(flexible && !service.getBoolean("Pinned") && !locked() && seen>=nextSurvey) {
            var best=choose(booked,current,row(),service.getInt("Passed"));
            nextSurvey=seen+15;
            if(best!=null && !best.id().equals(current.id())){assign(best,false);current=best;}
        }
        return current;
    }
    Station update(Train consist,Vector3dc forward,double velocity,long tick) {
        train=consist;heading.set(forward);speed=velocity;seen=tick;
        if(index!=service.getInt("Next"))resetLeg();
        ceiling=Double.POSITIVE_INFINITY; waitReason="";
        target=allocation(scheduled());
        var mark=target.settings().platform();
        if(service.getBoolean("Completed")){committed=false;return target;}
        if(hold && !service.getBoolean("Held"))stop("dispatch_hold",0);
        if(service.getBoolean("Held")) {committed=true;distance=0;return target;}
        if(!running() || controller.recording())return target;
        if(hold && !committed) {queue=0;approach=false;return target;}
        // Once within the stopping window the destination is immutable. Do not run
        // Dijkstra through a second lap when the first axle straddles the marker.
        if(committed && distance<1 && distance>=-.5)return target;
        try {
            probe=inspect(target,row(),service.getInt("Passed"));
            distance=probe.distance();
        } catch(IllegalStateException unavailable) {
            if(!controller.automatic())return target;
            if(committed && distance<2)return target;
            throw unavailable;
        }
        double entry=probe.entry();
        if(!Double.isFinite(entry) || distance-entry>Math.max(160,length+48))
            entry=Math.max(0,distance-Math.max(36,length+8));
        boolean joining=entry<Math.max(96,RailBraking.reserve(speed)+20);
        if(!approach && joining){since=tick;serial=++desk.serial;}
        approach=joining;
        backingUp=probe.issue().equals("signal_occupied") && probe.blockedAt()<entry;
        if(!committed && joining) {
            queue=desk.rank(this);
            if(queue>1 || mark.length()<length || !available(target)) {
                stop("dispatch_queue",entry-6);
            } else if(entry<=Math.max(38,RailBraking.reserve(speed)+8)) {
                committed=true;
                change();
            }
        }
        if(!joining && !committed)queue=0;
        return target;
    }

    void arrival(double remaining,boolean arrived) {
        if(Double.isFinite(remaining))distance=remaining;
        if(planned==0 && running() && Double.isFinite(distance))planned=(due>0?due:seen)+travel(distance);
        if(!arrived)return;
        committed=true;
        if(actual==0) {
            actual=seen;
            if(planned==0)planned=seen;
            log(new Event(target.id(),planned,seen,false));
        }
    }
    void depart(){
        if(target!=null && actual>0) {
            due=planned+row().getInt("Wait");
            log(new Event(target.id(),due,seen,true));lastStop=target.id();
        }
        service.remove("Assigned");service.remove("AssignedTrack");service.remove("Pinned");
        index=-1;committed=false;approach=false;first=false;change();
    }
    private void log(Event event) {
        history.addLast(event);
        while(history.size()>8)history.removeFirst();
    }
    boolean yielding(Station next,CompoundTag following) {
        if(hold){waitReason="dispatch_hold";return true;}
        var exit=inspect(next,following,0);
        if(desk.yieldAtMerge(this,exit)){waitReason="dispatch_yield";return true;}
        return false;
    }
    Station nextPlatform(CompoundTag next) {
        var booked=RailService.target(train,next);
        if(!next.getBoolean("AutoPlatform"))return booked;
        var selected=choose(booked,booked,next,0);
        if(selected==null)throw fault("dispatch_queue");
        return selected;
    }
    void provisional(Station next) {
        if(!next.id().equals(row().getUUID("Station")))assign(next,false);
    }
    private long estimate(double distance,CompoundTag leg,boolean live) {
        var profile=drive.profile();
        double limit=drive.segment(leg);
        if(live)limit=Math.min(limit,Math.min(turns.speedLimit(),turns.envelope().cap(profile,true)));
        double factor=RailPower.factor();
        double v=Math.max(.22,RailBraking.traction(limit,factor)*factor/1.125);
        double d=Math.max(0,distance);
        double from=live?Math.min(v,speed):0;
        double rate=profile.accelerationRate();
        double brake=profile.brakingRate();
        double peak=Math.min(v,Math.sqrt((2*d+from*from/rate)/(1/rate+1/brake)));
        double up=Math.max(0,(peak-from)/rate), down=peak/brake;
        double coast=Math.max(0,d-(peak+from)*up/2-peak*down/2);
        return Math.max(1,Math.round(20*(up+coast/v+down)));
    }
    long eta(){return seen+(actual!=0?0:estimate(distance,row(),true));}
    private long travel(double d){return estimate(d,row(),false)+2;}
    private static CompoundTag point(Event e) {
        var t=new CompoundTag();t.putString("Station",e.station.toString());t.putLong("Plan",e.plan);
        t.putLong("Actual",e.actual);t.putBoolean("Depart",e.depart);return t;
    }
    ListTag points() {
        var events=new ListTag();
        history.forEach(e->events.add(point(e)));
        if(target==null)return events;
        var plan=planned==0?seen+travel(Double.isFinite(distance)?distance:0):planned;
        if(actual==0)events.add(point(new Event(target.id(),plan,0,false)));
        var list=rows(service);
        if(list.size()>1) {
            plan+=row().getInt("Wait");
            events.add(point(new Event(target.id(),plan,0,true)));
            var following=list.getCompound((service.getInt("Next")+1)%list.size());
            var next=station(following.getUUID("Station"));
            if(next!=null)events.add(point(new Event(next.id(),plan+estimate(desk.metres(level,target,next),following,false)+2,0,false)));
        }
        return events;
    }
    Station from() {
        if(lastStop!=null)return station(lastStop);
        var list=rows(service);
        return station(list.getCompound(Math.floorMod(service.getInt("Next")-1,list.size())).getUUID("Station"));
    }
}
