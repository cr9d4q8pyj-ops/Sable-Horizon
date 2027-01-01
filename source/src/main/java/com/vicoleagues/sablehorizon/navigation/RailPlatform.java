package com.vicoleagues.sablehorizon.navigation;

import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/** The stopping point is the centre of a level, cardinal rail tile, not the station block.
 * UUID and dimension belong to NavigationData.Station. No Simurail classes in saved data. */
public record RailPlatform(BlockPos track, Direction direction, int limit, String group, int length) {
    public RailPlatform(BlockPos track,Direction direction,int limit) {
        this(track,direction,limit,"",256);
    }
    public RailPlatform grouping(String group,int length) {
        return new RailPlatform(track,direction,limit,group,length);
    }
    public static final int MAX_LIMIT = 40;
    public static final String KEY = "RailPlatform";

    public RailPlatform {
        if (track == null || direction == null || !direction.getAxis().isHorizontal())
            throw new IllegalArgumentException("sablehorizon.rail.mark_track");
        if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("sablehorizon.rail.mark_limit_error");
        if(group==null || group.length()>16 || !group.strip().equals(group) || length<1 || length>256
                || group.chars().anyMatch(c -> Character.isISOControl(c) || c=='§' || c==','))
            throw new IllegalArgumentException("sablehorizon.rail.group_invalid");
        track = track.immutable();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("Track", track.asLong());
        tag.putString("Facing", direction.getName());
        tag.putInt("Limit", limit);
        if(!group.isEmpty())tag.putString("Group",group);
        if(length!=256)tag.putInt("Length",length);
        return tag;
    }

    public static RailPlatform load(CompoundTag tag) {
        if (!tag.contains("Track", Tag.TAG_LONG)) throw new IllegalArgumentException("sablehorizon.rail.mark_track");
        return new RailPlatform(BlockPos.of(tag.getLong("Track")), Direction.byName(tag.getString("Facing")), tag.getInt("Limit"),
                tag.getString("Group"),tag.contains("Length")?tag.getInt("Length"):256);
    }

    public static Direction.Axis axis(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var state = chunk.getBlockState(pos);
        if (!(state.getBlock() instanceof TrackBlock) || state.getValue(TrackBlock.HAS_BE)) return null;
        var shape = state.getValue(TrackBlock.SHAPE);
        return shape == TrackShape.XO ? Direction.Axis.X : shape == TrackShape.ZO ? Direction.Axis.Z : null;
    }

    public boolean intact(ServerLevel level) {
        for (int delta = -1; delta <= 1; delta++)
            if (axis(level, track.relative(direction, delta)) != direction.getAxis()) return false;
        return true;
    }

    public boolean overlaps(RailPlatform other) {
        return track.equals(other.track) || direction.getAxis() == other.direction.getAxis()
                && (track.relative(direction).equals(other.track) || track.relative(direction.getOpposite()).equals(other.track));
    }

    /** The platform side is implicit in the placement, not inferred from a cab orientation. */
    public String side(BlockPos station) {
        int offset = direction.getStepX() * (station.getZ() - track.getZ())
                - direction.getStepZ() * (station.getX() - track.getX());
        return offset < 0 ? "left" : offset > 0 ? "right" : "center";
    }
}
