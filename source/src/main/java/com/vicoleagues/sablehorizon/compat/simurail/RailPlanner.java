package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.Station;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute.Stop;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;
import static com.vicoleagues.sablehorizon.navigation.RailSchedule.rows;

/** This object lives on the open menu, never in a save or a static player map.
 * Only the server sees the track nodes, move tapes and candidate station UUIDs. */
final class RailPlanner implements RailPlan {
    private static final int PAGE_SIZE=24;
    private final ServerLevel level;
    private final BlockEntity desk, cab;
    private final UUID actor, root;
    private final RailDrive drive;
    private final String revision;
    private final CompoundTag original;
    private final NavigationData data;
    private final List<Station> stations;
    private final Map<UUID,Station> catalog=new HashMap<>();
    private final Deque<Undo> history=new ArrayDeque<>();
    private final Map<RailPlatform,RailPath.Start> starts=new HashMap<>();
    private final String name;
    private CompoundTag draft, view;
    private RailProfile profile;
    private int selected,page;
    private record Undo(CompoundTag service,RailProfile policy,int row) {}
    private String token;

    static RailPlan open(ServerPlayer player,BlockEntity desk,String target) {
        var level=player.serverLevel();
        if(desk==null || desk.isRemoved() || !player.isAlive() || player.isSpectator()
                || !NavigationAccess.inReach(player,level,desk.getBlockPos())
                || NavigationAccess.entity(level,desk.getBlockPos())!=desk)throw fault("owner");
        ServerSubLevel body;
        if(desk instanceof CockpitControl cockpit && cockpit.tuning().railway() && target.isEmpty()) {
            body=NavigationAccess.subAt(level,desk.getBlockPos());
        } else if(desk instanceof MachineInfoBlockEntity && desk.getBlockState().is(CockpitContent.RADAR.get())
                && !target.isEmpty() && SubLevelContainer.getContainer(level).getSubLevel(UUID.fromString(target))
                    instanceof ServerSubLevel sub) {
            body=sub;
        } else throw fault("stale");
        if(body==null || body.isRemoved())throw fault("assemble");
        var layout=RailConsist.discover(body);
        var master=layout.primary();
        var train=layout.from(master);
        if(train.root()!=body || target.isEmpty() && master!=desk)throw fault("standby");
        if(!RailConsist.drive(master).activeGroup())throw fault("unbound");
        return new RailPlanner(player,desk,layout,train);
    }

