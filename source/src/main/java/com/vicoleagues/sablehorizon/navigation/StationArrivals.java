package com.vicoleagues.sablehorizon.navigation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Read-only estimates from navigation snapshots. Never loads or restores vehicles. */
public final class StationArrivals {
    public record Arrival(UUID vehicle, String name, int stopsBefore, double seconds, String state) {}
    private StationArrivals() {}

    public static List<Arrival> at(NavigationData data, NavigationData.Station station, long tick) {
        var arrivals = new ArrayList<Arrival>();
        for (var binding : data.bindings.values()) {
            if (!binding.dimension.equals(station.dimension())) continue;
            int count = binding.route.stops().size();
            for (int offset = 0; offset < count; offset++) {
                int index = Math.floorMod(binding.next + offset, count);
                if (binding.route.stops().get(index).waypoint()||!binding.route.stops().get(index).station().equals(station.id())) continue;
                String state = binding.paused ? "PAUSED" : binding.stopped() ? "STOPPED" : binding.status;
                double seconds = Double.NaN;
                if (running(state) && data.valid(binding.dimension, binding.route)
                        && binding.sampleTick != Long.MIN_VALUE && tick >= binding.sampleTick && tick - binding.sampleTick <= 40) {
                    seconds = estimate(data, binding, offset);
                }
                String name = binding.vehicleName.isBlank() ? "载具 " + binding.vehicle.toString().substring(0, 8) : binding.vehicleName;
                int dockStops=0;for(int i=0;i<offset;i++)if(!binding.route.stops().get((binding.next+i)%count).waypoint())dockStops++;
                arrivals.add(new Arrival(binding.vehicle, name, dockStops, seconds, state));
                break;
            }
        }
        arrivals.sort(Comparator.comparingDouble((Arrival a) -> Double.isFinite(a.seconds()) ? a.seconds() : Double.POSITIVE_INFINITY)
                .thenComparingInt(Arrival::stopsBefore).thenComparing(Arrival::name).thenComparing(a -> a.vehicle().toString()));
        return List.copyOf(arrivals);
    }

    private static boolean running(String state) {
        return switch (state) {
            case "CLIMBING", "ALIGNING_DEPARTURE", "CRUISING", "ALIGNING_ARRIVAL",
                    "DESCENDING", "APPROACHING", "AT_STATION" -> true;
            default -> false;
        };
    }

    private static double estimate(NavigationData data, NavigationData.Binding b, int offset) {
        int count = b.route.stops().size();
        if(b.status.equals("WAITING_BERTH")||b.status.equals("WAITING_SIGNAL"))return Double.NaN;
        for(int i=0;i<offset;i++)if(b.route.stops().get((b.next+i)%count).waitForSignal())return Double.NaN;
        var first = data.stations.get(b.route.stops().get(b.next).station());
        var point = new Vector3d(b.x, b.y, b.z);
        double seconds = remainingLeg(b, point, first);
        for (int step = 0; step < offset; step++) {
            int index = (b.next + step) % count;
            var stop = b.route.stops().get(index);
            var from = data.stations.get(stop.station());
            var to = data.stations.get(b.route.stops().get((index + 1) % count).station());
            int waited = step == 0 && b.flight.phase() == FlightLeg.Phase.HOLDING ? b.flight.waited() : 0;
            seconds += Math.max(0, stop.waitTicks() - waited) / 20.0;
            var orientation = b.forward == null ? b.orientation
                    : HeadingGuidance.orientation(b.forward, from.settings().heading(), b.orientation);
            var origin=stop.waypoint()?new Vector3d(from.target().x,b.route.cruiseHeight(index),from.target().z):from.target();
            seconds += fullLeg(b, origin, to, orientation,(index+1)%count);
        }
        return seconds;
    }

    private static double remainingLeg(NavigationData.Binding b, Vector3dc point, NavigationData.Station destination) {
        var phase = b.flight.phase();
        var dock = destination.target();
        if (phase == FlightLeg.Phase.HOLDING) return b.status.equals("AT_STATION") ? 0 : 1;
        var cruise = cruiseHeading(b, point, dock, b.actualOrientation);
        var arrival = b.forward == null ? b.orientation
                : HeadingGuidance.orientation(b.forward, destination.settings().heading(), b.orientation);
        double seconds = 0;
        if (phase == FlightLeg.Phase.CLIMBING) seconds += travel(b, Math.abs(b.route.cruiseHeight(b.next) - point.y())) + .25;
        if (phase == FlightLeg.Phase.CLIMBING || phase == FlightLeg.Phase.ALIGNING_DEPARTURE)
            seconds += turn(b, b.actualOrientation, cruise);
        if (phase == FlightLeg.Phase.CLIMBING || phase == FlightLeg.Phase.ALIGNING_DEPARTURE || phase == FlightLeg.Phase.CRUISING)
            seconds += travel(b, Math.hypot(dock.x - point.x(), dock.z - point.z())) + .25;
        if(b.route.stops().get(b.next).waypoint())return seconds;
        if (phase != FlightLeg.Phase.DESCENDING)
            seconds += turn(b, phase == FlightLeg.Phase.ALIGNING_ARRIVAL ? b.actualOrientation : cruise, arrival);
        seconds += travel(b, Math.abs((phase == FlightLeg.Phase.DESCENDING ? point.y() : b.route.cruiseHeight(b.next)) - dock.y)) + 1;
        return seconds;
    }

    private static double fullLeg(NavigationData.Binding b, Vector3dc point, NavigationData.Station destination, Quaterniondc rotation,int index) {
        var dock=destination.target();var cruise=cruiseHeading(b,point,dock,rotation);
        int height=b.route.cruiseHeight(index);double speed=b.route.maxSpeed(index);
        double result=restToRest(Math.abs(height-point.y()),speed,b.route.maxAcceleration()*.5)
                +restToRest(Math.hypot(dock.x-point.x(),dock.z-point.z()),speed,b.route.maxAcceleration()*.5)+turn(b,rotation,cruise)+.5;
        if(!b.route.stops().get(index).waypoint()){
            var arrival=b.forward==null?b.orientation:HeadingGuidance.orientation(b.forward,destination.settings().heading(),b.orientation);
            result+=restToRest(Math.abs(height-dock.y),speed,b.route.maxAcceleration()*.5)+turn(b,cruise,arrival)+1;
        }
        return result;
    }

    private static Quaterniond cruiseHeading(NavigationData.Binding b, Vector3dc point, Vector3dc dock, Quaterniondc fallback) {
        return b.forward == null ? new Quaterniond(b.orientation)
                : HeadingGuidance.orientation(b.forward, new Vector3d(dock).sub(point).setComponent(1, 0), fallback);
    }

    private static double turn(NavigationData.Binding b, Quaterniondc from, Quaterniondc to) {
        return b.forward == null ? 0
                : restToRest(HeadingGuidance.error(from, to), AttitudeGuidance.MAX_YAW_RATE, AttitudeGuidance.MAX_YAW_ACCELERATION) + .25;
    }

    private static double travel(NavigationData.Binding b, double distance) {
        return restToRest(distance, b.route.maxSpeed(b.next), b.route.maxAcceleration() * .5);
    }

    private static double restToRest(double distance, double speed, double acceleration) {
        if (distance <= 1e-8) return 0;
        if(speed==FlightLimits.UNLIMITED)return 2*Math.sqrt(distance/acceleration);
        double rampDistance = speed * speed / acceleration;
        return distance < rampDistance ? 2 * Math.sqrt(distance / acceleration) : distance / speed + speed / acceleration;
    }
}
