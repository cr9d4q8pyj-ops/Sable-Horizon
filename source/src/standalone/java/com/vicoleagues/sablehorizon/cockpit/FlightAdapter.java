package com.vicoleagues.sablehorizon.cockpit;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Only reached after the optional mod's ABI check. */
final class FlightAdapter {
    static final boolean INCLUDED=false;
    static ShaftThruster.Motor motor(BlockPos pos,BlockState state){return new ShaftThruster.Motor(pos,state);}
    static BlockEntity create(BlockPos pos,BlockState state){
        throw new IllegalStateException("No optional adapter in standalone build");
    }
    static void rightClick(PlayerInteractEvent.RightClickBlock event,ItemStack stack){
    }
}
