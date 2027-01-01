package com.vicoleagues.sablehorizon.server;

import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.joml.Vector3d;

/** Server-thread only. No loading tickets, clocks, entity ticks or second physics loop. */
public final class RetentionManager {
    public static final int LIMIT = 10;
    private static final Map<ServerLevel, State> STATES = new IdentityHashMap<>();
    private RetentionManager() {}

    public static final class Entry {
        public final UUID id;
        public long ticks;
        public long unloadedTicks;
        public String frozenReason;
        public Set<UUID> group;
        public final UUID bindingRoot;
        public final Vector3d firstPosition;
        public final Vector3d position;
        public Entry(ServerSubLevel sub, UUID bindingRoot) {
            this.bindingRoot = bindingRoot;
            id = sub.getUniqueId();
            firstPosition = new Vector3d(sub.logicalPose().position());
            position = new Vector3d(firstPosition);
            group = Set.of(id);
        }
    }

    private static final class State {
        final Map<UUID, Entry> entries = new HashMap<>();
        long skippedTerrainSections;
    }

    public static Collection<Entry> entries(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? java.util.List.of() : java.util.List.copyOf(state.entries.values());
    }

    public static int anchor(ServerSubLevel sub) {
        ServerLevel level = sub.getLevel();
        checkThread(level);
        if (!CompatibilityGate.available) throw new IllegalStateException(CompatibilityGate.reason);
        // Refresh every connected car before the loading traversal queries its
        // bounds. A newly assembled second car can still report a zero box.
        Set<ServerSubLevel> group = new HashSet<>();
        SubLevelHelper.getConnectedChain(sub).forEach(s -> {
            if (s instanceof ServerSubLevel serverSub) group.add(serverSub);
        });
        group.add(sub);
        for (ServerSubLevel member : group) {
            member.updateBoundingBox();
            member.forceUpdateGlobalBounds();
        }
        group.addAll(SubLevelHelper.getLoadingDependencyChain(sub));
        var navigation = NavigationData.get(level);
        var roots = group.stream().map(ServerSubLevel::getUniqueId).filter(id -> navigation.eligible(level,id)).toList();
        if (roots.isEmpty()) throw new IllegalStateException("只有绑定有效导航时刻表的结构才能离线驻留");
        if (roots.size() > 1) throw new IllegalStateException("同一关联组不能有多个导航绑定");
        UUID bindingRoot = roots.getFirst();
        var container = SubLevelContainer.getContainer(level);
        Collection<ServerSubLevel> forced = container.collectForceLoadedSubLevels();
        for (ServerSubLevel member : group) {
            if (member.isRemoved()) throw new IllegalStateException("结构已销毁或卸载");
            if (forced.contains(member)) throw new IllegalStateException("结构已有 Sable 强加载票据，请先取消后再测试");
        }
        for (ServerSubLevel member : group) {
            for (var actor : member.getPlot().getBlockEntityActors()) {
                if (actor.getClass().getName().startsWith("com.crystaelix.simurail.") && !CompatibilityGate.simurailAvailable) {
                    throw new IllegalStateException("模拟铁道适配不可用：" + CompatibilityGate.simurailReason);
                }
            }
        }
        State state = STATES.computeIfAbsent(level, ignored -> new State());
        Set<UUID> ids = new HashSet<>();
        group.forEach(s -> ids.add(s.getUniqueId()));
        for (UUID id : ids) {
            Entry existing = state.entries.get(id);
            if (existing != null && (existing.frozenReason != null || !existing.group.equals(ids))) {
                throw new IllegalStateException("请先解除原接管组；冻结结构还需由 Sable 重新加载后再接管");
            }
        }
        long additions = group.stream().filter(s -> !state.entries.containsKey(s.getUniqueId())).count();
        if (state.entries.size() + additions > LIMIT) throw new IllegalStateException("原型最多保留 10 个 SubLevel（含关联结构）");
        RailIntegration.hooks.anchor(group);
        for (ServerSubLevel member : group) state.entries.computeIfAbsent(member.getUniqueId(), ignored -> new Entry(member,bindingRoot));
        group.forEach(s -> state.entries.get(s.getUniqueId()).group = Set.copyOf(ids));
        return group.size();
    }

