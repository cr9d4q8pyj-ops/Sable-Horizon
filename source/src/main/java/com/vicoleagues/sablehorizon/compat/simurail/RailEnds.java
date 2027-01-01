package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** Look ahead from the physical wheel contacts. No world reads, route search or switch operation. */
final class RailEnds {
    private RailEnds() {}

    static boolean ahead(Train train, Vector3dc heading, int notch, double speed, RailJunctions turns, boolean automatic) {
        double margin = RailBraking.bufferDistance(speed,automatic);
        var formation = RailFormation.of(train, heading);
        for (var be : train.bogeys().values()) {
            var local = formation.heading(com.vicoleagues.sablehorizon.navigation.NavigationAccess.subAt(
                    train.root().getLevel(), be.getBlockPos()));
            var bogey = (PhysicsBogeyBlockEntity) be;
            if (nearEnd(bogey.getAxle(true), local, notch, margin, turns)
                    || nearEnd(bogey.getAxle(false), local, notch, margin, turns)) return true;
        }
        return false;
    }

    private static boolean nearEnd(PhysicsBogeyAxle axle, Vector3dc heading, int notch, double margin, RailJunctions turns) {
        var graph = axle.getTrackGraph();
        var p = axle.getTrackPoint();
        if (graph == null || p == null || p.edge == null || p.node1 == null || p.node2 == null
                || !Double.isFinite(p.position) || p.edge.isInterDimensional()) throw fault("offline");
        var tangent = p.edge.getDirectionAt(p.position);
        double projection = heading.dot(tangent.x, tangent.y, tangent.z) * Integer.signum(notch);
        if (!(Math.abs(projection) > .25)) throw fault("alignment");
        boolean positive = projection > 0;
        double remaining = positive ? p.edge.getLength() - p.position : p.position;
        var edge = positive ? p.edge : graph.getConnectionsFrom(p.node2).get(p.node1);
        // Check the chosen exit as well, so a short siding still gets end protection.
        for (int i = 0; i < RailBlocks.MAX_SCAN+16 && remaining <= margin; i++) {
            if (edge == null) throw fault("offline");
            edge = turns.outgoing(graph, edge);
            if (edge == null || edge.isInterDimensional()) return true;
            remaining += edge.getLength();
        }
        return remaining <= margin;
    }
}
