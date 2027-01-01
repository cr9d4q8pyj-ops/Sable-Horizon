package com.vicoleagues.sablehorizon.compat;

import com.vicoleagues.sablehorizon.cockpit.CockpitTelemetry;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Per-cockpit rail state. Even a server without Simurail must round-trip the saved selection. */
public class RailControl {
    protected CockpitTelemetry gauges = new CockpitTelemetry("RAIL_MISSING", 0, 0, 0, 0, false);
    public final CockpitTelemetry telemetry() { return gauges; }
    protected CompoundTag group = new CompoundTag();
    // Uncoupling the final drive axle must not erase hours of route recording.
    // Keep a dormant timetable outside the bound group. It cannot command a train.
    protected CompoundTag dormant=new CompoundTag();
    public final boolean bound() { return !group.isEmpty(); }
    public final void load(CompoundTag tag) { reset(); group = tag.getCompound("HorizonRail").copy();
        dormant=tag.getCompound("HorizonRailDraft").copy();restored(); }
    protected void restored() {}
    public final void save(CompoundTag tag) { if (bound()) tag.put("HorizonRail", group.copy());
        else if(!dormant.isEmpty())tag.put("HorizonRailDraft",dormant.copy()); }
    public final boolean editable(ServerPlayer player) {
        var state=bound()?group:dormant;
        return state.isEmpty() || player.hasPermissions(2)
                || state.hasUUID("Owner") && player.getUUID().equals(state.getUUID("Owner"));
    }
    public final String serviceName(String fallback){
        String name=group.getString("ServiceName");
        return name.isBlank() || name.length()>48?fallback:name;
    }
    public final void renamed(){group.remove("ServiceName");}
    public boolean selected(BlockEntity bogey) { return false; }
    public int apply(ServerPlayer player, RailIntegration.Train train, Set<BlockPos> positions, boolean replace) {
        throw new IllegalStateException("sablehorizon.mode.missing");
    }
    public void drive(ServerPlayer player, BlockEntity cab, int notch) {
        throw new IllegalStateException("sablehorizon.mode.missing");
    }
    public void drive(ServerPlayer player, BlockEntity cab, int notch, int turn) {
        drive(player, cab, notch);
    }
    public void configure(ServerPlayer player, BlockEntity cab, String token, int action, int argument) {
        throw new IllegalStateException("sablehorizon.mode.missing");
    }
    public void describe(ServerPlayer player, BlockEntity cab, CompoundTag out) {}
    public void schedule(ServerPlayer player, BlockEntity cab, net.minecraft.world.item.ItemStack stack) {
        throw new IllegalStateException("sablehorizon.mode.missing");
    }
    public void command(ServerPlayer player, BlockEntity cab, int action, int row) {
        throw new IllegalStateException("sablehorizon.mode.missing");
    }
    public boolean heldBy(AbstractContainerMenu menu) { return false; }
    public void release(AbstractContainerMenu menu) {}
    public void tick(BlockEntity cab) {}
    public void reset() {}
}
