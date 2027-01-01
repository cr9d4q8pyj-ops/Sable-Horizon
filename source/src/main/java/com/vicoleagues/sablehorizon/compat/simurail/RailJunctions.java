package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track_switch.TrackSwitch;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.vicoleagues.sablehorizon.compat.RailClutch;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** Local steering for an assembled train. Locks are per physical crossing, never global switch commands. */
final class RailJunctions {
    private record Crossing(TrackEdge approach, TrackNode exit, Vec3 origin, Vec3 forward, int side) {}
    private final Map<TrackNode, Crossing> crossings = new LinkedHashMap<>();
    private Map<TrackNode, TrackNode> exits = Map.of();
    private int pending, side, distance = -1;
    private boolean controlled;
    private RailBlocks.Signal signal = RailBlocks.Signal.NONE;
    private TrackEdge previous;
    private int passed;
    private long plannedAt = Long.MIN_VALUE;
    private List<TrackEdge> planned = List.of();
    private double authority = Double.POSITIVE_INFINITY;

    private RailEnvelope envelope=RailEnvelope.OPEN;
    RailEnvelope envelope(){return envelope;}
    int passed() { return passed; }
    void resume(int count) {
        if (count < 0 || count > RailPath.MAX_MOVES) throw fault("tape");
        finishLeg();
        passed = count;
    }
    void finishLeg() {
        previous = null;
        planned = List.of();
        plannedAt = Long.MIN_VALUE;
        authority = Double.POSITIVE_INFINITY;
        passed = pending = 0;
        signal = RailBlocks.Signal.NONE;
    }
    double signalDistance() { return signal.limit(); }
    String signalIssue() { return signal.reason(); }
    int speedLimit() { return signal.speedLimit(); }
    record Node(BlockPos pos, double distance, boolean split, int side, boolean locked) {}
    record Probe(double distance, List<Node> nodes, boolean locked, double blockedAt, String issue, double entry) {}

    // Asking about an alternative must never acquire a lease, change the recorded
    // outlet, or consume a move. The server can compare all candidates first.
    Probe probe(Train train, Vector3dc heading, BlockPos rail, Direction entry,
                CompoundTag tape, int consumed, long now) {
        var lead = RailFormation.of(train, heading).lead(train, 1);
        var start = RailPath.start(lead.axle(), lead.heading());
        if (tape != null && !tape.isEmpty() && previous != null && previous != start.edge()
                && previous.node2 == start.edge().node1 && exits(start.graph(),previous).size() > 1) {
            RailPath.verify(tape, consumed, previous, start.edge());
            consumed++;
        }
        var route = RailPath.find(start, rail, entry, exits, tape, consumed);
        var aspect = RailBlocks.preview(train, start, route.edges(), route.distance(), now);
        var nodes = new ArrayList<Node>();
        boolean locked = crossing();
        double distance = -start.position(), entrance = Double.POSITIVE_INFINITY;
        for (int i = 0; i + 1 < route.edges().size(); i++) {
            var edge = route.edges().get(i);
            distance += edge.getLength();
            if (distance > route.distance()) break;
            if (start.graph().getConnectionsFrom(edge.node2).size() < 3) continue;
            boolean split = exits(start.graph(), edge).size() > 1;
            if (split) entrance = distance;
            boolean own = crossings.containsKey(edge.node2) || RailBlocks.owns(train, edge.node2, now);
            locked |= own;
            if (nodes.size() < 16)
                nodes.add(new Node(BlockPos.containing(edge.node2.getLocation().getLocation()),
                        distance, split, side(edge, route.edges().get(i+1)), own));
        }
        // Once the front has crossed, that node no longer appears in RailPath.find.
        // Keep it visible to other departures until the last axle and body clear.
        for (var held : crossings.values()) {
            var pos = BlockPos.containing(held.origin);
            if (nodes.stream().noneMatch(n -> n.pos.equals(pos) && n.distance < 4)) {
                boolean split = exits(start.graph(),held.approach).size() > 1;
                nodes.addFirst(new Node(pos,0,split,held.side,true));
            }
        }
        return new Probe(route.distance(), List.copyOf(nodes), locked, aspect.limit(), aspect.reason(), entrance);
    }
    static String tapeSummary(CompoundTag tape) {
        if (tape.isEmpty()) return "";
        var moves = RailPath.moves(tape);
        var view = new java.util.StringJoiner(" · ");
        for (int i=0; i<Math.min(8, moves.size()); i++) {
            var side = moves.getCompound(i).getInt("Side");
            view.add(side < 0 ? "L" : side > 0 ? "R" : "↑");
        }
        if (moves.size() > 8) view.add("…");
        return moves.isEmpty() ? "↑" : view.toString();
    }

