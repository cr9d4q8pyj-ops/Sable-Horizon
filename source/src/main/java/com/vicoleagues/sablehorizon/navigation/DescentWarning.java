package com.vicoleagues.sablehorizon.navigation;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** Five vertical samples of static terrain. Advisory only. Never load a chunk to probe it. */
public final class DescentWarning {
    private DescentWarning() {}
    public enum State { NONE, UNKNOWN, NEAR }

    public static State sample(ServerLevel level, BoundingBox3dc box, double vy, double acceleration) {
        if (vy > -1) return State.NONE;
        if (!Double.isFinite(vy) || !(acceleration > 0)) return State.UNKNOWN;
        double range = 2 + .5 * -vy + vy * vy / (2 * Math.min(5, acceleration));
        int bottom = Mth.floor(box.minY());
        int depth = Math.min(48, Mth.ceil(range));
        boolean unknown = range > depth;
        var pos = new BlockPos.MutableBlockPos();
        for (int i=0; i<5; i++) {
            double u = i==4 ? .5 : (i&1)==0 ? .1 : .9;
            double v = i==4 ? .5 : (i&2)==0 ? .1 : .9;
            int x = Mth.floor(Mth.lerp(u, box.minX(), box.maxX()));
            int z = Mth.floor(Mth.lerp(v, box.minZ(), box.maxZ()));
            var chunk = level.getChunkSource().getChunkNow(x>>4, z>>4);
            if (chunk == null) {
                unknown = true;
                continue;
            }
            for (int y=bottom; y>=bottom-depth; y--) {
                if (!chunk.getBlockState(pos.set(x,y,z)).isAir()) return State.NEAR;
            }
        }
        return unknown ? State.UNKNOWN : State.NONE;
    }
}