    public static int unanchor(ServerLevel level, UUID id) {
        checkThread(level);
        State state = STATES.get(level);
        NavigationData.get(level).removeBinding(id);
        if (state == null) return 0;
        Set<UUID> ids = new HashSet<>();
        ids.add(id);
        Entry entry = state.entries.get(id);
        if (entry != null) NavigationData.get(level).removeBinding(entry.bindingRoot);
        if (entry != null) ids.addAll(entry.group);
        var sub = SubLevelContainer.getContainer(level).getSubLevel(id);
        if (sub instanceof ServerSubLevel serverSub) {
            SubLevelHelper.getLoadingDependencyChain(serverSub).forEach(s -> ids.add(s.getUniqueId()));
        }
        int before = state.entries.size();
        RailIntegration.hooks.release(level, ids);
        ids.forEach(state.entries::remove);
        if (state.entries.isEmpty()) STATES.remove(level);
        return before - state.entries.size();
    }

    public static boolean hasRetainedEntries(ServerLevel level) {
        return STATES.containsKey(level);
    }
    public static void recalled(ServerLevel level,Collection<ServerSubLevel> group){
        var state=STATES.get(level);if(state==null)return;
        for(var sub:group){var entry=state.entries.get(sub.getUniqueId());if(entry!=null){entry.frozenReason=null;entry.position.set(sub.logicalPose().position());}}
    }

    public static boolean shouldRetain(ServerSubLevel sub) {
        if (!CompatibilityGate.available || sub == null || sub.isRemoved()) return false;
        State state = STATES.get(sub.getLevel());
        Entry entry = state == null ? null : state.entries.get(sub.getUniqueId());
        if(entry==null || entry.frozenReason!=null)return false;
        var data=NavigationData.get(sub.getLevel());
        var binding=data.bindings.get(entry.bindingRoot);
        if(binding!=null && binding.airline!=null && !binding.airline.flyOffline(binding))return false;
        return data.eligible(sub.getLevel(),entry.bindingRoot);
    }

    /** Save/unload an entire registered group using Sable's native holding storage. */
    public static void freeze(ServerLevel level, Set<UUID> ids, String reason) {
        checkThread(level);
        State state = STATES.get(level);
        if (state == null) return;
        RailIntegration.hooks.release(level, ids);
        var container = SubLevelContainer.getContainer(level);
        for (UUID id : ids) {
            var sub = container.getSubLevel(id);
            if (sub instanceof ServerSubLevel serverSub) {
                var position = sub.logicalPose().position();
                container.getHoldingChunkMap().moveToUnloaded(serverSub,
                        new ChunkPos(BlockPos.containing(position.x, position.y, position.z)));
            }
        }
        for (UUID id : ids) {
            Entry entry = state.entries.get(id);
            if (entry != null) entry.frozenReason = reason;
        }
        Map<UUID, Vector3d> positions = new HashMap<>();
        for (UUID id : ids) {
            Entry entry = state.entries.get(id);
            if (entry != null) positions.put(id, new Vector3d(entry.position));
        }
        SableHorizon.LOG.warn("Frozen retained group {}: {}; last positions={}", ids, reason, positions);
    }

    public static void recordMissingTerrain(ServerLevel level) {
        State state = STATES.get(level);
        if (state != null) state.skippedTerrainSections++;
    }

    public static long skippedTerrainSections(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? 0 : state.skippedTerrainSections;
    }

    public static void sample(ServerLevel level) {
        State state = STATES.get(level);
        if (state == null || !level.tickRateManager().runsNormally()) return;
        var container = SubLevelContainer.getContainer(level);
        var released = new HashSet<UUID>();
        state.entries.values().removeIf(entry -> {
            if (!NavigationData.get(level).eligible(level,entry.bindingRoot)) { released.add(entry.id); return true; }
            if (entry.frozenReason != null) return false;
            var sub = container.getSubLevel(entry.id);
            if (!(sub instanceof ServerSubLevel serverSub) || sub.isRemoved()) return true;
            entry.ticks++;
            entry.position.set(sub.logicalPose().position());
            ChunkPos pos = new ChunkPos(BlockPos.containing(entry.position.x, entry.position.y, entry.position.z));
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null) entry.unloadedTicks++;
            // Dynamic coupling/splitting is intentionally outside this first prototype.
            return false;
        });
        if (!released.isEmpty()) RailIntegration.hooks.release(level,released);
        if (state.entries.isEmpty()) STATES.remove(level);
    }

    private static void checkThread(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("必须在服务器线程执行");
    }

    public static void clear(Object level) { STATES.remove(level); RailIntegration.hooks.clear(level); }
    public static void clearAll() { STATES.clear(); RailIntegration.hooks.clearAll(); }
}
