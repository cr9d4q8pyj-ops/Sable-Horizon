package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;

/** Engines provide available body-frame thrust, and must suppress autonomous output when managed. */
public interface NativeEngine {
    ThrustAllocator.Jet nozzle(ServerSubLevel body);

    record Layout(long tick, BlockPos cockpit, List<BlockPos> engines, String fault) {
        private static final WeakHashMap<ServerSubLevel,Layout> cache = new WeakHashMap<>();
        public static synchronized Layout read(ServerSubLevel body) {
            long now=body.getLevel().getGameTime();
            var old=cache.get(body);
            if(old!=null && old.tick==now)return old;
            var next=scan(body,now);
            cache.put(body,next);
            return next;
        }
        private static Layout scan(ServerSubLevel body,long tick) {
            var positions=new ArrayList<BlockPos>();
            BlockPos cab=null;
            int count=0;
            if(body.getPlot().getLoadedChunks().size()>512)
                return new Layout(tick,null,List.of(),"SCAN_BUDGET_EXCEEDED");
            for(var holder:body.getPlot().getLoadedChunks()) for(var be:holder.getChunk().getBlockEntities().values()){
                if(++count>4096)return new Layout(tick,null,List.of(),"SCAN_BUDGET_EXCEEDED");
                if(be.isRemoved())continue;
                if(be instanceof CockpitControl && (be instanceof com.vicoleagues.sablehorizon.compat.flight.NativeCockpit || CockpitContent.supportsLimitedAllocation())){
                    if(cab!=null)return new Layout(tick,null,List.of(),"ENGINE_LAYOUT_CHANGED");
                    cab=be.getBlockPos();
                }
                if(be instanceof NativeEngine)positions.add(be.getBlockPos());
            }
            return new Layout(tick,cab,List.copyOf(positions),positions.size()>128?"ENGINE_LIMIT_EXCEEDED":null);
        }
    }

    static boolean managed(ServerSubLevel body) {
        var layout=Layout.read(body);
        return layout.cockpit()!=null || layout.fault()!=null;
    }
}
