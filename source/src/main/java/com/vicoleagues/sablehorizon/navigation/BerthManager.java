package com.vicoleagues.sablehorizon.navigation;

import java.util.Comparator;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;

/** Server-owned reservations. The departing hull keeps its berth until it clears the dock. */
public final class BerthManager {
    private BerthManager() {}
    public static void refresh(ServerLevel level,NavigationData data){
        var owners=new HashMap<UUID,UUID>();
        String dimension=level.dimension().location().toString();
        var flights=data.bindings.values().stream().filter(b->b.dimension.equals(dimension))
                .sorted(Comparator.comparing(b->b.vehicle.toString())).toList();
        for(var b:flights){
            var station=b.berth==null?null:data.stations.get(b.berth);
            boolean approaching=b.berth!=null&&b.route.stops().get(b.next).station().equals(b.berth)
                    &&!b.route.stops().get(b.next).waypoint()&&!b.paused&&!b.stopped();
            if(b.berth!=null&&(station==null||(!approaching&&(Math.hypot(b.x-station.target().x,b.z-station.target().z)>48
                    ||Math.abs(b.y-station.target().y)>32))||owners.putIfAbsent(b.berth,b.vehicle)!=null)){
                b.berth=null;data.setDirty();
            }
        }
        // Adopt already docked flights from pre-reservation saves before admitting newcomers.
        for(var b:flights)if(b.berth==null&&!b.route.stops().get(b.next).waypoint()
                &&(b.flight.phase()==FlightLeg.Phase.HOLDING||b.flight.phase()==FlightLeg.Phase.DESCENDING)){
            var station=data.stations.get(b.route.stops().get(b.next).station());
            if(station!=null&&new Vector3d(b.x,b.y,b.z).distance(station.target())<8&&owners.putIfAbsent(station.id(),b.vehicle)==null){
                b.berth=station.id();data.setDirty();
            }
        }
    }
    public static boolean request(NavigationData data,NavigationData.Binding b,NavigationData.Station station,long tick){
        if(station.id().equals(b.berth)){b.queueSince=Long.MAX_VALUE;return true;}
        if(b.queueSince==Long.MAX_VALUE){b.queueSince=tick;data.setDirty();}
        boolean occupied=data.bindings.values().stream().anyMatch(other->station.id().equals(other.berth)&&!other.vehicle.equals(b.vehicle));
        var first=data.bindings.values().stream().filter(other->other.dimension.equals(b.dimension)&&!other.paused&&!other.stopped()
                &&other.queueSince!=Long.MAX_VALUE&&!other.route.stops().get(other.next).waypoint()
                &&other.route.stops().get(other.next).station().equals(station.id()))
                .min(Comparator.comparingLong((NavigationData.Binding other)->other.queueSince).thenComparing(other->other.vehicle.toString()));
        if(!occupied&&b.berth==null&&first.isPresent()&&first.get()==b){
            b.berth=station.id();b.queueSince=Long.MAX_VALUE;data.setDirty();return true;
        }
        return false;
    }
    public static Vector3d holdingPoint(NavigationData data,NavigationData.Binding b,NavigationData.Station station){
        var queue=data.bindings.values().stream().filter(other->other.dimension.equals(b.dimension)&&!other.paused&&!other.stopped()
                &&other.queueSince!=Long.MAX_VALUE&&other.route.stops().get(other.next).station().equals(station.id()))
                .sorted(Comparator.comparingLong((NavigationData.Binding other)->other.queueSince).thenComparing(other->other.vehicle.toString())).toList();
        int slot=Math.max(0,queue.indexOf(b));var settings=station.settings();
        double radius=Math.hypot(settings.holdX(),settings.holdZ());
        return new Vector3d(station.pos().getX()+.5+settings.holdX()+settings.holdZ()/radius*64*slot,
                Math.max(b.route.cruiseHeight(b.next),station.pos().getY()+.5+settings.holdY()),
                station.pos().getZ()+.5+settings.holdZ()-settings.holdX()/radius*64*slot);
    }
}
