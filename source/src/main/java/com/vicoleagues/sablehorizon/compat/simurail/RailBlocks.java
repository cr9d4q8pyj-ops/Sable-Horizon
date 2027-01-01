package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track_switch.TrackSwitch;
import com.crystaelix.simurail.extension.SignalEdgeGroupExtension;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** One server-thread interlock per level. Grants are short lived; physical clearance is
 * checked independently on every approach, including unbound and disconnected carriages. */
public final class RailBlocks {
    private static final int LOOKAHEAD = 80;
    private static final int RESERVE = 32;
    // Keep the claims shorter than the scanned path. A high speed train can need more
    // than 2,000 blocks of track to stop on the gentlest brake setting.
    // Same bound as route search. With a nonstandard axle ratio a soft stop
    // may require more than 4096 blocks. Probe only the actual braking window.
    static final int MAX_SCAN=8192;
    static int lookahead(double speed) {
        return (int)Math.clamp(Math.ceil(RailBraking.reserve(speed))+Math.max(32,2*speed),LOOKAHEAD,MAX_SCAN);
    }
    private static final Map<ServerLevel, RailBlocks> LEVELS = new WeakHashMap<>();
    private record Claim(UUID owner, long tick) {}
    private record Section(TrackNode a, TrackNode b, int number) {}
    // Keyed by canonical Create edge sections, junction nodes or actual signal group UUIDs.
    private final Map<Object, Claim> reservations = new HashMap<>();
    private long swept = Long.MIN_VALUE;

    public record Signal(int aspect, double distance, double limit, String reason, int speedLimit) {
        Signal(int aspect, double distance, double limit, String reason) {
            this(aspect, distance, limit, reason, RailSections.OPEN);
        }
        static final Signal NONE = new Signal(-1, -1, Double.POSITIVE_INFINITY, "");
        static Signal stop(double where, String why) {
            return new Signal(0, Math.max(0, where), Math.max(0, where), why);
        }
    }

    static void clear(Object level) { LEVELS.remove(level); }
    static void clearAll() { LEVELS.clear(); }

    private Claim live(Object resource, long now) {
        var claim = reservations.get(resource);
        return claim != null && claim.tick >= now - 2 && claim.tick <= now ? claim : null;
    }

    static boolean owns(Train train, TrackNode node, long now) {
        var desk = LEVELS.get(train.root().getLevel());
        var claim = desk == null ? null : desk.live(node.getLocation(), now);
        return claim != null && claim.owner.equals(train.root().getUniqueId());
    }

    public static void rule(ServerLevel level, RailPlatform from, RailPlatform to, int speed, long now) {
        RailSections.get(level).change(level, from, to, speed, now);
    }
    public static int ruleSpeed(ServerLevel level, RailPlatform from, RailPlatform to) {
        return RailSections.get(level).speed(from, to);
    }
    /** Timetable mileage follows directed rails; it conveys no movement authority. */
    public static double sectionDistance(ServerLevel level, RailPlatform from, RailPlatform to) {
        if (from == null || to == null || from.track().equals(to.track())
                || !from.intact(level) || !to.intact(level)) return Double.NaN;
        try {
            var start = RailSections.origin(level, from);
            double distance = RailPath.find(start, to.track(), to.direction(), Map.of(), null, 0).distance();
            return distance > 0 && distance <= 8192 ? distance : Double.NaN;
        } catch (IllegalStateException unavailable) {
            return Double.NaN;
        }
    }
    public static void releaseRules(ServerLevel level, RailPlatform endpoint) {
        RailSections.get(level).release(endpoint);
    }

    /** A lease prevents two cabs being authorised in the same tick; it is never evidence
     * that a previous train has cleared the track. */
    boolean grant(Object resource, UUID owner, long now, boolean reserve) {
        if (swept != now) {
            reservations.values().removeIf(c -> c.tick < now - 2 || c.tick > now);
            swept = now;
        }
        var other = reservations.get(resource);
        if (other != null && !owner.equals(other.owner)) return false;
        if (reserve) reservations.put(resource, new Claim(owner, now));
        return true;
    }

    private static Set<ServerSubLevel> bodies(Train train) {
        if (train == null) return Set.of();
        var own = new HashSet<ServerSubLevel>();
        own.add(train.root());
        for (var pos : train.bogeys().keySet()) own.add(NavigationAccess.subAt(train.root().getLevel(), pos));
        for (var pos : train.couplers().keySet()) own.add(NavigationAccess.subAt(train.root().getLevel(), pos));
        return own;
    }

