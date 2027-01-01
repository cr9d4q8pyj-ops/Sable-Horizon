package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;

/** Compare real rail contacts across the entire consist. The foremost axle by
 * signed rail coordinate is independent of cab facing, selected motors and map ordering. */
public final class RailStop {
    private record Visit(UUID train, WeakReference<MachineInfoBlockEntity> station) {}
    private static final Map<BlockEntity, Visit> VISITS = new WeakHashMap<>();
    private static final boolean TRACE = Boolean.getBoolean("sablehorizon.platformTrace");
    public record Result(double distance, boolean reserved, boolean arrived, String issue) {}
    public record Reading(String axle, double distance, double speed, double angular) {}
    private RailStop() {}

    public static Reading measure(Train train, RailPlatform platform) {
        var level = train.root().getLevel();
        double distance = Double.POSITIVE_INFINITY, speed = 0, angular = 0;
        var bodies = new HashSet<UUID>();
        String lead = "";
        var velocity = new Vector3d();
        for (var block : train.bogeys().values()) {
            var bogey = (PhysicsBogeyBlockEntity) block;
            var body = NavigationAccess.subAt(level, block.getBlockPos());
            if (body == null || block.isRemoved()) throw RailConsist.fault("offline");
            if (bodies.add(body.getUniqueId())) {
                var handle = RigidBodyHandle.of(body);
                if (!handle.isValid()) throw RailConsist.fault("offline");
                speed = Math.max(speed, handle.getLinearVelocity(velocity).length());
                angular = Math.max(angular, handle.getAngularVelocity(velocity).length());
            }
            for (int end = 0; end < 2; end++) {
                var axle = bogey.getAxle(end == 0);
                if (axle == null || !axle.hasTrack() || axle.getTrackGraph() == null)
                    throw RailConsist.fault("offline");
                double offset = RailPath.offset(axle, platform.track(), platform.direction());
                if (Double.isFinite(offset) && offset < distance) {
                    distance = offset;
                    lead = RailConsist.key(body, block.getBlockPos()) + "/" + end;
                }
            }
        }
        if (bodies.size() != train.cars() || !Double.isFinite(speed) || !Double.isFinite(angular))
            throw RailConsist.fault("offline");
        return new Reading(lead, lead.isEmpty() ? Double.NaN : distance, speed, angular);
    }

    /** Forget an expired visit even when the driver has switched to a free run. */
    public static void observe(Train train) {
        var ref = VISITS.get(train.cab());
        if (ref == null) return;
        var station = ref.station().get();
        if (station == null || station.isRemoved() || !station.berth().owns(train.root().getUniqueId()))
            VISITS.remove(train.cab());
        else if (!station.berth().current(train.root().getLevel().getGameTime())) leave(train);
    }

    public static void leave(Train train) { invalidate(train.cab()); }

    /** An incomplete consist (for example on coupler failure) cannot be rescanned.
     * Revoke only its own previous grant without touching a successor's signal. */
    static void invalidate(BlockEntity cab) {
        var previous = VISITS.remove(cab);
        if (previous == null) return;
        var station = previous.station().get();
        if (station != null && !station.isRemoved() && station.berth().owns(previous.train()))
            station.clearRailVisit();
    }

    private static Result denied(Train train, double distance, String issue) {
        leave(train);
        return new Result(distance, false, false, issue.isEmpty() ? "" : "sablehorizon.rail." + issue);
    }

    public static Result visit(Train train, UUID target, int index) {
        return visit(train,target,index,true);
    }
    static Result visit(Train train, UUID target, int index, boolean permitted) {
        var level = train.root().getLevel();
        long now = level.getGameTime();
        var id = train.root().getUniqueId();
        var row = NavigationData.get(level).stations.get(target);
        if (!CompatibilityGate.simurailAvailable || row == null || row.settings().mode() != TransportMode.RAIL
                || !level.dimension().location().toString().equals(row.dimension()) || row.settings().platform() == null)
            return denied(train, Double.NaN, "mark_missing");
        RailPlatform platform = row.settings().platform();
        Reading read;
        try {
            read = measure(train, platform);
        } catch (IllegalStateException fault) {
            return denied(train, Double.NaN, "offline");
        }
        double distance = read.distance();
        if(!permitted)return denied(train,distance,"");
        if (!Double.isFinite(distance)) return denied(train, distance, "");
        if (!(NavigationAccess.entity(level, row.pos()) instanceof MachineInfoBlockEntity station)
                || !station.identifies(target) || station.transportMode() != TransportMode.RAIL
                || !platform.intact(level) || !platform.equals(station.platform()))
            return denied(train, distance, "mark_missing");
        var berth = station.berth();
        if (berth.occupiedByOther(now, id)
                || RailBlocks.occupied(level, platform.track(), platform.direction(), 2, train))
            return denied(train, distance, "mark_busy");

        var previous = VISITS.get(train.cab());
        if (previous == null || previous.station().get() != station || !previous.train().equals(id)) {
            leave(train);
            VISITS.put(train.cab(), new Visit(id, new WeakReference<>(station)));
        }
        boolean proven = berth.proven();
        boolean arrived = berth.sample(now, id, index, read.axle(), train.signature(), distance, read.speed(), read.angular());
        if (proven != berth.proven()) station.setChanged();
        station.syncRailSignal();
        String issue = !berth.inbound() && distance <= .75 ? "sablehorizon.rail.mark_reenter" : "";
        if (TRACE) SableHorizon.LOG.info("RAIL_PLATFORM tick={} station={} track={} train={} axle={} distance={} speed={} angular={} stable={} issue={} output={}",
                now, target, platform.track(), id, read.axle(), distance, read.speed(), read.angular(), berth.stable(), issue, arrived ? 15 : 0);
        return new Result(distance, true, arrived, issue);
    }
}
