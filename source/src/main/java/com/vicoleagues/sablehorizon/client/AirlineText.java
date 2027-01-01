package com.vicoleagues.sablehorizon.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

final class AirlineText {
    static String state(CompoundTag tag){
        String text=Component.translatable("sablehorizon.navigation.state."+tag.getString("State")).getString();
        var why=tag.getString("FlightReason");
        if(!why.isEmpty())text+=" · "+Component.translatable("sablehorizon.airport.reason."+why,tag.getInt(why.equals("QUEUE")?"AirSlot":"WaitLeft")).getString();
        if(tag.contains("RunwayIssue"))text+=" · "+net.minecraft.core.BlockPos.of(tag.getLong("RunwayIssue")).toShortString();
        return text;
    }
    private AirlineText(){}
}
