package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCoupler;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** Follow the physical couplers outwards from the cab. A car at the other end of a
 * bend can face a different direction, so never project the whole train onto the cab axis. */
final class RailFormation {
    record Lead(PhysicsBogeyAxle axle, Vector3d heading) {}
    private record Car(int rank, Vector3d direction) {}
    private final Map<ServerSubLevel, Car> cars = new IdentityHashMap<>();

    java.util.List<ServerSubLevel> ordered(){
        return cars.keySet().stream().sorted(java.util.Comparator.<ServerSubLevel>comparingInt(body->cars.get(body).rank)
                .reversed().thenComparing(ServerSubLevel::getUniqueId)).toList();
    }

    Vector3d heading(ServerSubLevel body) {
        var car = cars.get(body);
        if (car == null) throw fault("connection");
        return car.direction;
    }

    static RailFormation of(Train train, Vector3dc head) {
        var chain = new RailFormation();
        var root = train.root();
        chain.cars.put(root, new Car(0, new Vector3d(head)));
        if (train.cars() <= 1) return chain;
        var axes = new IdentityHashMap<ServerSubLevel, Vector3d>();
        for (var b : train.bogeys().values()) {
            var body = NavigationAccess.subAt(root.getLevel(), b.getBlockPos());
            if (body == null) throw fault("connection");
            var side = ((PhysicsBogeyBlockEntity)b).getFacing();
            axes.computeIfAbsent(body, k -> k.logicalPose().orientation()
                    .transform(new Vector3d(side.getStepX(), 0, side.getStepZ())));
        }
        var search = new ArrayDeque<ServerSubLevel>();
        search.add(root);
        while (!search.isEmpty()) {
            var body = search.remove();
            var here = chain.cars.get(body);
            for (var be : train.couplers().values()) {
                var hook = (AutomaticCoupler) be;
                if (!hook.hasCouplerPartner() || body != NavigationAccess.subAt(root.getLevel(), be.getBlockPos()))
                    continue;
                var other = NavigationAccess.subAt(root.getLevel(), hook.getCouplerPartner());
                if (other == null) throw fault("coupler");
                if (chain.cars.containsKey(other)) continue;
                var axis = axes.get(other);
                if (axis == null || Math.abs(axis.dot(here.direction)) < .2) throw fault("alignment");
                if (axis.dot(here.direction) < 0) axis.negate();
                double projection = new Vector3d(other.logicalPose().position())
                        .sub(body.logicalPose().position()).dot(here.direction);
                if (!Double.isFinite(projection) || Math.abs(projection) < .05) throw fault("alignment");
                chain.cars.put(other, new Car(here.rank + (projection < 0 ? -1 : 1), axis));
                search.add(other);
            }
        }
        if (chain.cars.size() != train.cars()) throw fault("coupler");
        return chain;
    }

    Lead lead(Train train, int sign) {
        PhysicsBogeyAxle first = null;
        Vector3d heading = null;
        int rank = Integer.MIN_VALUE;
        double projection = Double.NEGATIVE_INFINITY;
        for (var be : train.bogeys().values()) {
            var car = cars.get(NavigationAccess.subAt(train.root().getLevel(), be.getBlockPos()));
            if (car == null) throw fault("connection");
            var wheel = (PhysicsBogeyBlockEntity) be;
            for (int i = 0; i < 2; i++) {
                var axle = wheel.getAxle(i == 0);
                if (!axle.hasTrack() || axle.getTrackGraph() == null) throw fault("offline");
                var p = axle.getTrackPoint().getPosition(axle.getTrackGraph());
                double at = car.direction.dot(p.x, p.y, p.z) * sign;
                if (car.rank * sign > rank || car.rank * sign == rank && at > projection) {
                    rank = car.rank * sign;
                    projection = at;
                    first = axle;
                    heading = car.direction;
                }
            }
        }
        if (first == null) throw fault("offline");
        return new Lead(first, new Vector3d(heading).mul(sign));
    }
}
