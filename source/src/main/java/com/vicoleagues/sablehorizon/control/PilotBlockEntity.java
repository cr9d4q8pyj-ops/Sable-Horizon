package com.vicoleagues.sablehorizon.control;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class PilotBlockEntity extends BlockEntity {
    private int[] keys = PilotInput.defaults();
    public PilotBlockEntity(BlockPos pos, BlockState state) { super(CockpitContent.PILOT_ENTITY.get(), pos, state); }
    public int[] keys() { return keys.clone(); }
    public void keys(int[] values) { keys = PilotInput.validateKeys(values); setChanged(); }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putIntArray("PilotKeys", keys);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try { keys = PilotInput.validateKeys(tag.getIntArray("PilotKeys")); }
        catch (IllegalArgumentException invalid) { keys = PilotInput.defaults(); }
    }
}
