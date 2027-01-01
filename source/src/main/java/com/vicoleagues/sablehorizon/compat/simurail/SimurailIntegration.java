package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.api.track.TrackSegment;
import com.crystaelix.simurail.api.track.TrackSegments;
import com.crystaelix.simurail.api.track.TrackTypeOverrides;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCoupler;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.compat.RailConnections;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import it.unimi.dsi.fastutil.objects.ObjectDoublePair;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import org.joml.Vector3dc;

public final class SimurailIntegration implements RailIntegration.Hooks {
    private final Map<ServerLevel, List<Train>> trains = new IdentityHashMap<>();
    private static final class Train {
        final Set<UUID> ids = new HashSet<>();
        final List<PhysicsBogeyBlockEntity> bogeys = new ArrayList<>();
        final Map<PhysicsBogeyBlockEntity, List<BlockPos>> connections = new IdentityHashMap<>();
        final Map<AutomaticCoupler, List<BlockPos>> couplers = new IdentityHashMap<>();
        final Map<TrackGraph, RailRoute> routes = new IdentityHashMap<>();
        String failure;
        long fallbackQueries;
        final Map<UUID, Vector3d> lastPositions = new HashMap<>();
        final Map<UUID, Integer> motionFaults = new HashMap<>();
    }

    @Override public boolean railway(ServerSubLevel body){return RailRadar.member(body);}
    @Override public List<RailIntegration.FleetRow> traffic(ServerLevel level,boolean routes){return RailRadar.snapshot(level,routes);}
    @Override public com.vicoleagues.sablehorizon.navigation.RailPlan planner(net.minecraft.server.level.ServerPlayer player,
            net.minecraft.world.level.block.entity.BlockEntity desk,String selected) {
        return RailPlanner.open(player,desk,selected);
    }
    @Override public RailIntegration.Train train(ServerSubLevel member) { return RailConsist.scan(member); }
    @Override public com.vicoleagues.sablehorizon.compat.RailControl controller() { return new RailDrive(); }
    @Override public void board(net.minecraft.server.level.ServerPlayer player,net.minecraft.world.level.block.entity.BlockEntity desk,net.minecraft.nbt.CompoundTag out) {
        RailDispatch.board(player,desk,out);
    }
    @Override public void order(net.minecraft.server.level.ServerPlayer player,net.minecraft.world.level.block.entity.BlockEntity desk,
                                 int order,String text,int row,net.minecraft.nbt.CompoundTag shown) {
        RailDispatch.order(player,desk,order,text,row,shown);
    }
    public void register() { TrackSegments.addSegmentFinder(this::find, 10000); }

    @Override public boolean platformBlocked(ServerLevel level, BlockPos track, net.minecraft.core.Direction direction) {
        return RailBlocks.occupied(level, track, direction, 2, null);
    }

    @Override public boolean onTrack(ServerSubLevel sub) {
        boolean found=false;
        for (var actor:sub.getPlot().getBlockEntityActors()) if (actor instanceof PhysicsBogeyBlockEntity bogey) {
            for (boolean front:new boolean[]{true,false}) {
                var axle=bogey.getAxle(front);
                if (axle==null || !axle.hasTrack() || axle.getTrackGraph()==null) return false;
            }
            found=true;
        }
        return found;
    }

    @Override public void anchor(Set<ServerSubLevel> group) {
        Train train = new Train();
        ServerLevel level = group.iterator().next().getLevel();
        group.forEach(sub -> train.ids.add(sub.getUniqueId()));
        for (var sub : group) {
            for (var actor : sub.getPlot().getBlockEntityActors()) {
                if (actor instanceof AutomaticCoupler coupler) {
                    List<BlockPos> positions = couplerConnections(coupler);
                    validateTargets(level, train.ids, positions);
                    train.couplers.put(coupler, positions);
                }
                if (actor instanceof PhysicsBogeyBlockEntity bogey) {
                    if (!sub.logicalPose().scale().equals(new Vector3d(1), 1e-6)) throw new IllegalStateException("列车适配暂不支持缩放结构");
                    validateOptions(bogey);
                    List<BlockPos> positions = bogeyConnections(bogey);
                    validateTargets(level, train.ids, positions);
                    train.connections.put(bogey, positions);
                    train.bogeys.add(bogey);
                    if (train.bogeys.size() > 32) throw new IllegalStateException("原型每个接管组最多 32 个转向架");
                    for (boolean front : new boolean[]{true, false}) {
                        TrackGraph graph = bogey.getAxle(front).getTrackGraph();
                        if (graph == null || !bogey.getAxle(front).hasTrack()) throw new IllegalStateException("请先让所有转向架稳定上轨，再接管列车");
                        train.routes.computeIfAbsent(graph, g -> new RailRoute(level, g));
                    }
                }
            }
        }
        if (train.bogeys.isEmpty()) return;
        release(level, train.ids);
        trains.computeIfAbsent(level, ignored -> new ArrayList<>()).add(train);
    }

    private static void validateOptions(PhysicsBogeyBlockEntity bogey) {
        if (!bogey.getOptions().enabled) throw new IllegalStateException("请先启用转向架");
        if (bogey.getOptions().forceLoad) throw new IllegalStateException("请先关闭转向架自身的强加载选项");
        if (bogey.hasNavigator() || bogey.getOptions().getProbeDistance() > 0) {
            throw new IllegalStateException("固定线路原型暂不支持导航器或远距信号探测，请先关闭");
        }
    }

