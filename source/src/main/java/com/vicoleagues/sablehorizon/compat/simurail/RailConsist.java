package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCoupler;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.compat.RailConnections;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;

/** Discover connected physical cars from any member, without loading chunks or using train names. */
final class RailConsist {
    private RailConsist() {}
    static IllegalStateException fault(String code) {
        return new IllegalStateException("sablehorizon.rail." + code);
    }

    static String key(ServerSubLevel car, BlockPos pos) {
        return car.getUniqueId() + "/" + pos.subtract(car.getPlot().getCenterBlock()).asLong();
    }

    private static String target(ServerLevel level, BlockPos pos, Map<BlockPos, BlockEntity> members) {
        if (pos == null) return "-";
        if (!members.containsKey(pos)) throw fault("connection");
        var member = NavigationAccess.subAt(level, pos);
        if (member == null) throw fault("connection");
        return key(member, pos);
    }

    /** A physical set is also useful without a cab (detached stock) or before choosing a
     * master after joining two services. Never infer a connection from proximity. */
    record Layout(Map<UUID, ServerSubLevel> bodies, List<BlockEntity> cabs,
                  Map<BlockPos, BlockEntity> bogeys, Map<BlockPos, BlockEntity> hooks,
                  CompoundTag topology) {
        BlockEntity primary() {
            if (cabs.isEmpty()) throw fault("no_cab");
            if (cabs.size()==1) return cabs.getFirst();
            BlockEntity chosen=null;
            for (var cab:cabs) {
                var drive=drive(cab);
                if (!drive.activeGroup()) continue;
                if (chosen!=null) throw fault("choose_cab");
                chosen=cab;
            }
            if(chosen!=null)return chosen;
            // Unbinding every motor leaves a recoverable draft in its cab. A
            // second, empty cab must not silently take over the next gun edit.
            for(var cab:cabs)if(drive(cab).recoverable()){
                if(chosen!=null)throw fault("choose_cab");
                chosen=cab;
            }
            return chosen==null?cabs.getFirst():chosen;
        }
        Train from(BlockEntity cab) {
            if (!cabs.contains(cab)) throw fault("changed");
            var level=(ServerLevel)cab.getLevel();
            var root=NavigationAccess.subAt(level,cab.getBlockPos());
            if(root==null || bodies.get(root.getUniqueId())!=root)throw fault("connection");
            var signature=topology.copy();
            signature.putString("Cab",key(root,cab.getBlockPos()));
            return new Train(root,cab,bodies.size(),bogeys,hooks,signature);
        }
        String revision(){
            var stamp=topology.copy();
            for (var cab:cabs) {
                var level=(ServerLevel)cab.getLevel();
                var root=NavigationAccess.subAt(level,cab.getBlockPos());
                if(root==null)throw fault("connection");
                stamp.putString("Cab/"+key(root,cab.getBlockPos()),drive(cab).revision()+"/"+cab.getBlockState());
            }
            return UUID.nameUUIDFromBytes(stamp.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        }
    }

    static RailDrive drive(BlockEntity cab) {
        if(!(cab instanceof CockpitControl control) || !control.tuning().railway()
                || !(control.tuning().rail() instanceof RailDrive drive))throw fault("many_cabs");
        return drive;
    }
    static Train scan(ServerSubLevel first) {
        var layout=discover(first);
        return layout.from(layout.primary());
    }

    static Layout discover(ServerSubLevel first) {
        var layout=observe(first);
        if(layout.topology().getBoolean("InvalidRod"))throw fault("connection");
        return layout;
    }
    // Radar counts physical coupler groups even if an independent inter-car rod
    // still spans a released coupler. Only validated layouts can drive or edit.
    static Layout observe(ServerSubLevel first) {
        var level = first.getLevel();
        var cars = new LinkedHashMap<UUID,ServerSubLevel>();
        var queue = new ArrayDeque<ServerSubLevel>();
        var bogeys = new LinkedHashMap<BlockPos, BlockEntity>();
        var hooks = new LinkedHashMap<BlockPos, BlockEntity>();
        var cabs = new ArrayList<BlockEntity>();
        queue.add(first);
        int chunks = 0, actors = 0;
        while (!queue.isEmpty()) {
            var car = queue.remove();
            if (car.isRemoved()) throw fault("coupler");
            if (cars.putIfAbsent(car.getUniqueId(),car)!=null) continue;
            if (cars.size() > 32 || !car.logicalPose().scale().equals(new Vector3d(1), 1e-6))
                throw fault("limit");
            for (var holder : car.getPlot().getLoadedChunks()) {
                if (++chunks > 512) throw fault("limit");
                for (var be : holder.getChunk().getBlockEntities().values()) {
                    if (++actors > 4096) throw fault("limit");
                    if (be.isRemoved()) continue;
                    if (be instanceof CockpitControl) {
                        cabs.add(be);
                        if (cabs.size()>32) throw fault("limit");
                    }
                    if (be instanceof PhysicsBogeyBlockEntity) {
                        bogeys.put(be.getBlockPos(), be);
                        if (bogeys.size() > 32) throw fault("limit");
                    }
                    if (!(be instanceof AutomaticCoupler a)) continue;
                    hooks.put(be.getBlockPos(), be);
                    if (hooks.size() > 96) throw fault("limit");
                    if (!a.hasCouplerPartner()) {
                        if (a.hasCouplerJoint() || a.getCouplerPartner() != null) throw fault("coupler");
                        continue;
                    }
                    var pos = a.getCouplerPartner();
                    var mate = pos == null ? null : NavigationAccess.subAt(level, pos);
                    if (mate == null || mate == car || !(NavigationAccess.entity(level, pos) instanceof AutomaticCoupler b)
                            || !b.hasCouplerPartner() || !be.getBlockPos().equals(b.getCouplerPartner())
                            || !(a.hasCouplerJoint() || b.hasCouplerJoint())) throw fault("coupler");
                    queue.add(mate);
                }
            }
        }
        var signature = new CompoundTag();
        if(cabs.size()>1) {
            for(var cab:cabs)drive(cab);
            cabs.sort(Comparator.comparing(b->key(NavigationAccess.subAt(level,b.getBlockPos()),b.getBlockPos())));
        }
        try {
            describe(level,signature,bogeys,hooks);
        } catch(IllegalStateException invalid) {
            if(!"sablehorizon.rail.connection".equals(invalid.getMessage()))throw invalid;
            signature.putBoolean("InvalidRod",true);
        }
        return new Layout(cars,cabs,bogeys,hooks,signature);
    }
    private static void describe(ServerLevel level,CompoundTag signature,Map<BlockPos,BlockEntity> bogeys,
            Map<BlockPos,BlockEntity> hooks) {
        for (var entry : bogeys.entrySet()) {
            var b = (PhysicsBogeyBlockEntity) entry.getValue();
            var links = (RailConnections) b;
            var ship = NavigationAccess.subAt(level, entry.getKey());
            if (ship == null) throw fault("connection");
            signature.putString(key(ship, entry.getKey()), "B/" + b.getFacing().getName() + "/" + b.isUnpowered()
                    + "/" + target(level, links.horizon$getFront(), bogeys)
                    + "/" + target(level, links.horizon$getBack(), bogeys));
        }
        for (var entry : hooks.entrySet()) {
            var hook = (AutomaticCoupler) entry.getValue();
            var ship = NavigationAccess.subAt(level, entry.getKey());
            if (ship == null) throw fault("coupler");
            signature.putString(key(ship, entry.getKey()), "C/" + target(level, hook.getCouplerPartner(), hooks)
                    + "/" + target(level, hook.getConnectedBogeyPos(), bogeys));
        }
    }
}
