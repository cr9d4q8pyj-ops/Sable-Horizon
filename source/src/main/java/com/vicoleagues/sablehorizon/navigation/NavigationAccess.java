package com.vicoleagues.sablehorizon.navigation;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Vector3d;

/** Lookups against loaded world/Plot tables only. */
public final class NavigationAccess {
    private NavigationAccess() {}
    public static ServerSubLevel subAt(ServerLevel level, BlockPos pos) {
        var container=SubLevelContainer.getContainer(level);
        if(!container.inBounds(pos))return null;
        var plot=container.getPlot(new ChunkPos(pos));
        return plot!=null&&plot.getSubLevel() instanceof ServerSubLevel sub?sub:null;
    }
    public static BlockEntity entity(ServerLevel level, BlockPos pos) {
        var container=SubLevelContainer.getContainer(level);LevelChunk chunk;
        if(container.inBounds(pos)) {
            var holder=container.getChunkHolder(new ChunkPos(pos));chunk=holder==null?null:holder.getChunk();
        } else chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?null:chunk.getBlockEntity(pos);
    }
    public static boolean inReach(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if(player.serverLevel()!=level)return false;
        var sub=subAt(level,pos);var target=new Vector3d(pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5);
        if(sub!=null)sub.logicalPose().transformPosition(target);
        return player.distanceToSqr(target.x,target.y,target.z)<=64;
    }
}
