package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;
import static com.vicoleagues.sablehorizon.navigation.RailSchedule.*;

/** One service per cab. Only the route, target and committed recordings survive unloading.
 * Reopening a world never restarts the motors. A stopped train has to prove its arrival again. */
final class RailService {
    static final String KEY="Service";
    private static final String PREFIX="sablehorizon.rail.";
    private final RailJunctions turns;
    private record Preview(UUID player, UUID book, CompoundTag draft, long tick) {}
    private Preview preview;
    private boolean automatic, arrived, reviewing;
    private CompoundTag capture;
    private int dwell, stationary;
    private long last=Long.MIN_VALUE;
    private double remaining=Double.NaN;
    private String reason="";
    private int rpm;
    private double approachLimit;
    private String limiting="station";
    double approachLimit(){return approachLimit;}
    String limiting(){return limiting;}
    private RailRun dispatch;
    boolean arrived(){return arrived;}
    boolean held(){return dispatch!=null && dispatch.hold;}
    String reason(){return reason;}
    void reassign(){
        if(dispatch!=null) {
            if(dispatch.locked())throw fault("dispatch_locked");
            dispatch.changedRoute();
        }
    }
    void policyChanged(){if(dispatch!=null)dispatch.change();}

    RailService(RailJunctions turns) {this.turns=turns;}
    boolean automatic(){return automatic;}
    boolean recording(){return capture!=null;}
    int rpm(){return rpm;}
    void clear() {
        pause();
        dispatch=null;
        capture=null;
        preview=null;
        arrived=reviewing=false;
        remaining=Double.NaN;
        reason="";
        dwell=0;
        last=Long.MIN_VALUE;
    }
    void pause() {
        automatic=false;
        rpm=stationary=0;
        if(capture==null)turns.finishLeg();
    }

    void schedule(ServerPlayer p, Train train, CompoundTag group, ItemStack stack) {
        var level=train.root().getLevel();
        var route=NavigationRoute.fromItem(stack);
        var data=NavigationData.get(level);
        if (!stack.is(CockpitContent.SCHEDULE.get()) || !valid(data,level.dimension().location().toString(),route))
            throw fault("bad_book");
        if(NavigationRoute.itemId(stack)==null)NavigationRoute.toItem(stack,route);
        var id=NavigationRoute.itemId(stack);
        var draft=prepare(data,route.stops(),group.getCompound(KEY));
        var now=level.getGameTime();
        if (preview==null || !preview.book.equals(id) || !preview.player.equals(p.getUUID())
                || !preview.draft.equals(draft) || now<=preview.tick || now-preview.tick>300) {
            preview=new Preview(p.getUUID(),id,draft,now);
            var names=route.stops().stream().map(s->data.stations.get(s.station()).name()).toList();
            p.displayClientMessage(Component.translatable(PREFIX+"confirm_book",train.cars(),String.join(" → ",names)),false);
            return;
        }
        RailStop.leave(train);
        clear();
        draft.putUUID("Book",id);
        group.put(KEY,draft);
        changed(train,draft);
        p.displayClientMessage(Component.translatable(PREFIX+"book_saved",route.stops().size()),false);
    }

