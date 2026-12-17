package com.vicoleagues.sablehorizon.cockpit;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import java.util.List;

/** Keeps saves loadable when optional flight control is missing or unsupported. */
public final class InactiveCockpit extends BlockEntity implements CockpitControl, IHaveGoggleInformation {
    private final CockpitTuning tuning = new CockpitTuning();
    @Override public CockpitTuning tuning() { return tuning; }
    @Override protected void saveAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tuning.save(tag);
    }
    @Override protected void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        tuning.load(tag);
    }
    public InactiveCockpit(BlockPos pos, BlockState state) { super(CockpitContent.CAB_ENTITY.get(), pos, state); }
    public void cockpitTick() {}
    public String cockpitStatus() { return "烈焰人驾驶室：控制不可用，请安装兼容的飞控学版本（详见日志）"; }
    public void requestWrench(double[] force, double[] torque) { throw new IllegalStateException(cockpitStatus()); }
    public void stopCockpit() {}
    @Override public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        GoggleTooltip.add(tooltip,Component.translatable("block.sablehorizon.blaze_cockpit").withStyle(ChatFormatting.GOLD));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.flight_unavailable").withStyle(ChatFormatting.RED));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove").withStyle(ChatFormatting.GRAY));
        return true;
    }
}