    static int side(TrackEdge from, TrackEdge to) {
        double angle = bend(from, to);
        return Math.abs(angle) < 1e-5 ? 0 : angle < 0 ? -1 : 1;
    }

    double plan(Train train, Vector3dc heading, BlockPos rail, Direction entry, CompoundTag tape,
                boolean teaching, long now) {
        return plan(train,heading,rail,entry,tape,teaching,now,Double.POSITIVE_INFINITY);
    }

    // A queued service keeps its final destination but may not lock anything
    // beyond the waiting point. Existing crossings always remain protected.
    double plan(Train train, Vector3dc heading, BlockPos rail, Direction entry, CompoundTag tape,
                boolean teaching, long now, double horizon) {
        if (Double.isNaN(horizon)) throw fault("input");
        plannedAt = Long.MIN_VALUE;
        var lead = RailFormation.of(train, heading).lead(train, 1);
        var start = RailPath.start(lead.axle(), lead.heading());
        if (teaching && tape.isEmpty()) {
            tape.putInt("Version", 1);
            tape.put("Moves", new ListTag());
        }
        // Commit the outlet only after the leading axle actually crossed it, never at keypress.
        if (!tape.isEmpty() && previous != null && previous != start.edge()) {
            if (previous.node2 != start.edge().node1 || !previous.canTravelTo(start.edge()))
                throw fault("tape");
            if (exits(start.graph(), previous).size() > 1) {
                if (teaching) RailPath.record(tape, previous, start.edge());
                else RailPath.verify(tape, passed, previous, start.edge());
                passed++;
            }
        }
        previous = start.edge();
        var route = RailPath.find(start, rail, entry, exits, teaching ? null : tape, teaching ? 0 : passed);
        if (!teaching) {
            planned = route.edges();
            plannedAt = now;
            authority = Math.max(0,horizon);
            signal = RailBlocks.examine(train, start, planned, route.distance(), true, now, authority);
            envelope=RailEnvelope.scan(train,start,planned,Math.min(route.distance(),RailBlocks.lookahead(RailDrive.speed(train))),
                    RailConsist.drive(train.cab()).profile());
        }
        return route.distance();
    }

    void request(int turn) {
        if (turn < -1 || turn > 1) throw fault("input");
        if (turn != 0) pending = turn;
    }
    void cancel() {
        envelope=RailEnvelope.OPEN;
        pending = side = 0;
        distance = -1;
        controlled = false;
        // A driver can get out while the coaches are still moving over the turnout.
    }
    boolean crossing() { return !crossings.isEmpty(); }
    boolean holding(BlockPos node) {
        for (var lock : crossings.values()) if (BlockPos.containing(lock.origin).equals(node)) return true;
        return false;
    }
    void describe(CompoundTag tag) {
        tag.putInt("RailSignal", signal.aspect());
        tag.putInt("RailSignalDistance", (int)Math.ceil(signal.distance()));
        tag.putString("RailSignalIssue", signal.reason().isEmpty() ? "" : "sablehorizon.rail." + signal.reason());
        tag.putInt("RailTurn", distance >= 0 ? side : pending);
        tag.putInt("RailFork", distance);
        tag.putBoolean("RailSwitch", controlled);
        if (crossing()) {
            tag.putBoolean("RailCrossing", true);
            tag.putInt("RailLockedSide", crossings.values().iterator().next().side);
        }
    }