    static void changed(Train train,CompoundTag service) {
        service.putUUID("Revision",UUID.randomUUID());
        train.cab().setChanged();
    }
    private static CompoundTag row(CompoundTag service) {
        int index=service.getInt("Next");
        var all=rows(service);
        if(index<0 || index>=all.size() || all.size()>NavigationRoute.MAX_STOPS)throw fault("bad_book");
        return all.getCompound(index);
    }
    static NavigationData.Station target(Train train,CompoundTag entry) {
        var level=train.root().getLevel();
        var station=NavigationData.get(level).stations.get(entry.getUUID("Station"));
        if(station==null || !station.dimension().equals(level.dimension().location().toString())
                || station.settings().mode()!=TransportMode.RAIL)throw fault("bad_book");
        var mark=station.settings().platform();
        if(mark==null || mark.track().asLong()!=entry.getLong("Track")
                || !mark.direction().getName().equals(entry.getString("Entry")))throw fault("station_edited");
        return station;
    }
    private void advance(Train train,CompoundTag service) {
        if(dispatch!=null)dispatch.depart();
        RailStop.leave(train);
        service.putInt("Next",(service.getInt("Next")+1)%rows(service).size());
        service.remove("Passed");
        service.remove("Held");
        changed(train,service);
        turns.finishLeg();
        dwell=stationary=rpm=0;
        arrived=false;
        remaining=Double.NaN;
        reason="";
    }
    void manual(Train train,CompoundTag service,int requested) {
        if(dispatch!=null && (dispatch.hold || Double.isFinite(dispatch.ceiling) && dispatch.ceiling<=RailBraking.reserve(dispatch.speed)))
            throw fault("dispatch_hold");
        if(capture!=null && (requested<0 || reviewing))throw fault("recording");
        if(!service.getBoolean("Held"))return;
        var entry=row(service);
        if(!arrived || dwell<entry.getInt("Wait"))throw fault("need_stop");
        if(entry.getBoolean("WaitForSignal") && !DepartureSignal.powered(train.root().getLevel(),effective(train,entry)))
            throw fault("await_signal");
        if(rows(service).size()==1) {
            RailStop.leave(train);
            if(dispatch!=null)dispatch.depart();
            service.remove("Held");
            service.putBoolean("Completed",true);
            arrived=false;
            dwell=0;
            changed(train,service);
            return;
        }
        if(requested<0)throw fault("need_stop");
        var following=rows(service).getCompound((service.getInt("Next")+1)%rows(service).size());
        if(dispatch!=null && dispatch.yielding(target(train,following),following))throw fault(dispatch.waitReason);
        advance(train,service);
    }
    void command(Train train,CompoundTag group,int action,int index) {
        var service=group.getCompound(KEY);
        var entry=row(service);
        int next=service.getInt("Next");
        if(index<0 || index>=rows(service).size() || (action!=CLEAR_LEG && index!=next))throw fault("stale");
        if(automatic && action!=PAUSE)throw fault("pause_first");
        if(capture!=null && action!=ACCEPT && action!=CANCEL && action!=PAUSE)throw fault("recording");
        switch(action) {
            case START -> {
                target(train,entry);
                service.remove("Completed");
                turns.finishLeg();
                turns.resume(service.getInt("Passed"));
                automatic=true;
                stationary=0;
            }
            case PAUSE -> pause();
            case RECORD -> {
                if(dispatch!=null && dispatch.hold)throw fault("dispatch_hold");
                if(!arrived || rows(service).size()<2)throw fault("need_stop");
                if(dwell<entry.getInt("Wait"))throw fault("need_stop");
                if(entry.getBoolean("WaitForSignal") && !DepartureSignal.powered(train.root().getLevel(),effective(train,entry)))
                    throw fault("await_signal");
                var leg=rows(service).getCompound((next+1)%rows(service).size());
                if(dispatch!=null && dispatch.yielding(target(train,leg),leg))throw fault(dispatch.waitReason);
                advance(train,service);
                capture=new CompoundTag();
                capture.putInt("Version",1);
                capture.put("Moves",new ListTag());
                reviewing=false;
            }
            case ACCEPT -> {
                if(!arrived || capture==null || !reviewing)throw fault("need_stop");
                entry.put("Tape",capture.copy());
                entry.remove("Taught");entry.remove("Mapped");clearBypass(entry);
                capture=null;
                reviewing=false;
                service.remove("Passed");
                turns.finishLeg();
            }
            case CANCEL -> {
                if(capture==null)throw fault("input");
                capture=null;
                reviewing=false;
                turns.finishLeg();
            }
            case CLEAR_LEG -> {
                if(!rows(service).getCompound(index).contains("Tape"))throw fault("input");
                var clear=rows(service).getCompound(index);
                clear.remove("Tape");
                if(clear.contains("Taught"))clear.put("Tape",clear.getCompound("Taught").copy());
                clear.remove("Taught");clear.remove("Mapped");clearBypass(clear);
                if(index==next)service.remove("Passed");
                turns.finishLeg();
            }
            case REMOVE -> {
                RailStop.leave(train);
                clear();
                group.remove(KEY);
                train.cab().setChanged();
                return;
            }
            default -> throw fault("input");
        }
        preview=null;
        reason="";
        changed(train,service);
        if(dispatch!=null)dispatch.change();
    }
    private NavigationData.Station effective(Train train,CompoundTag entry) {
        return dispatch!=null && dispatch.target!=null ? dispatch.target : target(train,entry);
    }

