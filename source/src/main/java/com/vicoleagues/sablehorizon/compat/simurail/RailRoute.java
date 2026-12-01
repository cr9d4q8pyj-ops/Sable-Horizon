package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.api.track.TrackSegment;
import com.crystaelix.simurail.content.track.CurvedTrackSegment;
import com.crystaelix.simurail.content.track.TrackSegmentHelper;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import net.createmod.catnip.data.Couple;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Bounded index over an admitted, unbranched, static track graph. No world reads. */
final class RailRoute {
    static final int MAX_SEGMENTS = 8192;
    static final int MAX_CELLS = 32768;
    final TrackGraph graph;
    final List<Vector3d> ends = new ArrayList<>();
    private final List<EdgeStamp> edges = new ArrayList<>();
    private final Map<Long, List<TrackSegment>> cells = new HashMap<>();
    private final int nodeCount;
    int segments;
    private int references;

    private record EdgeStamp(TrackNode from, TrackNode to, TrackEdge edge, Object turn, int geometry) {}

    RailRoute(ServerLevel level, TrackGraph graph) {
        this.graph = graph;
        nodeCount = graph.getNodes().size();
        if (nodeCount > MAX_SEGMENTS || nodeCount < 2) throw new IllegalStateException("轨道图规模不适合当前原型");
        Set<TrackNode> visited = new HashSet<>();
        for (var location : graph.getNodes()) {
            if (!location.dimension.equals(level.dimension())) throw new IllegalStateException("暂不支持跨维度线路");
            if (dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).inBounds(
                    (int) Math.floor(location.getLocation().x / 16), (int) Math.floor(location.getLocation().z / 16))) {
                throw new IllegalStateException("暂不支持移动结构上的轨道");
            }
            TrackNode node = graph.locateNode(location);
            var connections = graph.getConnectionsFrom(node);
            if (connections.size() > 2) throw new IllegalStateException("固定线路原型暂不支持道岔或分支轨道图");
            if (connections.size() == 1) ends.add(new Vector3d(location.getLocation().x, location.getLocation().y, location.getLocation().z));
            visited.add(node);
            for (var connection : connections.entrySet()) {
                if (visited.contains(connection.getKey())) continue;
                TrackEdge edge = connection.getValue();
                checkEdge(edge);
                edges.add(new EdgeStamp(node, connection.getKey(), edge, edge.getTurn(), geometry(edge)));
                TrackSegment first = TrackSegmentHelper.fromTrackEdge(graph, edge, false);
                if (first instanceof CurvedTrackSegment curve) {
                    for (int i = 0; i < curve.curve().getSegmentCount(); i++) {
                        add(new CurvedTrackSegment(level.dimension(), curve.curve(), i));
                    }
                } else add(first);
            }
        }
        if (segments == 0) throw new IllegalStateException("轨道图没有可用几何");
    }

    private static void checkEdge(TrackEdge edge) {
        if (edge.isInterDimensional() || edge.getEdgeData().hasPoints() || edge.getEdgeData().hasIntersections()) {
            throw new IllegalStateException("固定线路原型暂不支持传送门、信号、车站或交叉轨道");
        }
    }

    private void add(TrackSegment segment) {
        if (segment == null || ++segments > MAX_SEGMENTS) throw new IllegalStateException("轨道几何超过 8192 段上限");
        if (!segment.start().isFinite() || !segment.end().isFinite() || !segment.normal().isFinite()
                || !Double.isFinite(segment.length()) || segment.length() < 1e-6
                || Math.abs(segment.start().x()) > 30000000 || Math.abs(segment.end().x()) > 30000000
                || Math.abs(segment.start().z()) > 30000000 || Math.abs(segment.end().z()) > 30000000) {
            throw new IllegalStateException("轨道包含无效几何");
        }
        int minX = (int) Math.floor((Math.min(segment.start().x(), segment.end().x()) - 2) / 16);
        int maxX = (int) Math.floor((Math.max(segment.start().x(), segment.end().x()) + 2) / 16);
        int minZ = (int) Math.floor((Math.min(segment.start().z(), segment.end().z()) - 2) / 16);
        int maxZ = (int) Math.floor((Math.max(segment.start().z(), segment.end().z()) + 2) / 16);
        if ((long)(maxX - minX + 1) * (maxZ - minZ + 1) > MAX_CELLS) throw new IllegalStateException("轨道索引范围过大");
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            if (++references > 65536) throw new IllegalStateException("轨道索引引用超过容量上限");
            cells.computeIfAbsent(key(x, z), ignored -> new ArrayList<>()).add(segment);
            if (cells.size() > MAX_CELLS) throw new IllegalStateException("轨道索引超过容量上限");
        }
    }

    List<TrackSegment> nearby(Vector3dc position) {
        return cells.getOrDefault(key((int)Math.floor(position.x() / 16), (int)Math.floor(position.z() / 16)), List.of());
    }

    String invalidReason() {
        if (Create.RAILWAYS.trackNetworks.get(graph.id) != graph || graph.getNodes().size() != nodeCount) return "TRACK_GRAPH_CHANGED";
        for (var stamp : edges) {
            if (graph.getConnection(Couple.create(stamp.from, stamp.to)) != stamp.edge
                    || stamp.edge.getTurn() != stamp.turn || geometry(stamp.edge) != stamp.geometry) return "TRACK_EDGE_CHANGED";
            if (graph.getConnectionsFrom(stamp.from).size() > 2 || graph.getConnectionsFrom(stamp.to).size() > 2
                    || stamp.edge.getEdgeData().hasPoints() || stamp.edge.getEdgeData().hasIntersections()) return "UNSUPPORTED_ROUTE_CHANGED";
        }
        return null;
    }

    private static int geometry(TrackEdge edge) {
        var turn = edge.getTurn();
        return Objects.hash(edge.node1.getLocation().getLocation(), edge.node2.getLocation().getLocation(), edge.getTrackMaterial(),
                turn == null ? null : Objects.hash(turn.starts, turn.axes, turn.normals, turn.smoothing, turn.getMaterial()));
    }

    private static long key(int x, int z) { return ((long)x << 32) ^ (z & 0xffffffffL); }
}