    static List<Map.Entry<TrackNode, TrackEdge>> exits(TrackGraph graph, TrackEdge incoming) {
        var result = new ArrayList<Map.Entry<TrackNode, TrackEdge>>(3);
        for (var entry : graph.getConnectionsFrom(incoming.node2).entrySet())
            if (entry.getKey() != incoming.node1 && incoming.canTravelTo(entry.getValue())) result.add(entry);
        return result;
    }
    private static TrackNode roadside(TrackEdge incoming, List<Map.Entry<TrackNode, TrackEdge>> options) {
        for (var point : incoming.getEdgeData().getPoints().reversed()) {
            if (point instanceof TrackSwitch sw && sw.isPrimary(incoming.node2) && sw.isActive()) {
                var choice = sw.selectTarget(options);
                if (choice == null) throw fault("switch_blocked");
                return choice.getKey();
            }
        }
        return null;
    }
    // Compare outgoing tangents in the direction of travel, including backing up.
    // Curves start tangent to the straight, so sample a little way into each exit.
    private static double bend(TrackEdge approach, TrackEdge exit) {
        Vec3 forward = approach.getDirectionAt(approach.getLength());
        Vec3 delta = exit.getDirection(true);
        return forward.x * delta.z - forward.z * delta.x;
    }
    private static TrackEdge choose(TrackEdge incoming, List<Map.Entry<TrackNode, TrackEdge>> options, int turn) {
        TrackEdge best = null;
        double score = Double.NEGATIVE_INFINITY;
        for (var entry : options) {
            var edge = entry.getValue();
            double angle = bend(incoming, edge);
            double value = turn == 0 ? -Math.abs(angle) : angle * turn;
            if (value > score) { best = edge; score = value; }
        }
        if (best == null) throw fault("offline");
        return best;
    }

    private void rebuild() {
        var choices = new LinkedHashMap<TrackNode,TrackNode>();
        crossings.forEach((node, crossing) -> choices.put(node, crossing.exit));
        exits = Map.copyOf(choices);
    }

    /** Measure from real axle positions, not the cab, powered wheels or order of the car list. */
    private static boolean clear(Train train, Crossing lock) {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (var be : train.bogeys().values()) {
            var wheel = (PhysicsBogeyBlockEntity)be;
            for (int i=0; i<2; i++) {
                var axle = wheel.getAxle(i==0);
                if (!axle.hasTrack() || axle.getTrackGraph() == null) return false;
                var at = axle.getTrackPoint().getPosition(axle.getTrackGraph());
                double offset = at.subtract(lock.origin).dot(lock.forward);
                min = Math.min(min, offset);
                max = Math.max(max, offset);
            }
        }
        return (min > 5 || max < -5) && !RailBlocks.overhang(train, lock.origin);
    }

    /** A trailing junction also stays held until the rearmost axle clears. Merges do not consume a key. */
    void update(Train train, Vector3dc heading, int notch, long now) {
        if (crossing() && crossings.values().removeIf(lock -> clear(train, lock))) rebuild();
        for (var junction : crossings.keySet()) RailBlocks.hold(train, junction, now);
        distance = -1;
        controlled = false;
        if (notch != 0) {
            var lead = RailFormation.of(train, heading).lead(train, Integer.signum(notch));
            var start = RailPath.start(lead.axle(), lead.heading());
            boolean auto = plannedAt == now && notch > 0;
            if (!auto) {
                plannedAt = Long.MIN_VALUE;
                double speed=RailDrive.speed(train);
                int ahead=RailBlocks.lookahead(speed);
                var path=manual(start,ahead);
                signal = RailBlocks.examine(train, start, path, Double.POSITIVE_INFINITY, false, now);
                envelope=RailEnvelope.scan(train,start,path,ahead,RailConsist.drive(train.cab()).profile());
                if (signal.limit() <= 5 + RailBraking.reserve(speed) && !signal.reason().isEmpty())
                    throw fault(signal.reason());
            }
            survey(start, auto ? authority : Double.POSITIVE_INFINITY);
        }
        if (!crossing()) return;
        for (var be : train.bogeys().values()) {
            var wheel = (PhysicsBogeyBlockEntity)be;
            for (int i=0; i<2; i++)
                if (wheel.getAxle(i==0) instanceof RailClutch axle) axle.horizon$guide(now, exits);
        }
        for (var lock : crossings.values()) {
            var graph = ((PhysicsBogeyBlockEntity)train.bogeys().values().iterator().next()).getAxle(true).getTrackGraph();
            if (graph == null || graph.getConnectionsFrom(lock.approach.node1).get(lock.approach.node2)!=lock.approach
                    || !graph.getConnectionsFrom(lock.approach.node2).containsKey(lock.exit)) throw fault("switch_blocked");
            var forced = roadside(lock.approach, exits(graph,lock.approach));
            if (forced != null && forced != lock.exit) throw fault("switch_blocked");
        }
    }