    public static boolean occupied(ServerLevel level, BlockPos track, Direction direction, double range, Train except) {
        if (!Double.isFinite(range) || range < 0 || range > 128) return true;
        var box = new AABB(track).inflate(.6 + range * Math.abs(direction.getStepX()), 0,
                .6 + range * Math.abs(direction.getStepZ())).expandTowards(0, 4, 0);
        for (int x = (int)Math.floor(box.minX) >> 4; x <= (int)Math.floor(box.maxX) >> 4; x++)
            for (int z = (int)Math.floor(box.minZ) >> 4; z <= (int)Math.floor(box.maxZ) >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return true;
        return !hulls(level, box, bodies(except)).isEmpty();
    }

    // A single broad-phase query covers the entire lookahead. Keep the body bounds rather
    // than only axles, since an unpowered car can overhang its outer wheel by several blocks.
    private static List<AABB> hulls(ServerLevel level, AABB box, Set<ServerSubLevel> own) {
        var result = new ArrayList<AABB>();
        candidates: for (var sub : SubLevelContainer.getContainer(level).queryIntersecting(new BoundingBox3d(box))) {
            if (sub.isRemoved() || own.contains(sub)) continue;
            var b = sub.boundingBox();
            for (var holder : sub.getPlot().getLoadedChunks())
                for (var entity : holder.getChunk().getBlockEntities().values())
                    if (entity instanceof PhysicsBogeyBlockEntity && !entity.isRemoved()) {
                        result.add(new AABB(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()));
                        continue candidates;
                    }
        }
        return result;
    }

    private static boolean obstructed(List<AABB> bodies, net.minecraft.world.phys.Vec3 p, double margin) {
        for (var hull : bodies)
            if (hull.intersects(p.x-margin, p.y-.75, p.z-margin, p.x+margin, p.y+4.75, p.z+margin)) return true;
        return false;
    }

    static boolean overhang(Train train, net.minecraft.world.phys.Vec3 centre) {
        for (var sub : bodies(train)) {
            if (sub == null || sub.isRemoved()) return true;
            var b = sub.boundingBox();
            if (b.minX() < centre.x + 1.25 && b.maxX() > centre.x - 1.25
                    && b.minZ() < centre.z + 1.25 && b.maxZ() > centre.z - 1.25
                    && b.minY() < centre.y + 4.75 && b.maxY() > centre.y - .75) return true;
        }
        return false;
    }

    /** A train proven at the departure mark may be held there even if the nose
     * projects into the next section. No other car is exempt from the clearance test. */
    private static Set<ServerSubLevel> departure(ServerLevel level, RailPlatform from, long now) {
        var data = com.vicoleagues.sablehorizon.navigation.NavigationData.get(level);
        for (var row : data.stations.values()) {
            if (!row.dimension().equals(level.dimension().location().toString())
                    || !from.equals(row.settings().platform())
                    || !(NavigationAccess.entity(level, row.pos()) instanceof
                         com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity info)
                    || !info.identifies(row.id()) || !info.berth().raised(now)) continue;
            var box = new BoundingBox3d(new AABB(from.track()).inflate(1).expandTowards(0,4,0));
            for (var sub : SubLevelContainer.getContainer(level).queryIntersecting(box)) {
                if (!(sub instanceof ServerSubLevel body) || body.isRemoved()) continue;
                try {
                    var train = RailConsist.scan(body);
                    if (!info.berth().owns(train.root().getUniqueId())) continue;
                    var read = RailStop.measure(train, from);
                    if (Math.abs(read.distance()) <= .5 && read.speed() < .05 && read.angular() < .02)
                        return bodies(train);
                } catch (IllegalStateException invalid) {
                    // An incomplete formation still counts as an obstruction.
                }
            }
        }
        return Set.of();
    }

    static final class Clearance {
        private final RailBlocks desk;
        private final long now;
        private final Set<ServerSubLevel> exempt;
        private AABB window;
        private List<AABB> nearby;
        Clearance(ServerLevel level, RailPlatform from, long now) {
            desk = LEVELS.get(level);
            this.now = now;
            exempt = departure(level, from, now);
        }
        private void unlocked(Object id) {
            if (id == null || desk != null && desk.live(id, now) != null)
                throw RailConsist.fault("section_busy");
        }
        void edge(TrackEdge edge, double begin, double end) {
            if (begin <= 0) unlocked(edge.node1.getLocation());
            if (end >= edge.getLength()) unlocked(edge.node2.getLocation());
            for (var cross : edge.getEdgeData().getIntersections())
                if (cross.location >= begin && cross.location <= end) unlocked(cross.id);
            for (var point : edge.getEdgeData().getPoints()) {
                if (!(point instanceof SignalBoundary lamp)) continue;
                double at = point.getLocationOn(edge);
                if (at < begin || at > end) continue;
                var id = lamp.getGroup(edge.node2);
                unlocked(id);
                var group = Create.RAILWAYS.signalEdgeGroups.get(id);
                if (group == null || group.reserved != null || !group.trains.isEmpty())
                    throw RailConsist.fault("section_busy");
            }
        }
        void point(ServerLevel level, TrackEdge edge, double s, net.minecraft.world.phys.Vec3 pos) {
            unlocked(section(edge, s));
            if (window == null || !window.contains(pos)) {
                window = new AABB(pos,pos).inflate(32);
                nearby = hulls(level, window.inflate(6), exempt);
            }
            if (obstructed(nearby, pos, 1.25)) throw RailConsist.fault("section_busy");
        }
    }

    // A locked turnout remains reserved while any part of its train spans it, even when
    // a driver has let go of the throttle and the lead axle no longer sees the junction.
    static void hold(Train train, TrackNode junction, long now) {
        var desk = LEVELS.computeIfAbsent(train.root().getLevel(), ignored -> new RailBlocks());
        if (!desk.grant(junction.getLocation(), train.root().getUniqueId(), now, true))
            throw RailConsist.fault("signal_reserved");
    }

    private static Section section(TrackEdge edge, double pos) {
        boolean normal = edge.node1.getLocation().compareTo(edge.node2.getLocation()) < 0;
        int part = (int)Math.floor(Math.max(0, normal ? pos : edge.getLength() - pos) / 16);
        return normal ? new Section(edge.node1, edge.node2, part) : new Section(edge.node2, edge.node1, part);
    }

    // Signals and intersections are stored separately from virtual sections. Inspect all
    // constraints first, then publish only the authority up to the earliest stop point.
    private final class Approach {
        private final UUID owner;
        private final long now;
        private final Map<Object,Double> pending = new HashMap<>();
        private final int reserve, ahead;
        Approach(UUID owner,long now,double speed) {
            this.owner=owner;this.now=now;
            reserve=(int)Math.clamp(Math.ceil(RailBraking.reserve(speed))+12,RESERVE,MAX_SCAN-8);
            ahead=lookahead(speed);
        }
        boolean available(Object resource, double distance) {
            var other = live(resource, now);
            if (other != null && !owner.equals(other.owner)) return false;
            if (distance <= reserve) pending.merge(resource, distance, Math::min);
            return true;
        }
        void reserve(double until) {
            pending.forEach((resource, at) -> {
                if (at < until) grant(resource, owner, now, true);
            });
        }
    }

    public static Signal preview(Train train, RailPath.Start start, List<TrackEdge> route,
                                 double until, long now) {
        return check(train, start, route, until, true, now, false, Double.POSITIVE_INFINITY);
    }

    public static Signal examine(Train train, RailPath.Start start, List<TrackEdge> route,
                          double until, boolean auto, long now) {
        return examine(train, start, route, until, auto, now, Double.POSITIVE_INFINITY);
    }

    public static Signal examine(Train train, RailPath.Start start, List<TrackEdge> route,
                                 double until, boolean auto, long now, double horizon) {
        if (Double.isNaN(horizon)) throw RailConsist.fault("input");
        return check(train, start, route, until, auto, now, true, Math.max(0,horizon));
    }

    private static Signal check(Train train, RailPath.Start start, List<TrackEdge> route,
                                double until, boolean auto, long now, boolean acquire, double horizon) {
        var level = train.root().getLevel();
        var desk = acquire ? LEVELS.computeIfAbsent(level, ignored -> new RailBlocks()) : LEVELS.get(level);
        if (desk == null) desk = new RailBlocks();
        double speed=RailDrive.speed(train);
        var request = desk.new Approach(train.root().getUniqueId(), now,speed);
        var restriction = RailSections.get(level).ahead(train,start, route, Math.min(request.ahead,until),speed);
        var signal = desk.scan(train, start, route, until, auto, request, restriction.closedAt());
        if (acquire) request.reserve(Math.min(signal.limit(),horizon));
        return new Signal(signal.aspect, signal.distance, signal.limit, signal.reason, restriction.speed());
    }

    private Signal scan(Train train, RailPath.Start start, List<TrackEdge> route,
                        double until, boolean auto, Approach request, double closedAt) {
        var level = train.root().getLevel();
        var lead = start.edge().getPosition(start.graph(), start.position() / start.edge().getLength());
        var nearby = hulls(level, new AABB(lead, lead).inflate(Math.min(request.ahead,until+6) + 12), bodies(train));
        double from = -start.position(), end = Math.min(request.ahead, until + 6);
        double notice = Double.POSITIVE_INFINITY;
        double limit = closedAt;
        String issue = Double.isFinite(closedAt) ? "section_closed" : "";
        for (var edge : route) {
            if (from >= end || from >= limit) break;
            double len = edge.getLength();
            if (edge.isInterDimensional() || !(len > 0) || !Double.isFinite(len)
                    || edge.node1.getLocation().dimension != level.dimension()
                    || start.graph().getConnectionsFrom(edge.node1).get(edge.node2) != edge)
                return Signal.stop(from, "signal_unknown");
            for (var crossing : edge.getEdgeData().getIntersections()) {
                double at = from + crossing.location;
                if (at < 0 || at > end || at >= limit) continue;
                notice = Math.min(notice, at);
                var centre = edge.getPosition(start.graph(), crossing.location / len);
                if (crossing.id == null) { issue = "signal_unknown"; limit = at; }
                else if (obstructed(nearby, centre, 5)) { issue = "signal_occupied"; limit = at; }
                else if (!request.available(crossing.id, at)) { issue = "signal_reserved"; limit = at; }
            }
            for (var point : edge.getEdgeData().getPoints()) {
                double at = point.getLocationOn(edge) + from;
                if (at > end || at >= limit) continue;
                if (point instanceof SignalBoundary signal && at >= 0) {
                    notice = Math.min(at, notice);
                    var reason = signal(train, signal, edge.node2, request, at);
                    if (!reason.isEmpty()) { issue = reason; limit = at; }
                }
                // An outside switch can move without consulting us. Never grant autonomous
                // passage over one, even if it happens to match the requested exit right now.
                if (auto && point instanceof TrackSwitch sw && sw.isPrimary(edge.node2)
                        && from + len >= 0 && from + len <= end && from + len < limit) {
                    issue = "switch_blocked";
                    limit = from + len;
                }
            }

            // The graph may retain edges over unloaded terrain. Make bounded probes against
            // live chunks and Sable's spatial index. Never force-load a chunk for a signal.
            double s = Math.max(0, -from);
            double to = Math.min(len, Math.min(limit, end) - from);
            Object last = null;
            while (s <= to) {
                var pos = edge.getPosition(start.graph(), s / len);
                double distance = s + from;
                if (level.getChunkSource().getChunkNow((int)Math.floor(pos.x) >> 4,
                        (int)Math.floor(pos.z) >> 4) == null) return Signal.stop(distance, "signal_unknown");
                if (obstructed(nearby, pos, 1.25)) return Signal.stop(distance, "signal_occupied");
                var section = section(edge, s);
                if (!section.equals(last) && !request.available(section, distance))
                    return Signal.stop(distance, "signal_reserved");
                last = section;
                if (s >= to) break;
                s = Math.min(s + 2, to);
            }
            from += len;
            if (from > end || from >= limit) break;
            if (start.graph().getConnectionsFrom(edge.node2).size() > 2) {
                notice = Math.min(notice, from);
                if (obstructed(nearby, edge.getPosition(start.graph(), 1), 5))
                    return Signal.stop(from, "signal_occupied");
                if (!request.available(edge.node2.getLocation(), from))
                    return Signal.stop(from, "signal_reserved");
            }
        }
        if (Double.isFinite(limit)) return Signal.stop(limit, issue);
        if (Double.isFinite(notice)) return new Signal(notice > request.reserve ? 1 : 2, notice, Double.POSITIVE_INFINITY, "");
        return Signal.NONE;
    }

    private String signal(Train train, SignalBoundary signal, TrackNode next, Approach request, double distance) {
        if (!signal.canNavigateVia(next) || signal.isForcedRed(next)) return "signal_red";
        var level = train.root().getLevel();
        var positions = signal.blockEntities.get(signal.isPrimary(next));
        for (var pos : positions.keySet()) {
            if (!(NavigationAccess.entity(level, pos) instanceof SignalBlockEntity lamp)
                    || lamp.getSignal() != signal || lamp.getState() == SignalBlockEntity.SignalState.INVALID)
                return "signal_unknown";
            if (lamp.getState() == SignalBlockEntity.SignalState.RED || lamp.isPowered()) return "signal_red";
        }
        var id = signal.getGroup(next);
        var group = Create.RAILWAYS.signalEdgeGroups.get(id);
        if (group == null || !(group instanceof SignalEdgeGroupExtension detector)) return "signal_unknown";
        var lead = (PhysicsBogeyBlockEntity) train.bogeys().values().iterator().next();
        if (group.reserved != null || !group.trains.isEmpty() || detector.simurail$isOccupiedUnless(lead.getGroup()))
            return "signal_occupied";
        return request.available(id, distance) ? "" : "signal_reserved";
    }
}
