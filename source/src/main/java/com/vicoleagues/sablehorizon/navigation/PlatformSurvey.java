package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-owned marker draft. Only a validated station menu can commit it.
 * The schedule used as a surveying tool remains completely untouched. */
public final class PlatformSurvey {
    private static final Map<ServerPlayer, PlatformSurvey> ACTIVE = new WeakHashMap<>();
    private final WeakReference<MachineInfoBlockEntity> block;
    private final NavigationData.Station station;
    private final int revision;
    private final long expires;
    private RailPlatform draft;

    private PlatformSurvey(MachineInfoBlockEntity info, NavigationData.Station station, long now) {
        this.block = new WeakReference<>(info);
        this.station = station;
        this.revision = info.platformRevision();
        this.expires = now + 12000;
    }
    private static void preview(ServerPlayer player, BlockPos station, RailPlatform platform, boolean saved) {
        var tag = new CompoundTag();
        tag.putBoolean("PlatformSurvey", true);
        if (station != null) tag.putLong("Station", station.asLong());
        if (platform != null) tag.put(RailPlatform.KEY, platform.save());
        tag.putBoolean("Saved", saved);
        PacketDistributor.sendToPlayer(player, new NavigationNetwork.SurveyPreview(tag));
    }
    public static boolean cancel(ServerPlayer player) {
        if (ACTIVE.remove(player) == null) return false;
        preview(player, null, null, false);
        return true;
    }
    private static PlatformSurvey current(ServerPlayer player) {
        var survey = ACTIVE.get(player);
        if (survey == null) return null;
        var world = player.serverLevel();
        var info = survey.block.get();
        if (info == null || info.isRemoved() || info.getLevel() != world || survey.expires < world.getGameTime()
                || !info.identifies(survey.station.id()) || info.platformRevision() != survey.revision
                || info.transportMode() != TransportMode.RAIL || NavigationAccess.entity(world, survey.station.pos()) != info
                || !CompatibilityGate.simurailAvailable) {
            cancel(player);
            return null;
        }
        return survey;
    }
    static boolean marking(ServerPlayer player) { return current(player) != null; }

    static void checkStop(ServerPlayer player, NavigationData.Station station) {
        if (marking(player)) throw new IllegalStateException("sablehorizon.rail.mark_hint");
        if (station.settings().mode() != TransportMode.RAIL) return;
        if (!CompatibilityGate.simurailAvailable) throw new IllegalStateException("sablehorizon.mode.missing");
        if (station.settings().platform() == null) throw new IllegalStateException("sablehorizon.rail.mark_missing");
    }

    public static void describe(ServerPlayer player, MachineInfoBlockEntity info, CompoundTag tag) {
        tag.putInt("PlatformRevision", info.platformRevision());
        var survey = current(player);
        if (survey != null && survey.block.get() == info) {
            tag.putBoolean("Marking", true);
            if (survey.draft != null) tag.put("PlatformDraft", survey.draft.save());
        }
        if (info.berth().current(player.serverLevel().getGameTime())) {
            tag.putBoolean("Reserved", true);
            tag.putInt("Stable", info.berth().stable());
        }
        tag.putBoolean("RailSignal", info.railSignal());
    }
    private static boolean mayMark(ServerPlayer player, BlockPos pos) {
        return !player.isSpectator() && player.isAlive() && player.getAbilities().mayBuild
                && NavigationAccess.inReach(player, player.serverLevel(), pos)
                && player.serverLevel().mayInteract(player, pos) && player.serverLevel().getWorldBorder().isWithinBounds(pos);
    }
    /** Returns true throughout the session, even when a mark is already present. */
    public static boolean mark(ServerPlayer player, BlockPos pos) {
        if (!ACTIVE.containsKey(player)) return false;
        var survey = current(player);
        if (survey == null) throw new IllegalStateException("sablehorizon.rail.mark_stale");
        var world = player.serverLevel();
        if (!mayMark(player, pos) || NavigationAccess.subAt(world, pos) != null || survey.station.pos().distSqr(pos) > 4096)
            throw new IllegalStateException("sablehorizon.rail.mark_track");
        var axis = RailPlatform.axis(world, pos);
        if (axis == null) throw new IllegalArgumentException("sablehorizon.rail.mark_track");
        var look = player.getLookAngle();
        Direction facing = Direction.fromAxisAndDirection(axis,
                (axis == Direction.Axis.X ? look.x : look.z) < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
        if (player.isShiftKeyDown() && survey.draft != null && survey.draft.track().equals(pos))
            facing = survey.draft.direction().getOpposite();
        var original = survey.station.settings().platform();
        var draft = new RailPlatform(pos, facing, original == null ? 8 : original.limit());
        if (!draft.intact(world)) throw new IllegalArgumentException("sablehorizon.rail.mark_track");
        survey.draft = draft;
        preview(player, survey.station.pos(), draft, false);
        player.displayClientMessage(Component.translatable("sablehorizon.rail.mark_return", survey.station.name(),
                Component.translatable("sablehorizon.direction." + facing.getName())), false);
        return true;
    }

    static String action(ServerPlayer player, MachineInfoBlockEntity info, int action, String id, int limit, int revision) {
        var station = info.station();
        if (!CompatibilityGate.simurailAvailable || !mayMark(player, station.pos())
                || !station.id().toString().equals(id) || revision != info.platformRevision()
                || station.settings().mode() != TransportMode.RAIL)
            throw new IllegalStateException("sablehorizon.rail.mark_stale");
        var active = current(player);
        if (action == NavigationMenu.PLATFORM_MARK) {
            ModeRules.checkStation(NavigationData.get(player.serverLevel()), station.id());
            com.vicoleagues.sablehorizon.airport.RunwaySurvey.cancel(player);
            ACTIVE.put(player, new PlatformSurvey(info, station, player.serverLevel().getGameTime()));
            preview(player, station.pos(), null, false);
            player.displayClientMessage(Component.translatable("sablehorizon.rail.mark_hint"), false);
            player.closeContainer();
            return "";
        }
        if (active != null && active.block.get() != info)
            throw new IllegalStateException("sablehorizon.rail.mark_stale");
        if (action == NavigationMenu.PLATFORM_CANCEL) {
            cancel(player);
            return "sablehorizon.rail.mark_cancelled";
        }
        var mark = active == null ? info.platform() : active.draft;
        if (mark == null) throw new IllegalStateException("sablehorizon.rail.mark_missing");
        if (!mark.intact(player.serverLevel()) || !player.serverLevel().mayInteract(player, mark.track()))
            throw new IllegalStateException("sablehorizon.rail.mark_track");
        if (action == NavigationMenu.PLATFORM_FLIP) {
            var reversed = new RailPlatform(mark.track(), mark.direction().getOpposite(), limit);
            if (active == null) {
                com.vicoleagues.sablehorizon.airport.RunwaySurvey.cancel(player);
                active = new PlatformSurvey(info, station, player.serverLevel().getGameTime());
                ACTIVE.put(player, active);
            }
            active.draft = reversed;
            preview(player, station.pos(), active.draft, false);
            return "sablehorizon.rail.mark_flipped";
        }
        if (action != NavigationMenu.PLATFORM_SAVE) throw new IllegalArgumentException("sablehorizon.rail.mark_stale");
        var saved = new RailPlatform(mark.track(), mark.direction(), limit);
        if(info.platform()!=null)saved=saved.grouping(info.platform().group(),info.platform().length());
        info.configurePlatform(saved);
        ACTIVE.remove(player);
        preview(player, station.pos(), saved, true);
        return "sablehorizon.rail.mark_saved";
    }
}