    private static List<BlockPos> bogeyConnections(PhysicsBogeyBlockEntity bogey) {
        RailConnections connections = (RailConnections) bogey;
        return Arrays.asList(connections.horizon$getFront(), connections.horizon$getBack());
    }

    private static List<BlockPos> couplerConnections(AutomaticCoupler coupler) {
        return Arrays.asList(coupler.getCouplerPartner(), coupler.getConnectedBogeyPos());
    }

    private static void validateTargets(ServerLevel level, Set<UUID> ids, List<BlockPos> positions) {
        var container = SubLevelContainer.getContainer(level);
        for (var position : positions) {
            if (position == null) continue;
            // Only inspect Sable's in-memory plot table; never query world blocks here.
            var plot = container.inBounds(position) ? container.getPlot(new net.minecraft.world.level.ChunkPos(position)) : null;
            if (plot == null || !ids.contains(plot.getSubLevel().getUniqueId())) {
                throw new IllegalStateException("车钩和转向架只能连接到本次接管组内的已装配结构");
            }
        }
    }

    private ObjectDoublePair<TrackSegment> find(Level level, SubLevel sub, Vector3dc position, Vector3dc direction,
            Vector3dc vertical, boolean inverted, Set<TrackType> types) {
        if (!(sub instanceof ServerSubLevel serverSub) || !RetentionManager.shouldRetain(serverSub)
                || level.isLoaded(BlockPos.containing(position.x(), position.y(), position.z()))) return null;
        Train train = findTrain(serverSub.getLevel(), sub.getUniqueId());
        if (train == null || train.failure != null) return null;
        TrackSegment best = null;
        double score = Double.POSITIVE_INFINITY;
        for (var route : train.routes.values()) for (var segment : route.nearby(position)) {
            TrackType type = TrackTypeOverrides.getTrackType(segment.material());
            if ((!types.contains(type) && !TrackTypeOverrides.isUniversal(type)) || !segment.inSegmentRange(position, vertical, inverted)) continue;
            double orientation = 1 - Math.abs(direction.dot(segment.delta()) / segment.length());
            if (orientation > 0.7) continue;
            double value = segment.distanceSquared(position) + TrackSegments.ORIENT_SCORE_WEIGHT * orientation;
            if (value < score) { score = value; best = segment; }
        }
        train.fallbackQueries++;
        if (best == null) { train.failure = "NO_KNOWN_TRACK_AT_AXLE"; return null; }
        return ObjectDoublePair.of(best, score);
    }

    @Override public void beforePhysics(ServerLevel level) {
        var active = trains.get(level);
        if (active == null) return;
        for (var train : List.copyOf(active)) {
            String reason = train.failure;
            for (var route : train.routes.values()) {
                String invalid = route.invalidReason();
                if (invalid != null) reason = invalid;
            }
            for (var bogey : train.bogeys) {
                if (bogey.isRemoved()) { reason = "BOGEY_REMOVED"; continue; }
                try { validateOptions(bogey); } catch (IllegalStateException unsupported) { reason = "UNSUPPORTED_BOGEY_OPTIONS"; }
                if (!train.connections.get(bogey).equals(bogeyConnections(bogey))) reason = "TRAIN_CONNECTION_CHANGED";
            }
            for (var coupler : train.couplers.entrySet()) {
                if (!coupler.getValue().equals(couplerConnections(coupler.getKey()))) reason = "TRAIN_CONNECTION_CHANGED";
            }
            for (UUID id : train.ids) {
                var sub = SubLevelContainer.getContainer(level).getSubLevel(id);
                if (!(sub instanceof ServerSubLevel serverSub)) { reason = "TRAIN_MEMBER_MISSING"; continue; }
                Vector3d velocity = RigidBodyHandle.of(serverSub).getLinearVelocity(new Vector3d());
                double speed = velocity.length();
                Vector3d previous = train.lastPositions.put(id, new Vector3d(sub.logicalPose().position()));
                boolean mismatch = !velocity.isFinite() || previous != null && speed > 1
                        && previous.distance(sub.logicalPose().position()) < speed * 0.05 * 0.2;
                int faults = mismatch ? train.motionFaults.getOrDefault(id, 0) + 1 : 0;
                train.motionFaults.put(id, faults);
                if (faults >= 40) reason = "PHYSICS_MOTION_MISMATCH";
                double margin = 16 + speed * 2 + speed * speed / 2;
                for (var route : train.routes.values()) for (var end : route.ends) {
                    Vector3d toEnd = new Vector3d(end).sub(sub.logicalPose().position());
                    if (speed > 0.25 && toEnd.dot(velocity) > 0 && toEnd.length() < margin) reason = "KNOWN_ROUTE_END_AHEAD";
                }
            }
            if (reason != null) RetentionManager.freeze(level, train.ids, reason);
        }
    }

    public long fallbackQueries(ServerLevel level, UUID id) {
        Train train = findTrain(level, id);
        return train == null ? 0 : train.fallbackQueries;
    }

    private Train findTrain(ServerLevel level, UUID id) {
        for (var train : trains.getOrDefault(level, List.of())) if (train.ids.contains(id)) return train;
        return null;
    }
    @Override public void release(ServerLevel level, Set<UUID> ids) {
        var active = trains.get(level);
        if (active == null) return;
        active.removeIf(train -> train.ids.stream().anyMatch(ids::contains));
        if (active.isEmpty()) trains.remove(level);
    }
    @Override public void clear(Object level) { RailBlocks.clear(level); RailDispatch.clear(level); trains.remove(level); }
    @Override public void clearAll() { RailBlocks.clearAll(); RailDispatch.clearAll(); trains.clear(); }
}
