package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.compat.RailIntegration.FleetRow;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** One observation per physical consist, including unpowered and detached cars.
 * Only inspect loaded plots. A map query must never claim a route or activate a train. */
final class RailRadar {
    private RailRadar(){}
    static boolean member(ServerSubLevel body) {
        for(var holder:body.getPlot().getLoadedChunks())
            for(var b:holder.getChunk().getBlockEntities().values())
                if(!b.isRemoved() && (b instanceof PhysicsBogeyBlockEntity
                        || b instanceof CockpitControl c && c.tuning().railway()))return true;
        return false;
    }
    static List<FleetRow> snapshot(ServerLevel level,boolean routes) {
        var seen=new HashSet<UUID>();
        var list=new ArrayList<FleetRow>();
        var map=routes?new RailSketch(level):null;
        for(var raw:SubLevelContainer.getContainer(level).getAllSubLevels()) {
            if(!(raw instanceof ServerSubLevel sub) || sub.isRemoved() || seen.contains(sub.getUniqueId()) || !member(sub))continue;
            if(list.size()>=(routes?48:RadarContacts.LIMIT))break;
            try{
                var layout=RailConsist.observe(sub);
                var row=report(layout,map);
                seen.addAll(row.members());
                list.add(row);
            }catch(IllegalStateException | IllegalArgumentException e){
                var t=base(sub);
                t.putString("State","fault");
                t.putString("Fault","sablehorizon.rail.cab_lost");
                seen.add(sub.getUniqueId());
                list.add(new FleetRow(sub.getUniqueId(),Set.of(sub.getUniqueId()),t));
            }
        }
        list.sort(Comparator.comparing((FleetRow t)->t.report().getString("Name")).thenComparing(FleetRow::root));
        return list;
    }
    private static CompoundTag base(ServerSubLevel body){
        var t=new CompoundTag();
        TransportMode.RAIL.save(t);
        t.putString("Vehicle",body.getUniqueId().toString());
        t.putString("Name",NavigationService.vehicleName(body));
        t.putString("Dimension",body.getLevel().dimension().location().toString());
        var p=body.logicalPose().position();
        t.putDouble("X",p.x());t.putDouble("Y",p.y());t.putDouble("Z",p.z());
        t.putString("Next","—");
        t.putInt("Cars",1);
        t.putString("State","detached");
        return t;
    }
    private static FleetRow report(RailConsist.Layout layout,RailSketch map) {
        BlockEntity master=null;
        try{master=layout.primary();}catch(IllegalStateException ignored){}
        var root=master==null?layout.bodies().entrySet().stream().min(Map.Entry.comparingByKey()).orElseThrow().getValue()
                :layout.from(master).root();
        var tag=base(root);
        tag.putInt("Cars",layout.bodies().size());
        tag.putInt("Bogeys",layout.bogeys().size());
        tag.putInt("Cabs",layout.cabs().size());
        int selected=0,tracked=0;
        double speed=0;
        var drive=master==null?null:RailConsist.drive(master);
        var parts=new StringJoiner("  ·  ");
        var names=new ArrayList<String>();
        for(var body:layout.bodies().values()){
            String name=NavigationService.vehicleName(body);
            if(body==root)names.addFirst(name);else names.add(name);
        }
        for(String name:names)parts.add(name.substring(0,Math.min(24,name.length())));
        String description=parts.toString();
        tag.putString("Members",description.substring(0,Math.min(description.length(),360)));
        for(var be:layout.bogeys().values()) {
            var b=(PhysicsBogeyBlockEntity)be;
            if(drive!=null && drive.selected(be))selected++;
            double v=Math.abs(b.getMovementSpeed());
            if(Double.isFinite(v))speed=Math.max(speed,v);
            for(boolean end:new boolean[]{true,false}){
                var axle=b.getAxle(end);
                if(axle!=null && axle.hasTrack() && axle.getTrackGraph()!=null)tracked++;
            }
        }
        tag.putDouble("Speed",speed);tag.putInt("Axles",tracked);tag.putInt("Selected",selected);
        if(drive!=null){
            tag.putString("Name",drive.serviceName(tag.getString("Name")));
            var service=drive.radar(master,tag);
            try {
                drive.cars(layout.from(master),layout,tag,false);
                if(layout.topology().getBoolean("InvalidRod"))throw RailConsist.fault("connection");
                if(map!=null && !service.isEmpty())map.service(service,tag);
            }catch(IllegalStateException issue){
                tag.putString("Fault",issue.getMessage()!=null && issue.getMessage().startsWith("sablehorizon.rail.")?
                        issue.getMessage():"sablehorizon.rail.connection");
                tag.putString("State","fault");
            }
        } else if(!layout.cabs().isEmpty()){
            tag.putString("State","fault");
            tag.putString("Fault","sablehorizon.rail.choose_cab");
        }
        if(tracked<layout.bogeys().size()*2){
            tag.putString("Fault","sablehorizon.rail.offline");
            tag.putString("State","fault");
        }
        return new FleetRow(root.getUniqueId(),Set.copyOf(layout.bodies().keySet()),tag);
    }
}
