package com.vicoleagues.sablehorizon.crew;

import com.vicoleagues.sablehorizon.SableHorizon;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** A post is taken even while its occupant's chunk or dimension is unloaded. */
final class CrewRoster extends SavedData {
    private static final Factory<CrewRoster> FACTORY = new Factory<>(CrewRoster::new, CrewRoster::load);
    private static GameRules.Key<GameRules.BooleanValue> replenish;
    // Preserve all pre-upgrade individuals. Never add another while any survivor occupies the post.
    private final Set<UUID> captains = new HashSet<>(), officers = new HashSet<>();
    private boolean indexed;
    private LegacyCrew scan;
    private final Set<UUID> removedDuringScan = new HashSet<>();
    private int nextCheck;

    static void register(IEventBus bus) {
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            replenish = GameRules.register("sableHorizonAirportCrew", GameRules.Category.MOBS,
                    GameRules.BooleanValue.create(true));
        }));
        NeoForge.EVENT_BUS.addListener(CrewRoster::started);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CrewRoster::joined);
        NeoForge.EVENT_BUS.addListener(CrewRoster::left);
        NeoForge.EVENT_BUS.addListener(CrewRoster::tick);
    }

    static CrewRoster get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "sablehorizon_crew");
    }

    private static CrewRoster load(CompoundTag tag, HolderLookup.Provider provider) {
        var roster = new CrewRoster();
        roster.indexed = tag.getBoolean("Indexed");
        for (Tag entry : tag.getList("Members", Tag.TAG_COMPOUND)) {
            var member = (CompoundTag) entry;
            if (member.hasUUID("Id")) roster.members(member.getBoolean("Captain")).add(member.getUUID("Id"));
        }
        return roster;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var list = new ListTag();
        for (boolean captain : new boolean[]{true, false}) {
            for (UUID id : members(captain)) {
                var member = new CompoundTag();
                member.putBoolean("Captain", captain);
                member.putUUID("Id", id);
                list.add(member);
            }
        }
        tag.put("Members", list);
        tag.putBoolean("Indexed", indexed);
        return tag;
    }

    private Set<UUID> members(boolean captain) { return captain ? captains : officers; }

    boolean occupied(EntityType<?> type) {
        if (type != Crew.CAPTAIN.get() && type != Crew.FIRST_OFFICER.get()) return false;
        return !indexed || !members(type == Crew.CAPTAIN.get()).isEmpty();
    }

    private static void started(ServerStartedEvent event) {
        var server = event.getServer();
        var roster = get(server);
        if (!roster.indexed) {
            roster.scan = new LegacyCrew(server);
            roster.scanBatch();
        } else roster.report();
    }

    private void scanBatch() {
        if (!scan.step((captain, id) -> {
            if (!removedDuringScan.contains(id)) members(captain).add(id);
        })) return;
        indexed = !scan.failed();
        scan = null;
        removedDuringScan.clear();
        if (!indexed) {
            SableHorizon.LOG.warn("Airport crew spawning suspended until the legacy entity index can be rebuilt on restart.");
            return;
        }
        setDirty();
        report();
    }

    private void report() {
        SableHorizon.LOG.info("Airport crew loaded: captains={}, first officers={}", captains.size(), officers.size());
    }

    private static void joined(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof CrewAnimal crew)) return;
        var roster = get(level.getServer());
        if (!event.loadedFromDisk() && roster.occupied(crew.getType())) {
            event.setCanceled(true);
            return;
        }
        if (roster.members(crew.isCaptain()).add(crew.getUUID())) roster.setDirty();
        if (crew.dutyHome() == null) crew.assignHome(crew.blockPosition());
    }

    private static void left(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof CrewAnimal crew)) return;
        var reason = crew.getRemovalReason();
        if (reason == null || !reason.shouldDestroy()) return;
        var roster = get(level.getServer());
        if (roster.scan != null) roster.removedDuringScan.add(crew.getUUID());
        if (roster.members(crew.isCaptain()).remove(crew.getUUID())) {
            roster.setDirty();
            roster.nextCheck = level.getServer().getTickCount() + 100;
        }
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var roster = get(server);
        if (roster.scan != null) roster.scanBatch();
        int now = server.getTickCount();
        if (now < 100 || now % 20 != 0 || server.getPlayerCount() == 0) return;
        if (!roster.indexed || now < roster.nextCheck || (!roster.captains.isEmpty() && !roster.officers.isEmpty())
                || !server.getGameRules().getBoolean(replenish)) return;
        roster.nextCheck = now + 100;
        AirportCrewSpawn.fillVacancies(server, roster.captains.isEmpty(), roster.officers.isEmpty());
    }
}
