package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.compat.RailIntegration;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

public final class ModeRules {
    private ModeRules() {}

    /** A waypoint supplies only coordinates. Missing stations are handled by route validation. */
    public static TransportMode routeMode(NavigationData data, List<NavigationRoute.Stop> stops) {
        TransportMode first=null;
        for (int i=0;i<stops.size();i++) {
            var stop=stops.get(i);
            if (stop.waypoint()) continue;
            var station=data.stations.get(stop.station());
            if (station==null) continue;
            var mode=station.settings().mode();
            if (first==null) first=mode;
            if (first!=mode) throw new IllegalArgumentException("第 "+(i+1)+" 站「"+station.name()
                    +"」只接待"+mode.label+"，请选择"+first.label+"站点");
        }
        return first;
    }

    /** Keep a player's segment overrides. New airplane schedules start with the
     * trainer's measured cruise speed and enough space above the highest field. */
    public static NavigationRoute editedRoute(NavigationData data,NavigationRoute old,List<NavigationRoute.Stop> stops) {
        var mode=routeMode(data,stops);
        var route=old.withStops(stops);
        if(mode!=TransportMode.AIRPLANE)return route;
        boolean first=old.stops().stream().noneMatch(s->!s.waypoint());
        int y=first && old.cruiseHeight()==NavigationRoute.DEFAULT_CRUISE_HEIGHT?NavigationRoute.MIN_CRUISE_HEIGHT:old.cruiseHeight();
        for(var stop:stops){
            var station=data.stations.get(stop.station());
            if(!stop.waypoint() && station!=null && station.settings().runway()!=null)
                if(y<station.settings().runway().floor()+30)y=station.settings().runway().floor()+34;
        }
        if(y==NavigationRoute.MIN_CRUISE_HEIGHT)y=old.cruiseHeight();
        double speed=first&&old.maxSpeed()==FlightLimits.DEFAULT_SPEED?16:old.maxSpeed();
        return route.withFlightSettings(y,speed,old.maxAcceleration());
    }
    public static void checkStation(NavigationData data, UUID station) {
        for (var b:data.bindings.values()) {
            if (station.equals(b.berth)) throw new IllegalStateException("站点已被占用或预留");
            if (!b.stopped() && b.route.stops().stream().anyMatch(s->!s.waypoint() && station.equals(s.station())))
                throw new IllegalStateException("请先解除关联航线："+b.vehicleName);
        }
    }

    static void checkParked(ServerSubLevel sub) {
        if (sub==null) return;
        var body=RigidBodyHandle.of(sub);
        if (!body.isValid() || !(body.getLinearVelocity(new Vector3d()).length()<.05)
                || !(body.getAngularVelocity(new Vector3d()).length()<.02))
            throw new IllegalStateException("请先停稳载具");
        if (RailIntegration.hooks.onTrack(sub)) return;
        var box=sub.boundingBox();
        var pad=TerrainPilot.scan(sub.getLevel(),box.minX()+.05,box.maxX()-.05,box.minZ()+.05,box.maxZ()-.05,true);
        if (!(pad.live() && pad.complete() && pad.solid() && pad.high()==pad.low()
                && Math.abs(box.minY()-pad.high())<.08))
            throw new IllegalStateException("请在已加载的平整地面停稳，或在装配前选择模式");
    }
}
