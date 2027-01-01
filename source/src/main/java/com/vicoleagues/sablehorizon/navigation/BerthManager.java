package com.vicoleagues.sablehorizon.navigation;

import java.util.Comparator;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;

/** Server-owned reservations. The departing hull keeps its berth until it clears the dock. */
public final class BerthManager {
    private BerthManager() {}
    private static final Comparator<NavigationData.Binding> ORDER=Comparator
            .comparingLong((NavigationData.Binding b)->b.queueSince).thenComparing(b->b.vehicle);
    private static boolean waiting(NavigationData.Binding b,UUID station){
        var stop=b.route.stops().get(b.next);
        return b.airline==null&&b.queueSince!=Long.MAX_VALUE&&!b.paused&&!b.stopped()&&!b.headingBlocked
                &&!stop.waypoint()&&station.equals(stop.station())&&b.berth==null;
    }
    public static int rank(NavigationData data,NavigationData.Binding b){
        var station=b.route.stops().get(b.next).station();
        if(!waiting(b,station))return 0;
        int rank=1;
        for(var other:data.bindings.values())if(waiting(other,station)&&ORDER.compare(other,b)<0)rank++;
        return rank;
    }
    private static void leave(NavigationData data,NavigationData.Binding b){
        if(b.queueSince!=Long.MAX_VALUE||b.holdingSlot!=-1){
            b.queueSince=Long.MAX_VALUE;b.holdingSlot=-1;data.setDirty();
        }
    }
    public static void refresh(ServerLevel level,NavigationData data){
        var owners=new HashMap<UUID,UUID>();
        String dimension=level.dimension().location().toString();
        var flights=data.bindings.values().stream().filter(b->b.airline==null && b.dimension.equals(dimension))
                .sorted(Comparator.comparing(b->b.vehicle.toString())).toList();
        for(var b:flights){
            boolean unavailable=switch(b.status){
                case "UNLOADED","NO_COCKPIT","CONTROL_UNAVAILABLE","DIRECTION_CONFLICT" -> true;
                default -> false;
            };
            b.unavailableTicks=unavailable?Math.min(201,b.unavailableTicks+1):0;
            if(b.paused||b.stopped()||b.unavailableTicks>=200||b.route.stops().get(b.next).waypoint())leave(data,b);
            var station=b.berth==null?null:data.stations.get(b.berth);
            boolean approaching=b.berth!=null&&b.route.stops().get(b.next).station().equals(b.berth)
                    &&!b.route.stops().get(b.next).waypoint()&&!b.paused&&!b.stopped()&&b.unavailableTicks<200;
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
                b.berth=station.id();leave(data,b);data.setDirty();
            }
        }
    }
    /** A nearby next stop can be inside the old 48-block release radius.
     * Release the previous berth only after the entire departing hull clears its approach column. */
    static void clearDeparture(NavigationData data, NavigationData.Binding b, NavigationData.Station destination,
                               dev.ryanhcode.sable.sublevel.ServerSubLevel body) {
        if(b.berth==null || b.berth.equals(destination.id()) || b.flight.phase()!=FlightLeg.Phase.CRUISING)return;
        var old=data.stations.get(b.berth);
        if(old==null)return;
        var point=old.target();
        var next=destination.target();
        if(Math.hypot(next.x-point.x,next.z-point.z)>64)return;
        var box=body.boundingBox();
        double dx=Math.max(box.minX()-point.x,point.x-box.maxX());
        double dz=Math.max(box.minZ()-point.z,point.z-box.maxZ());
        if(Math.max(dx,dz)>8){
            b.berth=null;
            data.setDirty();
        }
    }

    public static boolean request(NavigationData data,NavigationData.Binding b,NavigationData.Station station,long tick){
        var stop=b.route.stops().get(b.next);
        if(b.paused||b.stopped()||b.headingBlocked||stop.waypoint()||!station.id().equals(stop.station())
                ||!station.dimension().equals(b.dimension))return false;
        if(station.id().equals(b.berth)){leave(data,b);return true;}
        if(b.berth!=null)return false;
        if(b.queueSince==Long.MAX_VALUE){b.queueSince=tick;b.holdingSlot=-1;data.setDirty();}
        // Rank is logical. A moving queue must not drag every aircraft through its neighbour's slot.
        var slots=new java.util.BitSet();
        boolean admit=true;
        for(var other:data.bindings.values()){
            if(other==b)continue;
            if(station.id().equals(other.berth))admit=false;
            if(!waiting(other,station.id()))continue;
            if(ORDER.compare(other,b)<0)admit=false;
            if(other.holdingSlot>=0)slots.set(other.holdingSlot);
        }
        if(admit){b.berth=station.id();leave(data,b);return true;}
        if(b.holdingSlot<0||slots.get(b.holdingSlot)){
            b.holdingSlot=slots.nextClearBit(0);data.setDirty();
        }
        return false;
    }
    public static Vector3d holdingPoint(NavigationData data,NavigationData.Binding b,NavigationData.Station station){
        int slot=Math.max(0,b.holdingSlot);
        var settings=station.settings();
        double radius=Math.hypot(settings.holdX(),settings.holdZ());
        // Centre, right, left, next row outwards. Keep the entire grid behind the approach.
        int column=slot%7;
        double side=((column+1)/2)*(column%2==1?64:-64),out=64*(slot/7);
        return new Vector3d(station.pos().getX()+.5+settings.holdX()*(1+out/radius)+settings.holdZ()/radius*side,
                Math.max(b.route.cruiseHeight(b.next),station.pos().getY()+.5+settings.holdY()),
                station.pos().getZ()+.5+settings.holdZ()*(1+out/radius)-settings.holdX()/radius*side);
    }
}
