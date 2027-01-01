package com.vicoleagues.sablehorizon.compat.simurail;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** An order covers the physical track between two marks. Stable positions survive a
 * graph split or reload; the order must never migrate silently to a new detour. */
final class RailSections extends SavedData {
    private static final Factory<RailSections> FACTORY = new Factory<>(RailSections::new, RailSections::load);
    private static final int MAX_ORDERS = 64;
    static final int OPEN = Integer.MAX_VALUE;
    static final int MAX_ORDER = com.vicoleagues.sablehorizon.navigation.RailProfile.MAX/10;
    private record Key(long from, long to) {}
    private record Order(int speed, long[] cells) {}
    record Restriction(double closedAt, int speed) {
        static final Restriction FREE = new Restriction(Double.POSITIVE_INFINITY, OPEN);
    }

    private final Map<Key,Order> orders = new HashMap<>();
    private final Long2IntOpenHashMap limits = new Long2IntOpenHashMap();

    static RailSections get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "sablehorizon_rail_sections");
    }

    private static RailSections load(CompoundTag tag, HolderLookup.Provider provider) {
        var rules = new RailSections();
        for (var element : tag.getList("Orders", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) element;
            var cells = entry.getLongArray("Cells");
            int speed = entry.getInt("Speed");
            if (cells.length == 0 || cells.length > 32768 || rules.orders.size() >= MAX_ORDERS
                    || speed < 0 || speed > MAX_ORDER || !entry.contains("From",Tag.TAG_LONG)
                    || !entry.contains("To",Tag.TAG_LONG)) throw fault("section_busy");
            var key = new Key(entry.getLong("From"), entry.getLong("To"));
            rules.orders.put(key, new Order(speed,cells));
        }
        rules.index();
        return rules;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var list = new ListTag();
        orders.forEach((key, order) -> {
            var entry = new CompoundTag();
            entry.putLong("From",key.from);
            entry.putLong("To",key.to);
            entry.putInt("Speed",order.speed);
            entry.putLongArray("Cells",order.cells);
            list.add(entry);
        });
        tag.put("Orders",list);
        return tag;
    }

    private void index() {
        limits.clear();
        limits.defaultReturnValue(OPEN);
        for (var order : orders.values())
            for (long cell : order.cells) limits.put(cell,Math.min(order.speed,limits.get(cell)));
    }

    int speed(RailPlatform from, RailPlatform to) {
        if (from == null || to == null) return -1;
        var order = orders.get(new Key(from.track().asLong(), to.track().asLong()));
        return order == null ? -1 : order.speed;
    }

    void release(RailPlatform endpoint) {
        if (endpoint == null) throw fault("mark_missing");
        long mark = endpoint.track().asLong();
        if (orders.keySet().removeIf(k -> k.from == mark || k.to == mark)) {
            index();
            setDirty();
        }
    }

    // Look up directed connectors from the graph itself. Avoid walking unloaded
    // chunks or accepting an arbitrary track running one block alongside the mark.
    static RailPath.Start origin(ServerLevel level, RailPlatform from) {
        RailPath.Start found = null;
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var node : graph.getNodes()) {
                if (node.dimension != level.dimension()) continue;
                var p = node.getLocation();
                if (Math.floor(p.y) != from.track().getY()) continue;
                if (from.direction().getStepX() == 0 && Math.floor(p.x) != from.track().getX()
                        || from.direction().getStepZ() == 0 && Math.floor(p.z) != from.track().getZ()) continue;
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    double at = RailPath.marker(edge,from.track(),from.direction());
                    if (!Double.isFinite(at) || at >= edge.getLength() - 1e-5) continue;
                    if (found != null) throw fault("path");
                    found = new RailPath.Start(graph,edge,Math.max(at,0));
                }
            }
        }
        if (found == null) throw fault("path");
        return found;
    }

    void change(ServerLevel level, RailPlatform from, RailPlatform to, int speed, long now) {
        if (from == null || to == null || from.track().equals(to.track()) || speed < -1 || speed > MAX_ORDER)
            throw fault("input");
        var key = new Key(from.track().asLong(),to.track().asLong());
        if (speed == -1) {
            // Releasing an old order must also work if the line is out of service.
            if (orders.remove(key) == null) return;
        } else {
            if (now != level.getGameTime() || !from.intact(level) || !to.intact(level)) throw fault("signal_unknown");
            if (orders.size() >= MAX_ORDERS && !orders.containsKey(key)) throw fault("path_limit");
            var start = origin(level, from);
            var route = RailPath.find(start,to.track(),to.direction(),Map.of(),null,0);
            if (!(route.distance() > 1 && route.distance() <= 8192)) throw fault("path");
            var clearance = speed == 0 ? new RailBlocks.Clearance(level,from,now) : null;
            var cells = new LongOpenHashSet();
            double offset = -start.position();
            for (var edge : route.edges()) {
                double length = edge.getLength();
                double end = Math.min(length,route.distance()-offset);
                double begin = Math.max(0,-offset);
                if (clearance != null) clearance.edge(edge, begin, end);
                for (double s = begin; s <= end; s = Math.min(s+.4,end)) {
                    var pos = edge.getPosition(start.graph(),s / length);
                    var cell = BlockPos.containing(pos);
                    if (level.getChunkSource().getChunkNow(cell.getX() >> 4, cell.getZ() >> 4) == null)
                        throw fault("signal_unknown");
                    if (clearance != null) clearance.point(level,edge,s,pos);
                    if (!cell.equals(from.track()) && !cell.equals(to.track())) cells.add(cell.asLong());
                    if (s >= end) break;
                }
                offset += length;
            }
            if (cells.isEmpty() || cells.size() > 32768) throw fault("path");
            orders.put(key, new Order(speed,cells.toLongArray()));
        }
        index();
        setDirty();
    }

    Restriction ahead(com.vicoleagues.sablehorizon.compat.RailIntegration.Train train,
                      RailPath.Start start,List<TrackEdge> route,double until,double velocity) {
        if (orders.isEmpty()) return Restriction.FREE;
        int speed = OPEN;
        // Do not accelerate the locomotive out of a restriction with the rear car still in it.
        for(var be:train.bogeys().values()) {
            var wheel=(com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity)be;
            for(int i=0;i<2;i++) {
                var axle=wheel.getAxle(i==0);
                if(axle==null || !axle.hasTrack() || axle.getTrackGraph()==null)continue;
                var p=axle.getTrackPoint().getPosition(axle.getTrackGraph());
                int n=limits.get(BlockPos.containing(p).asLong());
                if(n>0)speed=Math.min(speed,n);
            }
        }
        double offset = -start.position();
        for (var edge : route) {
            double length = edge.getLength();
            if (!(length > 0) || !Double.isFinite(length) || edge.isInterDimensional()) break;
            double end = Math.min(length,until-offset);
            for (double s = Math.max(0,-offset); s <= end; s = Math.min(s+.4,end)) {
                var cell = BlockPos.containing(edge.getPosition(start.graph(),s / length));
                int here = limits.get(cell.asLong());
                if (here == 0) return new Restriction(Math.max(0,offset+s),speed);
                // At high speed, taper the approach in advance of the first restricted cell.
                if(here<speed && (offset+s<=14 || velocity>6))
                    speed=Math.min(speed,(int)Math.floor(RailBraking.approach(here,offset+s-14,1.05)));
                if (s >= end) break;
            }
            offset += length;
            if (offset >= until) break;
        }
        return new Restriction(Double.POSITIVE_INFINITY,speed);
    }
}
