package com.vicoleagues.sablehorizon.compat;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/** No optional mod types in this facade or in its method signatures. */
public final class RailIntegration {
    /** All positions are loaded plot coordinates. The signature contains only stable local addresses. */
    public record Train(ServerSubLevel root, BlockEntity cab, int cars, Map<BlockPos, BlockEntity> bogeys,
                        Map<BlockPos, BlockEntity> couplers, CompoundTag signature) {}
    public record FleetRow(UUID root,Set<UUID> members,CompoundTag report) {}
    public interface Hooks {
        default boolean railway(ServerSubLevel body){return false;}
        default java.util.List<FleetRow> traffic(ServerLevel level,boolean routes){return java.util.List.of();}

        default com.vicoleagues.sablehorizon.navigation.RailPlan planner(net.minecraft.server.level.ServerPlayer player,
                BlockEntity desk,String selected) {
            throw new IllegalStateException("sablehorizon.mode.missing");
        }
        default Train train(ServerSubLevel member) { return null; }
        default RailControl controller() { return new RailControl(); }
        default void board(net.minecraft.server.level.ServerPlayer player, BlockEntity desk, CompoundTag out) {}
        default void order(net.minecraft.server.level.ServerPlayer player, BlockEntity desk, int order,
                           String text, int row, CompoundTag shown) {
            throw new IllegalStateException("sablehorizon.mode.missing");
        }
        default boolean platformBlocked(ServerLevel level, BlockPos track, net.minecraft.core.Direction direction) { return true; }
        default boolean onTrack(ServerSubLevel sub) { return false; }
        default void anchor(Set<ServerSubLevel> group) {}
        default void release(ServerLevel level, Set<UUID> ids) {}
        default void beforePhysics(ServerLevel level) {}
        default void clear(Object level) {}
        default void clearAll() {}
    }
    public static Hooks hooks = new Hooks() {};
    private RailIntegration() {}
}
