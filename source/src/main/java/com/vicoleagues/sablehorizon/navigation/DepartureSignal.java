package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** The bottom face is the release input; unavailable chunks never count as a green signal. */
public final class DepartureSignal {
    private DepartureSignal() {}
    public static boolean powered(ServerLevel level,NavigationData.Station station){
        var pos=station.pos();var input=pos.below();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        var inputChunk=level.getChunkSource().getChunkNow(input.getX()>>4,input.getZ()>>4);
        if(chunk==null||inputChunk==null||!chunk.getBlockState(pos).is(com.vicoleagues.sablehorizon.cockpit.CockpitContent.STATION.get()))return false;
        return level.getSignal(input,Direction.DOWN)>0;
    }
}