    // Observe scheduled manual arrivals too. Calling twice for the same server tick never
    // consumes two dwell ticks or two stops, even when the pilot sends several inputs.
    void update(RailDrive drive,Train train,CompoundTag service,Vector3dc heading,double speed,long now) {
        if(now==last)return;
        if(last!=now-1)dwell=0;
        last=now;
        rpm=0;
        approachLimit=0;
        limiting="station";
        var entry=row(service);
        int next=service.getInt("Next");
        dispatch=RailDispatch.register(train,drive,this,turns,service);
        var station=dispatch.update(train,heading,speed,now);
        var mark=station.settings().platform();
        if(service.getBoolean("Completed")) {RailStop.leave(train);remaining=Double.NaN;return;}
        boolean mayStop=dispatch.committed || capture!=null || service.getBoolean("Held");
        var visit=RailStop.visit(train,station.id(),next,mayStop);
        remaining=visit.distance();
        reason=visit.issue();
        arrived=visit.arrived();
        dispatch.arrival(remaining,arrived);
        if(!dispatch.waitReason.isEmpty())reason=PREFIX+dispatch.waitReason;
        if(arrived) {
            stationary=0;
            if(!service.getBoolean("Held")) {
                service.putBoolean("Held",true);
                train.cab().setChanged();
            }
            if(capture!=null)reviewing=true;
            int wait=Math.clamp(entry.getInt("Wait"),0,NavigationRoute.MAX_WAIT_TICKS);
            if(dwell<wait){dwell++;return;}
            if(entry.getBoolean("WaitForSignal") && !DepartureSignal.powered(train.root().getLevel(),station)){
                reason=PREFIX+"await_signal";return;
            }
            if(automatic && rows(service).size()==1){pause();return;}
            if(!automatic)return;
            // Check that the outgoing route is usable before cancelling a stop.
            var following=rows(service).getCompound((next+1)%rows(service).size());
            NavigationData.Station upcoming;
            try {
                upcoming=dispatch.nextPlatform(following);
                if(dispatch.yielding(upcoming,following)) {
                    reason=PREFIX+dispatch.waitReason;return;
                }
                var goal=upcoming.settings().platform();
                turns.finishLeg();
                turns.plan(train,heading,goal.track(),goal.direction(),following.getCompound("Tape"),false,now);
            } catch(IllegalStateException error) {
                // An unavailable departure must never extinguish an already proven arrival.
                if(error.getMessage()==null || !error.getMessage().startsWith(PREFIX))throw error;
                reason=error.getMessage();
                return;
            }
            if(turns.signalDistance()<=5+RailBraking.reserve(speed)) {
                reason=PREFIX+turns.signalIssue();return;
            }
            advance(train,service);
            dispatch.provisional(upcoming);
            return;
        }
        dwell=0;
        if(capture!=null && !reviewing) {
            if(!Double.isFinite(remaining) || remaining>.3)
                turns.plan(train,heading,mark.track(),mark.direction(),capture,true,now);
            return;
        }
        if(!automatic)return;
        // A missed mark must not become a new lap around a ring. A reloaded occupied
        // platform can only release the train after a fresh dwell and signal check.
        if(Double.isFinite(remaining) && remaining<-.5)throw fault("overrun");
        if(service.getBoolean("Held") || Double.isFinite(remaining) && remaining<=.22) {
            if(++stationary>100)throw fault("mark_reenter");
            return;
        }
        double route=turns.plan(train,heading,mark.track(),mark.direction(),entry.getCompound("Tape"),false,now,dispatch.ceiling);
        if(!Double.isFinite(route))throw fault("bad_book");
        if(route<0)throw fault("overrun");
        if(!Double.isFinite(remaining))remaining=route;
        double allowed=Math.min(remaining,dispatch.ceiling);
        if(!visit.reserved() && Double.isFinite(visit.distance())) {
            allowed-=5;
            if(reason.isEmpty())reason=PREFIX+"mark_busy";
        }
        if(turns.signalDistance()-5<allowed) {
            allowed=turns.signalDistance()-5;
            if(!turns.signalIssue().isEmpty())reason=PREFIX+turns.signalIssue();
        }
        var policy=drive.profile();
        double target=Math.min(turns.speedLimit(),drive.segment(entry));
        target=Math.min(target,turns.envelope().cap(policy,true));
        double approach=RailBraking.approach(mark.limit(),remaining-50,policy.brakingRate());
        double stop=RailBraking.stoppingLimit(allowed,policy);
        approachLimit=Math.min(stop,approach);
        if(stop<=approach && allowed<remaining)limiting="signal";
        rpm=RailBraking.rpm(allowed,speed,Math.min(target,approach),policy,RailPower.factor());
        if(rpm>0 && speed<.02) {
            if(++stationary>120)throw fault("stalled");
        } else stationary=0;
    }
    void remember(Train train,CompoundTag service) {
        if(!automatic || !row(service).contains("Tape") || arrived)return;
        int n=turns.passed();
        if(n!=service.getInt("Passed")){
            service.putInt("Passed",n);
            train.cab().setChanged();
        }
    }
    boolean stopManual(double speed) {
        return dispatch!=null && (dispatch.hold || dispatch.ceiling<=RailBraking.reserve(speed));
    }
    void describe(ServerPlayer player,CompoundTag service,CompoundTag out) {
        if(!service.hasUUID("Revision"))return;
        out.putString("RailRevision",service.getUUID("Revision").toString());
        out.putBoolean("RailAuto",automatic);
        out.putBoolean("RailArrived",arrived);
        out.putBoolean("RailRecording",capture!=null);
        out.putBoolean("RailReview",reviewing);
        out.putInt("RailNext",service.getInt("Next"));
        out.putInt("RailDwell",dwell);
        out.putInt("RailPriority",service.getInt("Priority"));
        out.putInt("RailRPM",rpm);
        out.putString("RailReason",reason);
        if(Double.isFinite(remaining))out.putDouble("RailDistance",remaining);
        if(capture!=null)out.putString("RailCapture",RailJunctions.tapeSummary(capture));
        var data=NavigationData.get(player.serverLevel());
        var result=new ListTag();
        for(var raw:rows(service)) {
            if(result.size()>=NavigationRoute.MAX_STOPS)break;
            var entry=(CompoundTag)raw;
            var stop=entry.hasUUID("Station")?data.stations.get(entry.getUUID("Station")):null;
            var display=new CompoundTag();
            display.putBoolean("AutoPlatform",entry.getBoolean("AutoPlatform"));
            if(entry.getBoolean("Mapped"))display.putBoolean("Mapped",true);
            if(entry.contains("LegSpeed"))display.putInt("LegSpeed",entry.getInt("LegSpeed"));
            if(result.size()==service.getInt("Next") && dispatch!=null && dispatch.target!=null)stop=dispatch.target;
            display.putString("Name",stop==null?"?":stop.name());
            display.putInt("Wait",entry.getInt("Wait")/20);
            display.putBoolean("Signal",entry.getBoolean("WaitForSignal"));
            display.putString("Entry",entry.getString("Entry"));
            if(entry.contains("Tape",Tag.TAG_COMPOUND)) {
                try { display.putString("Tape",RailJunctions.tapeSummary(entry.getCompound("Tape"))); }
                catch(IllegalStateException invalid) { display.putString("Tape","?"); }
            }
            result.add(display);
        }
        out.put("RailStops",result);
    }
}
