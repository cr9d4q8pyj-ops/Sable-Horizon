package com.vicoleagues.sablehorizon.compat;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/** No optional mod types in this facade or in its method signatures. */
public final class RailIntegration {
    public interface Hooks {
        default void anchor(Set<ServerSubLevel> group) {}
        default void release(ServerLevel level, Set<UUID> ids) {}
        default void beforePhysics(ServerLevel level) {}
        default void clear(Object level) {}
        default void clearAll() {}
    }
    public static Hooks hooks = new Hooks() {};
    private RailIntegration() {}
}