    private RailPlanner(ServerPlayer p,BlockEntity desk,RailConsist.Layout layout,Train train) {
        this.desk=desk;level=p.serverLevel();cab=train.cab();
        actor=p.getUUID();root=train.root().getUniqueId();
        drive=RailConsist.drive(cab);
        revision=layout.revision();
        data=NavigationData.get(level);
        name=drive.serviceName(NavigationService.vehicleName(train.root()));
        original=drive.timetable();draft=original.copy();
        selected=Math.clamp(draft.getInt("Next"),0,Math.max(0,rows(draft).size()-1));
        if(rows(draft).size()>NavigationRoute.MAX_STOPS)throw fault("bad_book");
        var point=train.root().logicalPose().position();
        stations=data.stations.values().stream().filter(s->s.dimension().equals(level.dimension().location().toString())
                && s.settings().mode()==TransportMode.RAIL && s.settings().platform()!=null)
                .sorted(Comparator.comparingDouble((Station s)->s.pos().distToCenterSqr(point.x(),point.y(),point.z()))
                        .thenComparing(Station::id)).toList();
        for(var s:stations)catalog.put(s.id(),s);
        redraw(p,train);
    }
    private Train live(ServerPlayer p) {
        if(!p.getUUID().equals(actor) || p.serverLevel()!=level || !p.isAlive() || p.isSpectator()
                || !NavigationAccess.inReach(p,level,desk.getBlockPos()) || desk.isRemoved() || cab.isRemoved()
                || NavigationAccess.entity(level,desk.getBlockPos())!=desk
                || NavigationAccess.entity(level,cab.getBlockPos())!=cab)throw fault("stale");
        var sub=NavigationAccess.subAt(level,cab.getBlockPos());
        if(sub==null || sub.isRemoved() || !root.equals(sub.getUniqueId()))throw fault("stale");
        var layout=RailConsist.discover(sub);
        if(layout.primary()!=cab || RailConsist.drive(cab)!=drive || !drive.activeGroup()
                || !revision.equals(layout.revision()))throw fault("stale");
        return layout.from(cab);
    }
    private boolean editable(ServerPlayer p,Train train) {
        return p.getAbilities().mayBuild && drive.editable(p) && drive.stopped(train)
                && level.mayInteract(p,desk.getBlockPos()) && level.mayInteract(p,cab.getBlockPos());
    }
    private Station known(UUID id) {
        var s=catalog.get(id);
        if(s==null || !s.equals(data.stations.get(id)))throw fault("station_edited");
        return s;
    }
    private RailPlatform platform(CompoundTag row) {
        if(!row.hasUUID("Station"))throw fault("station_edited");
        var mark=known(row.getUUID("Station")).settings().platform();
        if(mark.track().asLong()!=row.getLong("Track") || !mark.direction().getName().equals(row.getString("Entry")))
            throw fault("station_edited");
        return mark;
    }
    private RailDrawing drawing(Train train,int index) {
        var list=rows(draft);
        var leg=list.getCompound(index);
        var origin=list.size()==1?drive.leading(train):starts.computeIfAbsent(
                platform(list.getCompound(Math.floorMod(index-1,list.size()))),m->RailSections.origin(level,m));
        return RailDrawing.solve(origin,platform(leg),leg.getCompound("Tape"));
    }
    private static CompoundTag label(Station s) {
        var t=new CompoundTag();
        if(s==null){t.putString("Name","?");return t;}
        var mark=s.settings().platform();
        t.putString("Name",s.name().substring(0,Math.min(48,s.name().length())));
        t.putInt("X",mark.track().getX());t.putInt("Z",mark.track().getZ());
        t.putString("Entry",mark.direction().getName());
        t.putInt("Limit",mark.limit());
        if(!mark.group().isEmpty())t.putString("Group",mark.group());
        return t;
    }
    private static int mode(CompoundTag leg) {
        return leg.getBoolean("Mapped")?MAPPED:leg.contains("Tape")?TAUGHT:AUTO;
    }
    private void redraw(ServerPlayer p,Train train) {
        starts.clear();
        var out=new CompoundTag();
        out.putString("Name",name);
        out.putInt("Cars",train.cars());
        out.putInt("Selected",selected);
        out.putInt("Priority",draft.getInt("Priority"));
        out.putDouble("Top",RailPower.top());
        out.putInt("Cruise",(profile==null?drive.profile():profile).cruise());
        out.putInt("Next",draft.getInt("Next"));
        out.putBoolean("Editable",editable(p,train));
        out.putBoolean("Dirty",!history.isEmpty());
        out.putInt("Page",page);
        out.putInt("Pages",Math.max(1,(stations.size()+PAGE_SIZE-1)/PAGE_SIZE));
        var where=train.root().logicalPose().position();
        out.putDouble("X",where.x());out.putDouble("Z",where.z());
        var marks=new ListTag();
        var list=rows(draft);
        for(int i=page*PAGE_SIZE;i<Math.min(stations.size(),(page+1)*PAGE_SIZE);i++){
            var s=stations.get(i);
            var stamp=label(s);
            for(int n=0;n<list.size();n++)if(list.getCompound(n).hasUUID("Station")
                    && list.getCompound(n).getUUID("Station").equals(s.id())){stamp.putInt("Visit",n+1);break;}
            marks.add(stamp);
        }
        out.put("Marks",marks);
        int budget=2048;
        boolean valid=!list.isEmpty();
        var legs=new ListTag();
        for(int i=0;i<list.size();i++) {
            var row=list.getCompound(i);
            var t=label(row.hasUUID("Station")?catalog.get(row.getUUID("Station")):null);
            t.putInt("Wait",row.getInt("Wait")/20);
            t.putBoolean("Signal",row.getBoolean("WaitForSignal"));
            t.putBoolean("Flexible",row.getBoolean("AutoPlatform"));
            t.putInt("Source",mode(row));
            t.putBoolean("Taught",row.contains("Taught") || mode(row)==TAUGHT);
            t.putInt("Speed",row.getInt("LegSpeed"));
            if(row.hasUUID("Bypass") && catalog.containsKey(row.getUUID("Bypass"))) {
                var via=catalog.get(row.getUUID("Bypass"));
                t.putString("Pass",via.name());
                t.put("PassMark",label(via));
            }
            try {
                var drawing=drawing(train,i);
                t.putInt("Metres",(int)Math.round(drawing.route().distance()));
                int limit=i==selected?480:Math.clamp((budget-(i<selected?480:0))/Math.max(1,list.size()-i),2,256);
                var coords=drawing.points(limit);
                budget-=coords.length/2;
                t.putIntArray("XZ",coords);
                if(i==selected) {
                    var forks=drawing.junctions();
                    t.putIntArray("Forks",forks);
                    var alternatives=new ListTag();
                    for(int n=0;n<Math.min(6,forks.length/3);n++)try {
                        var other=drawing.alternative(n);
                        var option=new CompoundTag();option.putInt("Index",n);
                        option.putIntArray("XZ",other.points(128));
                        alternatives.add(option);
                    }catch(IllegalStateException unavailable){/* An outlet may lead away from this destination. */}
                    t.put("Options",alternatives);
                }
            }catch(IllegalStateException|IllegalArgumentException failure) {
                valid=false;
                t.putString("Issue",issue(failure));
            }
            legs.add(t);
        }
        out.put("Legs",legs);
        out.putBoolean("Valid",valid);
        token=UUID.randomUUID().toString();
        out.putString("Token",token);
        view=out;
    }
    private static String issue(RuntimeException error){
        String s=error.getMessage();
        return s!=null && s.startsWith("sablehorizon.rail.")?s:"sablehorizon.rail.path";
    }
    @Override public CompoundTag snapshot(){return view.copy();}
    private List<Stop> visits(){
        var visits=new ArrayList<Stop>();
        for(var tag:rows(draft))visits.add(Stop.load((CompoundTag)tag));
        return visits;
    }
    private CompoundTag active(){
        if(selected<0 || selected>=rows(draft).size())throw fault("input");
        return rows(draft).getCompound(selected);
    }
    private static void mapped(CompoundTag row,RailDrawing drawing) {
        if(mode(row)==TAUGHT)row.put("Taught",row.getCompound("Tape").copy());
        row.put("Tape",drawing.tape());
        row.putBoolean("Mapped",true);
        RailSchedule.clearBypass(row);
    }
    // Keep only one generation of the two adjacent legs. Repeated edits cannot
    // grow nested histories, and recordings are restored only on identical legs.
    private static CompoundTag previous(CompoundTag source) {
        var copy=source.copy();RailSchedule.clearBypass(copy);return copy;
    }
    private void reinstate(){
        var leg=active();
        if(!leg.hasUUID("Bypass"))throw fault("stale");
        var visit=previous(leg.getCompound("FormerVisit"));
        var exit=previous(leg.getCompound("FormerExit"));
        var stop=known(leg.getUUID("Bypass"));
        var list=visits();
        if(list.size()>=NavigationRoute.MAX_STOPS)throw fault("path_limit");
        var item=visit.hasUUID("Station")?Stop.load(visit):new Stop(stop.id(),100);
        if(!item.station().equals(stop.id()))throw fault("stale");
        int index=selected==0 && leg.getBoolean("TailVisit")?list.size():selected;
        list.add(index,item);
        for(var s:list)known(s.station());
        if(!RailSchedule.valid(data,level.dimension().location().toString(),new NavigationRoute(list)))throw fault("bad_book");
        int next=draft.getInt("Next");
        draft=RailSchedule.prepare(data,list,draft);
        draft.putInt("Next",next>=index?next+1:next);
        var row=rows(draft).getCompound(index);
        var after=rows(draft).getCompound((index+1)%list.size());
        if(row.getString("Leg").equals(visit.getString("Leg")))RailSchedule.restoreLeg(row,visit);
        if(after.getString("Leg").equals(exit.getString("Leg")))RailSchedule.restoreLeg(after,exit);
        selected=index;
    }
    private void reshape(Train train,int op,int value) {
        var list=visits();
        int next=draft.getInt("Next");
        Stop first=list.isEmpty()?null:list.get(Math.clamp(next,0,list.size()-1));
        Stop skipped=null;
        int originalIndex=selected;
        var old=rows(draft);
        if(op==APPEND || op==INSERT) {
            if(value<0 || value>=PAGE_SIZE || page*PAGE_SIZE+value>=stations.size())throw fault("stale");
            if(list.size()>=NavigationRoute.MAX_STOPS)throw fault("path_limit");
            var station=known(stations.get(page*PAGE_SIZE+value).id());
            selected=op==APPEND?list.size():Math.min(selected+1,list.size());
            list.add(selected,new Stop(station.id(),100));
        } else {
            active();
            if(op==REMOVE || op==PASS){
                if(op==PASS && list.size()<3)throw fault("pass_minimum");
                skipped=list.remove(selected);
                if(selected==list.size())selected=0;
            }else{
                int other=selected+(op==UP?-1:1);
                if(other<0 || other>=list.size())throw fault("input");
                Collections.swap(list,selected,other);selected=other;
            }
        }
        for(var stop:list)known(stop.station());
        if(!list.isEmpty() && !RailSchedule.valid(data,level.dimension().location().toString(),new NavigationRoute(list)))
            throw fault("bad_book");
        var pending=RailSchedule.prepare(data,list,draft);
        int target=-1;
        for(int n=0;n<list.size();n++)if(list.get(n)==first){target=n;break;}
        pending.putInt("Next",target<0?selected:target);
        draft=pending;
        if(op==PASS) {
            var platform=known(skipped.station()).settings().platform();
            var bypass=drawing(train,selected).bypass(platform);
            mapped(active(),bypass);
            active().putUUID("Bypass",skipped.station());
            active().putBoolean("TailVisit",originalIndex==old.size()-1);
            active().put("FormerVisit",previous(old.getCompound(originalIndex)));
            active().put("FormerExit",previous(old.getCompound((originalIndex+1)%old.size())));
        }
    }
    private void update(Train train,int op,int value) {
        switch(op){
            case APPEND,INSERT,UP,DOWN,REMOVE,PASS -> reshape(train,op,value);
            case REINSTATE -> reinstate();
            case DWELL -> {
                if(value<0 || value>NavigationRoute.MAX_WAIT_TICKS/20)throw fault("input");
                active().putInt("Wait",value*20);
            }
            case SIGNAL -> active().putBoolean("WaitForSignal",!active().getBoolean("WaitForSignal"));
            case PLATFORM -> {
                var row=active();
                if(!row.getBoolean("AutoPlatform") && platform(row).group().isEmpty())throw fault("group_invalid");
                row.putBoolean("AutoPlatform",!row.getBoolean("AutoPlatform"));
            }
            case NEXT -> {active();draft.putInt("Next",selected);}
            case PRIORITY -> {
                if(value<0 || value>3)throw fault("input");
                draft.putInt("Priority",value);
            }
            case LIMIT -> {
                if(value!=0 && (value<RailProfile.MIN || value>RailProfile.MAX))throw fault("input");
                if(value==0)active().remove("LegSpeed");
                else active().putInt("LegSpeed",value);
            }
            case CRUISE -> {
                var old=drive.profile();
                profile=new RailProfile(value,old.acceleration(),old.brake(),old.assistance(),old.margin());
            }
            case SOURCE -> {
                var row=active();
                if(value==MAPPED) {
                    mapped(row,drawing(train,selected));
                } else if(value==AUTO || value==TAUGHT){
                    if(mode(row)==TAUGHT)row.put("Taught",row.getCompound("Tape").copy());
                    row.remove("Tape");row.remove("Mapped");RailSchedule.clearBypass(row);
                    if(value==TAUGHT){
                        if(!row.contains("Taught"))throw fault("tape");
                        row.put("Tape",row.getCompound("Taught").copy());
                        row.remove("Taught");
                    }
                    drawing(train,selected);
                }else throw fault("input");
            }
            case BRANCH -> mapped(active(),drawing(train,selected).alternative(value));
            default -> throw fault("input");
        }
    }
    private void copy(ServerPlayer p){
        if(!drive.editable(p) || !p.getAbilities().mayBuild || !level.mayInteract(p,desk.getBlockPos()))throw fault("owner");
        var route=new NavigationRoute(visits());
        if(!RailSchedule.valid(data,level.dimension().location().toString(),route))throw fault("bad_book");
        for(var stack:List.of(p.getOffhandItem(),p.getMainHandItem())){
            if(stack.is(CockpitContent.SCHEDULE.get()) && stack.getCount()==1
                    && !stack.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)){
                NavigationRoute.toItem(stack,route);
                p.getInventory().setChanged();p.inventoryMenu.broadcastChanges();
                return;
            }
        }
        throw fault("blank_book");
    }
    private void commit(ServerPlayer p,Train train) {
        if(!editable(p,train))throw fault(drive.editable(p)?"pause_first":"owner");
        if(history.isEmpty())throw fault("input");
        if(!RailSchedule.valid(data,level.dimension().location().toString(),new NavigationRoute(visits())))throw fault("bad_book");
        var plan=draft.copy();
        for(String k:List.of("Revision","Book","Held","Passed","Completed","Pinned","Assigned","AssignedTrack"))plan.remove(k);
        var list=rows(plan);
        var active=list.getCompound(plan.getInt("Next"));
        var prior=rows(original).getCompound(original.getInt("Next"));
        if(!active.hasUUID("Station"))throw fault("bad_book");
        boolean same=prior.hasUUID("Station") && active.getUUID("Station").equals(prior.getUUID("Station"))
                && active.getLong("Track")==prior.getLong("Track") && active.getString("Entry").equals(prior.getString("Entry"));
        boolean held=same && original.getBoolean("Held");
        if(held) {
            plan.putBoolean("Held",true);
            for(String k:List.of("Assigned","AssignedTrack","Pinned"))if(original.contains(k))plan.put(k,original.get(k).copy());
        }
        var lead=drive.leading(train);
        for(int i=0;i<list.size();i++) {
            var leg=list.getCompound(i);
            var platform=platform(leg);
            if(leg.getBoolean("AutoPlatform") && platform.group().isEmpty())throw fault("group_invalid");
            var station=known(leg.getUUID("Station"));
            if(level.getChunkSource().getChunkNow(station.pos().getX()>>4,station.pos().getZ()>>4)!=null
                    && (!(NavigationAccess.entity(level,station.pos()) instanceof MachineInfoBlockEntity info)
                        || !info.identifies(station.id()) || !platform.equals(info.platform())))throw fault("station_edited");
            if(list.size()==1 && held)continue;
            var line=drawing(train,i);
            if(i!=plan.getInt("Next") || held)continue;
            int passed=leg.contains("Tape")?line.passed(lead):0;
            if(same && leg.getString("Leg").equals(prior.getString("Leg"))
                    && Objects.equals(leg.get("Tape"),prior.get("Tape")))passed=original.getInt("Passed");
            // A full, valid ring is insufficient. The current front axle has to
            // reach the selected destination in its actual direction as well.
            var current=RailPath.find(lead,platform.track(),platform.direction(),Map.of(),leg.getCompound("Tape"),passed);
            if(current.distance()<-.5)throw fault("overrun");
            if(passed>0)plan.putInt("Passed",passed);
        }
        drive.install(p,train,plan,profile);
    }
    @Override public boolean edit(ServerPlayer p,String revision,int op,int value) {
        if(!token.equals(revision))throw fault("stale");
        var train=live(p);
        starts.clear();
        switch(op){
            case APPLY -> {commit(p,train);return true;}
            case COPY -> copy(p);
            case REFRESH -> {}
            case PAGE -> {
                if(value<0 || value>=view.getInt("Pages"))throw fault("input");
                page=value;
            }
            case SELECT -> {
                if(value<0 || value>=rows(draft).size())throw fault("stale");
                selected=value;
            }
            case UNDO -> {
                if(history.isEmpty())throw fault("input");
                restore(history.pop());
            }
            default -> {
                if(!editable(p,train))throw fault(drive.editable(p)?"pause_first":"owner");
                var before=new Undo(draft.copy(),profile,selected);
                try{update(train,op,value);}
                catch(RuntimeException failure){restore(before);throw failure;}
                history.push(before);
                while(history.size()>10)history.removeLast();
            }
        }
        redraw(p,train);
        return false;
    }
    private void restore(Undo entry){draft=entry.service;profile=entry.policy;selected=entry.row;}
}
