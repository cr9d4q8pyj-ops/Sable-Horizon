package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** Directed Create edges. Distances start at an actual TravellingPoint, never the cab's world position. */
public final class RailPath {
    static final int MAX_MOVES = 128;
    public record Start(TrackGraph graph, TrackEdge edge, double position) {}
    public record Route(List<TrackEdge> edges, double distance) {}
    private record Key(TrackEdge edge, int move) {}
    private record Step(Key key, double start, Step previous) {}
    private RailPath() {}

    public static Start start(PhysicsBogeyAxle axle, Vector3dc heading) {
        var p = axle.getTrackPoint();
        var graph = axle.getTrackGraph();
        if (p == null || graph == null || p.edge == null || !Double.isFinite(p.position)) throw fault("offline");
        var tangent = p.edge.getDirectionAt(p.position);
        double alignment = heading.dot(tangent.x, tangent.y, tangent.z);
        if (!(Math.abs(alignment) > .25)) throw fault("alignment");
        var edge = alignment > 0 ? p.edge : reverse(graph, p.edge);
        if (edge == null || edge.isInterDimensional() || graph.getConnectionsFrom(edge.node1).get(edge.node2) != edge)
            throw fault("offline");
        return new Start(graph, edge, alignment > 0 ? p.position : edge.getLength() - p.position);
    }

    private static TrackEdge reverse(TrackGraph graph, TrackEdge edge) {
        return graph.getConnectionsFrom(edge.node2).get(edge.node1);
    }

    /** Station markers refer only to the centre of a straight, horizontal, cardinal track block. */
    static double marker(TrackEdge edge, BlockPos track, Direction direction) {
        if (edge.isTurn() || edge.isInterDimensional()) return Double.NaN;
        var a = edge.node1.getLocation().getLocation();
        var b = edge.node2.getLocation().getLocation();
        var axis = Vec3.atLowerCornerOf(direction.getNormal());
        if (b.subtract(a).normalize().dot(axis) < .999999 || Math.floor(a.y) != track.getY()) return Double.NaN;
        var delta = Vec3.atBottomCenterOf(track).subtract(a);
        if (Math.abs(axis.x * delta.z - axis.z * delta.x) > 1e-4) return Double.NaN;
        double s = delta.dot(axis);
        return s >= -1e-5 && s <= edge.getLength() + 1e-5 ? s : Double.NaN;
    }

    /** Local measurement only: don't guess which branch was taken. Positive means the marker is ahead. */
    public static double offset(PhysicsBogeyAxle axle, BlockPos track, Direction direction) {
        if (axle == null || !axle.hasTrack() || track == null || direction == null) return Double.NaN;
        var point = axle.getTrackPoint();
        var graph = axle.getTrackGraph();
        if (point == null || point.edge == null || graph == null || !Double.isFinite(point.position)) return Double.NaN;
        for (int way : new int[]{1, -1}) {
            var edge = way == 1 ? point.edge : reverse(graph, point.edge);
            if (edge == null) return Double.NaN;
            double from = way == 1 ? -point.position : point.position - edge.getLength();
            for (int hop = 0; hop < 64 && from <= 64; hop++) {
                if (edge == null || edge.isInterDimensional() || graph.getConnectionsFrom(edge.node1).get(edge.node2) != edge)
                    break;
                double d = marker(edge, track, direction);
                if (Double.isFinite(d) && d + from >= -1e-5 && d + from <= 64) return d + from;
                d = marker(edge, track, direction.getOpposite());
                if (Double.isFinite(d) && d + from >= -1e-5 && d + from <= 64) return -(d + from);
                from += edge.getLength();
                var options = RailJunctions.exits(graph, edge);
                if (options.size() != 1) break;
                edge = options.getFirst().getValue();
            }
        }
        return Double.NaN;
    }

    static ListTag moves(CompoundTag tape) {
        if (tape.getInt("Version") != 1 || !tape.contains("Moves", Tag.TAG_LIST)) throw fault("tape");
        var moves = tape.getList("Moves", Tag.TAG_COMPOUND);
        if (moves.size() > MAX_MOVES || moves != tape.get("Moves")) throw fault("tape");
        return moves;
    }

    public static void record(CompoundTag tape, TrackEdge incoming, TrackEdge outgoing) {
        var moves = moves(tape);
        if (moves.size() >= MAX_MOVES) throw fault("tape_full");
        var move = new CompoundTag();
        move.putIntArray("From", id(incoming.node1));
        move.putIntArray("Via", id(incoming.node2));
        move.putIntArray("To", id(outgoing.node2));
        move.putInt("Side", RailJunctions.side(incoming, outgoing));
        moves.add(move);
    }