    private List<TrackEdge> manual(RailPath.Start start,int ahead) {
        List<TrackEdge> route = new ArrayList<>();
        var edge = start.edge();
        double distance = -start.position();
        for (int i=0; i<ahead+16 && distance < ahead && edge != null; i++) {
            route.add(edge);
            distance += edge.getLength();
            if (distance >= ahead) break;
            edge = outgoing(start.graph(), edge);
        }
        return route;
    }

    private TrackEdge plannedExit(TrackEdge incoming) {
        if (plannedAt == Long.MIN_VALUE) return null;
        for (int i=0; i<planned.size()-1; i++)
            if (planned.get(i) == incoming) return planned.get(i+1);
        return null;
    }

    private void survey(RailPath.Start start, double horizon) {
        var graph = start.graph();
        TrackEdge current = start.edge();
        double remaining = current.getLength() - start.position();
        for (int hop=0; hop<48 && remaining<=56 && remaining<horizon; hop++) {
            if (current == null || current.isInterDimensional()) throw fault("offline");
            var options = exits(graph, current);
            if (options.isEmpty()) return;
            if (options.size()==1) {
                if (remaining <= 3 && remaining < signal.limit() && graph.getConnectionsFrom(current.node2).size() > 2
                        && !crossings.containsKey(current.node2)) {
                    var exit = options.getFirst().getKey();
                    crossings.put(current.node2, new Crossing(current, exit, current.getPosition(graph, 1),
                            current.getDirectionAt(current.getLength()), 0));
                    rebuild();
                }
                current = options.getFirst().getValue();
                remaining += current.getLength();
                continue;
            }
            if (crossings.containsKey(current.node2)) return;
            var planned = plannedExit(current);
            var target = planned != null ? planned : choose(current, options, pending);
            if (planned != null && signal.reason().equals("switch_blocked") && signal.limit() <= remaining + .01) {
                controlled = true;
                distance = (int)Math.ceil(remaining);
                side = side(current, planned);
                return;
            }
            var forced = roadside(current, options);
            if (forced != null) {
                controlled = true;
                if ((pending != 0 || planned != null) && forced != target.node2) throw fault("switch_blocked");
                target = graph.getConnectionsFrom(current.node2).get(forced);
            }
            if (target == null || target.isInterDimensional()) throw fault("switch_blocked");
            side = side(current, target);
            distance = (int)Math.ceil(Math.max(0, remaining));
            if (remaining <= 3 && remaining < signal.limit()) {
                var lock = new Crossing(current, target.node2, current.getPosition(graph, 1),
                        current.getDirectionAt(current.getLength()), side);
                crossings.put(current.node2, lock);
                rebuild();
                pending = 0;
                distance = -1;
            }
            return;
        }
    }

    TrackEdge outgoing(TrackGraph graph, TrackEdge incoming) {
        var choices = exits(graph, incoming);
        if (choices.isEmpty()) return null;
        if (choices.size()==1) return choices.getFirst().getValue();
        var locked = exits.get(incoming.node2);
        if (locked == null) locked = roadside(incoming, choices);
        if (locked == null && plannedExit(incoming) != null) return plannedExit(incoming);
        return locked != null ? graph.getConnectionsFrom(incoming.node2).get(locked) : choose(incoming, choices, pending);
    }
}
