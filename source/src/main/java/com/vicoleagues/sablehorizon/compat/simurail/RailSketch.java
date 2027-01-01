package com.vicoleagues.sablehorizon.compat.simurail;

import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.Station;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;

/** Samples actual directed Create curves in quarter blocks. A missing leg is a break
 * in the chart, not a straight line between two distant stations. */
final class RailSketch {
    private final ServerLevel level;
    private final Map<RailPlatform,RailPath.Start> starts=new HashMap<>();
    private int searches=0,points=0;
    RailSketch(ServerLevel level){this.level=level;}

    private Station station(CompoundTag row) {
        if(!row.hasUUID("Station"))return null;
        var station=NavigationData.get(level).stations.get(row.getUUID("Station"));
        if(station==null || !station.dimension().equals(level.dimension().location().toString()))return null;
        var mark=station.settings().platform();
        return mark!=null && row.getLong("Track")==mark.track().asLong()
                && mark.direction().getName().equals(row.getString("Entry"))?station:null;
    }
    void service(CompoundTag schedule,CompoundTag tag){
        var rows=RailSchedule.rows(schedule);
        if(rows.size()<2 || rows.size()>NavigationRoute.MAX_STOPS)return;
        var lines=new ListTag();
        for(int i=0;i<rows.size()&&searches<64&&points<4096;i++){
            int j=Math.floorMod(i+schedule.getInt("Next"),rows.size());
            var row=rows.getCompound(j);
            var from=station(rows.getCompound(Math.floorMod(j-1,rows.size())));
            var to=station(row);
            if(from==null || to==null)continue;
            if(i==0 && schedule.hasUUID("Assigned")){
                var assigned=NavigationData.get(level).stations.get(schedule.getUUID("Assigned"));
                if(assigned==null || assigned.settings().platform()==null || !assigned.dimension().equals(to.dimension()))continue;
                to=assigned;
            }
            try{
                searches++;
                var start=starts.computeIfAbsent(from.settings().platform(),m->RailSections.origin(level,m));
                var dest=to.settings().platform();
                var route=RailPath.find(start,dest.track(),dest.direction(),Map.of(),row.getCompound("Tape"),0);
                var line=new CompoundTag();
                int[] xy=points(start,route,Math.min(384,4096-points));
                if(xy.length<4)continue;
                points+=xy.length/2;
                line.putIntArray("XZ",xy);
                if(i==0)line.putBoolean("Active",true);
                lines.add(line);
            }catch(IllegalStateException | IllegalArgumentException invalid){
                tag.putBoolean("ChartGap",true);
            }
        }
        if(lines.size()<rows.size())tag.putBoolean("ChartGap",true);
        tag.put("Lines",lines);
    }
    static int[] points(RailPath.Start start,RailPath.Route route,int limit){
        if(limit<2 || !(route.distance()>0) || !Double.isFinite(route.distance()))return new int[0];
        int samples=Math.clamp((int)Math.ceil(route.distance()/3.0)+1,2,limit);
        var line=new int[samples*2];
        double origin=-start.position();
        int i=0;
        for(var edge:route.edges()){
            double length=edge.getLength();
            if(!Double.isFinite(length)||length<=0)return new int[0];
            while(i<samples) {
                double s=i*route.distance()/(samples-1)-origin;
                if(s>length+1e-5)break;
                var p=edge.getPosition(start.graph(),Math.clamp(s/length,0,1));
                if(!Double.isFinite(p.x+p.z))return new int[0];
                line[2*i]=(int)Math.round(p.x*4);
                line[2*i+1]=(int)Math.round(p.z*4);
                i++;
            }
            origin+=length;
        }
        return i==samples?line:new int[0];
    }
}