    // Network node IDs are recreated after a reload. Track graph half-block coordinates and
    // height offset identify each directed connector within the schedule's dimension.
    private static int[] id(TrackNode node) {
        var p = node.getLocation();
        return new int[]{p.getX(), p.getY(), p.getZ(), p.yOffsetPixels};
    }

    private static boolean matches(CompoundTag move, TrackEdge incoming, TrackEdge outgoing) {
        return java.util.Arrays.equals(move.getIntArray("From"), id(incoming.node1))
                && java.util.Arrays.equals(move.getIntArray("Via"), id(incoming.node2))
                && java.util.Arrays.equals(move.getIntArray("To"), id(outgoing.node2));
    }

    static void verify(CompoundTag tape, int step, TrackEdge incoming, TrackEdge outgoing) {
        var moves = moves(tape);
        if (step < 0 || step >= moves.size() || !matches(moves.getCompound(step), incoming, outgoing)) throw fault("tape");
    }

    /** The search state includes the incoming edge and the next recorded turnout, not just a
     * node. An approach facing the wrong way cannot satisfy a marker or take a trailing fork. */
    public static Route find(Start start, BlockPos target, Direction entry, Map<TrackNode, TrackNode> locks,
                      CompoundTag tape, int passed) {
        return find(start,target,entry,locks,tape,passed,null);
    }
    static Route find(Start start, BlockPos target,Direction entry,Map<TrackNode,TrackNode> locks,
                      CompoundTag tape,int passed,com.vicoleagues.sablehorizon.navigation.RailPlatform avoid){
        ListTag moves = tape == null || tape.isEmpty() ? null : moves(tape);
        if (passed < 0 || moves != null && passed > moves.size()) throw fault("tape");
        var queue = new PriorityQueue<Step>(Comparator.comparingDouble(Step::start));
        queue.add(new Step(new Key(start.edge, passed), -start.position, null));
        Set<Key> seen = new HashSet<>();
        Step best = null;
        double distance = Double.POSITIVE_INFINITY;
        while (!queue.isEmpty()) {
            var cur = queue.poll();
            if (cur.start >= distance) break;
            if (cur.start > 8192 || seen.size() >= 4096) throw fault("path_limit");
            if (!seen.add(cur.key)) continue;
            var edge = cur.key.edge;
            int index = cur.key.move;
            if (edge.isInterDimensional() || !Double.isFinite(edge.getLength()) || edge.getLength() <= 0) continue;
            double at = marker(edge, target, entry);
            if(avoid!=null) {
                double bypass=marker(edge,avoid.track(),avoid.direction());
                if(Double.isFinite(bypass) && cur.start+bypass>=0 && !(bypass>at))continue;
            }
            // One-way signals participate in path finding. A temporary red signal still belongs
            // to the route and is supervised separately, never silently bypassed.
            boolean blocked = false;
            for (var point : edge.getEdgeData().getPoints()) {
                if (!(point instanceof SignalBoundary signal) || signal.canNavigateVia(edge.node2)) continue;
                double s = signal.getLocationOn(edge);
                if (s + cur.start >= 0) {
                    blocked = true;
                    if (s < at) at = Double.NaN;
                }
            }
            if (Double.isFinite(at) && cur.start + at < distance && (moves == null || index == moves.size())) {
                distance = cur.start + at;
                best = cur;
            }
            if (blocked || cur.start + edge.getLength() >= distance) continue;
            var options = RailJunctions.exits(start.graph, edge);
            var forced = locks.get(edge.node2);
            boolean recorded = options.size() > 1 && moves != null;
            for (var e : options) {
                if (forced != null && e.getKey() != forced || e.getValue().isInterDimensional()) continue;
                if (recorded && (index == moves.size() || !matches(moves.getCompound(index), edge, e.getValue()))) continue;
                var key = new Key(e.getValue(), recorded ? index + 1 : index);
                if (!seen.contains(key)) queue.add(new Step(key, cur.start + edge.getLength(), cur));
            }
        }
        if (best == null) throw fault(moves == null ? "path" : "tape");
        var edges = new ArrayList<TrackEdge>();
        for (var s = best; s != null; s = s.previous) edges.add(s.key.edge);
        java.util.Collections.reverse(edges);
        return new Route(List.copyOf(edges), distance);
    }
}
