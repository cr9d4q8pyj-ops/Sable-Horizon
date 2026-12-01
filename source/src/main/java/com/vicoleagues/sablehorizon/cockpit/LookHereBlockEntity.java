package com.vicoleagues.sablehorizon.cockpit;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** State-only marker: no ticking, custom packets, renderer or per-frame allocation. */
public final class LookHereBlockEntity extends BlockEntity implements IHaveGoggleInformation {
    public LookHereBlockEntity(BlockPos pos,BlockState state){super(CockpitContent.LOOK_ENTITY.get(),pos,state);}
    @Override public boolean addToGoggleTooltip(List<Component> tooltip,boolean sneaking){
        GoggleTooltip.add(tooltip,Component.translatable("block.sablehorizon.look_here"));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.look_here.direction",Component.translatable("sablehorizon.direction."+getBlockState().getValue(LookHereBlock.FACING).getName())));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.look_here.usage"));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove"));return true;
    }
}
