package com.vicoleagues.sablehorizon.navigation;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** A cab owns the recordings. The book supplies stop order and dwell conditions only. */
public final class RailSchedule {
    private RailSchedule() {}
    public static final int START=1, PAUSE=2, RECORD=3, ACCEPT=4, CANCEL=5, CLEAR_LEG=6, REMOVE=7;

    public static boolean valid(NavigationData data, String dimension, NavigationRoute route) {
        var stops=route.stops();
        if (stops.isEmpty()) return false;
        for(int i=0;i<stops.size();i++) {
            var stop=stops.get(i);
            var station=data.stations.get(stop.station());
            if(stop.waypoint() || station==null || !station.dimension().equals(dimension)
                    || station.settings().mode()!=TransportMode.RAIL || station.settings().platform()==null) return false;
            if(stops.size()>1 && stop.station().equals(stops.get((i+1)%stops.size()).station())) return false;
        }
        return true;
    }

    // A saved route belongs to the particular pair of station visits, not a row number.
    public static void clearBypass(CompoundTag leg) {
        leg.remove("Bypass");leg.remove("FormerVisit");leg.remove("FormerExit");leg.remove("TailVisit");
    }
    public static void restoreLeg(CompoundTag row,CompoundTag prior) {
        for(var key:List.of("Tape","Taught","Mapped","AutoPlatform","LegSpeed","Bypass","FormerVisit","FormerExit","TailVisit"))
            if(prior.contains(key))row.put(key,prior.get(key).copy());
    }

    /** Each row holds the incoming leg, including the last-to-first leg at index zero. */
    public static ListTag rows(CompoundTag service) { return service.getList("Stops",Tag.TAG_COMPOUND); }
    public static CompoundTag prepare(NavigationData data, List<NavigationRoute.Stop> stops, CompoundTag previous) {
        var saved=new HashMap<String,CompoundTag>();
        for(var entry:rows(previous)) {
            var row=(CompoundTag)entry;
            saved.put(row.getString("Leg"),row);
        }
        var visits=new HashMap<UUID,Integer>();
        var ids=new java.util.ArrayList<String>();
        var rows=new ListTag();
        for(var stop:stops) {
            var mark=data.stations.get(stop.station()).settings().platform();
            var row=stop.save();
            row.remove("Height");row.remove("Speed");
            row.putLong("Track",mark.track().asLong());
            row.putString("Entry",mark.direction().getName());
            rows.add(row);
            ids.add(stop.station()+"/"+visits.merge(stop.station(),1,Integer::sum)+"/"+mark.track().asLong()+"/"+mark.direction());
        }
        for(int i=0;i<rows.size();i++) {
            var leg=ids.get(Math.floorMod(i-1,ids.size()))+">"+ids.get(i);
            var row=rows.getCompound(i);
            row.putString("Leg",leg);
            var prior=saved.get(leg);
            if(prior!=null)restoreLeg(row,prior);
        }
        var service=new CompoundTag();
        service.put("Stops",rows);
        if(previous.contains("Priority"))service.putInt("Priority",Math.clamp(previous.getInt("Priority"),0,3));
        service.putInt("Next",0);
        return service;
    }
}
