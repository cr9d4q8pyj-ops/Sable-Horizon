package com.vicoleagues.sablehorizon.navigation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Compile the route graph once per snapshot. No client game classes on the network path. */
public final class ClientMapData {
    public record Station(CompoundTag data, boolean waypoint, boolean airport) {}
    public record Vehicle(CompoundTag data, boolean plane, int from, int to, boolean active,
                          boolean moored, boolean via, int dock, Set<Integer> links,
                          Set<Integer> stops, Set<Integer> waypoints) {
        public boolean uses(Segment s) { return links.contains(key(s.from,s.to)); }
        public boolean visits(int station) { return stops.contains(station) || waypoints.contains(station); }
        public boolean passes(int station) { return waypoints.contains(station) && !stops.contains(station); }
    }
    public record Segment(int from, int to, boolean plane, boolean active, boolean paired) {}
    public record Line(int[] xz,boolean active){}
    public record Train(CompoundTag data,List<Line> lines){}
    public record Chart(String dimension, List<Station> stations, List<Vehicle> vehicles, List<Segment> segments,List<Train> trains) {}

    private static final Chart EMPTY = new Chart("", List.of(), List.of(), List.of(),List.of());
    private static Chart chart = EMPTY;
    public static Chart chart() { return chart; }
    public static void accept(CompoundTag data) { chart = compile(data); }
    public static void clear() { chart = EMPTY; }

    // Negative stop codes denote removed or foreign stations. Don't bridge a gap.
    private static int index(int code, int count) {
        return code < 0 || (code >> 1) >= count ? -1 : code >> 1;
    }

    private static int key(int from, int to) { return from * NavigationData.MAX_STATIONS + to; }

    public static Chart compile(CompoundTag data) {
        var rows = data.getList("Stations", Tag.TAG_COMPOUND);
        var traffic = data.getList("Vehicles", Tag.TAG_COMPOUND);
        int count = Math.min(rows.size(), NavigationData.MAX_STATIONS);
        boolean[] dock = new boolean[count], via = new boolean[count], landing = new boolean[count];
        var vehicles = new ArrayList<Vehicle>();
        var edges = new LinkedHashMap<Integer, Segment>();
        for (int i = 0; i < Math.min(traffic.size(), NavigationData.MAX_BINDINGS); i++) {
            var row = traffic.getCompound(i);
            var path = row.getIntArray("Path");
            int n = path.length;
            if (n > NavigationRoute.MAX_STOPS) continue;
            String state = row.getString("State");
            // Earlier v7 snapshots have no mode. Their active planes still report PLANE_*.
            boolean plane = TransportMode.load(row) == TransportMode.AIRPLANE || state.startsWith("PLANE_");
            boolean active = !row.getBoolean("Stale") && row.getString("Fault").isEmpty() && switch (state) {
                case "STOPPED", "PAUSED", "UNLOADED", "DIRECTION_CONFLICT", "NO_COCKPIT",
                     "CONTROL_UNAVAILABLE", "RESTORING", "STARTING", "PLANE_REJECTED", "PLANE_EMERGENCY" -> false;
                default -> true;
            };
            boolean moored = !plane && (row.contains("Moored") ? row.getBoolean("Moored")
                    : state.equals("AT_STATION") || state.equals("WAITING_SIGNAL"));
            // Next stays at the departure station until the climb clears the airport.
            // Inbound taxi and rollout still belong to the arriving leg.
            int offset = switch (state) {
                case "PLANE_STAND", "PLANE_TAXI_OUT", "PLANE_ENTRY", "PLANE_LINE_UP", "PLANE_ROLL",
                     "PLANE_CLIMB" -> 1;
                default -> moored ? 1 : 0;
            };
            int target = n == 0 ? -1 : (Math.floorMod(row.getInt("Next"), n) + offset) % n;
            int from = n == 0 ? -1 : index(path[(target+n-1)%n], count);
            int to = n == 0 ? -1 : index(path[target], count);
            // Scan forward only to the first actual dock. A missing station breaks
            // this chain, even when another valid stop exists later in the cycle.
            boolean waypoint = to >= 0 && (path[target] & 1) != 0;
            int nextDock = -1;
            for (int step = 0; step < n; step++) {
                int code = path[(target+step)%n];
                int station = index(code, count);
                if (station < 0) break;
                if ((code & 1) == 0) { nextDock = station; break; }
            }
            var links = new HashSet<Integer>();
            var stops = new HashSet<Integer>();
            var waypoints = new HashSet<Integer>();
            for (int j = 0; j < n; j++) {
                int a = index(path[j], count), b = index(path[(j+1)%n], count);
                if (a < 0) continue;
                if ((path[j] & 1) != 0) {
                    via[a] = true;
                    waypoints.add(a);
                } else {
                    dock[a] = true;
                    stops.add(a);
                    if (plane) landing[a] = true;
                }
                if (b < 0 || a == b) continue;
                boolean current = active && (j+1)%n == target;
                int k = key(a,b);
                links.add(k);
                Segment old = edges.get(k);
                if (old == null || current && !old.active)
                    edges.put(k, new Segment(a, b, plane, current, false));
            }
            vehicles.add(new Vehicle(row, plane, from, to, active, moored, waypoint, nextDock,
                    Set.copyOf(links), Set.copyOf(stops), Set.copyOf(waypoints)));
        }
        var stations = new ArrayList<Station>(count);
        for (int i = 0; i < count; i++) {
            var row = rows.getCompound(i);
            boolean airport = row.contains(TransportMode.KEY) ? TransportMode.load(row) == TransportMode.AIRPLANE : landing[i];
            stations.add(new Station(row, via[i] && !dock[i], airport));
        }
        var segments = new ArrayList<Segment>(edges.size());
        for (var edge : edges.values())
            segments.add(new Segment(edge.from, edge.to, edge.plane, edge.active, edges.containsKey(key(edge.to, edge.from))));
        segments.sort(Comparator.comparing(Segment::active));
        var fleet=new ArrayList<Train>();
        int total=0;
        for(var raw:data.getList("Rail",Tag.TAG_COMPOUND)){
            if(fleet.size()>=48)break;
            var t=(CompoundTag)raw;
            if(!Double.isFinite(t.getDouble("X")+t.getDouble("Z")))continue;
            var lines=new ArrayList<Line>();
            for(var segment:t.getList("Lines",Tag.TAG_COMPOUND)){
                var leg=(CompoundTag)segment;
                int[] xy=leg.getIntArray("XZ");
                if(xy.length<4 || xy.length>768 || xy.length%2!=0 || total+xy.length>8192)continue;
                lines.add(new Line(xy,leg.getBoolean("Active")));
                total+=xy.length;
            }
            fleet.add(new Train(t,List.copyOf(lines)));
        }
        return new Chart(data.getString("Dimension"), List.copyOf(stations), List.copyOf(vehicles), List.copyOf(segments),List.copyOf(fleet));
    }

    private ClientMapData() {}
}
