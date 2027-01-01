package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.navigation.HeadingGuidance;
import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;

/** Engines provide available body-frame thrust, and must suppress autonomous output when managed. */
public interface NativeEngine {
    ThrustAllocator.Jet nozzle(ServerSubLevel body);
    default boolean availableToAirplane(){return true;}

    record Layout(long tick, BlockPos cockpit, List<BlockPos> engines, List<AirframeBlock.Section> parts,
                  HeadingGuidance.Markers markers, String fault) {
        private static final WeakHashMap<ServerSubLevel,Layout> cache = new WeakHashMap<>();
        public static synchronized void invalidate(ServerSubLevel body){if(body!=null)cache.remove(body);}
        public static synchronized Layout read(ServerSubLevel body) {
            long now=body.getLevel().getGameTime();
            var old=cache.get(body);
            if(old!=null && old.tick==now)return old;
            var next=scan(body,now);
            cache.put(body,next);
            return next;
        }
        private static Layout failed(long tick,String reason){
            return new Layout(tick,null,List.of(),List.of(),new HeadingGuidance.Markers(null,false),reason);
        }
        private static Layout scan(ServerSubLevel body,long tick) {
            var positions=new ArrayList<BlockPos>();
            var parts=new ArrayList<AirframeBlock.Section>();
            BlockPos cab=null;
            net.minecraft.core.Direction arrow=null;
            boolean conflict=false;
            int count=0;
            if(body.getPlot().getLoadedChunks().size()>512)
                return failed(tick,"SCAN_BUDGET_EXCEEDED");
            for(var holder:body.getPlot().getLoadedChunks()) for(var be:holder.getChunk().getBlockEntities().values()){
                if(++count>4096)return failed(tick,"SCAN_BUDGET_EXCEEDED");
                if(be.isRemoved())continue;
                if(be instanceof LookHereBlockEntity){
                    var dir=be.getBlockState().getValue(LookHereBlock.FACING);
                    if(arrow!=null && dir!=arrow)conflict=true;
                    arrow=dir;
                    continue;
                }
                if(be instanceof AirframeBlock.Marker marker){
                    if(be.getBlockState().getBlock() instanceof AirframeBlock)parts.add(marker.section());
                    continue;
                }
                var wheel=com.vicoleagues.sablehorizon.aero.ExternalWheels.inspect(be);
                if(wheel!=null){
                    parts.add(AirframeBlock.Section.offroad(be.getBlockPos(),wheel));
                    continue;
                }
                if(be instanceof CockpitControl c && (c.tuning().airplane() || be instanceof com.vicoleagues.sablehorizon.compat.flight.NativeCockpit || CockpitContent.supportsLimitedAllocation())){
                    if(cab!=null)return failed(tick,"ENGINE_LAYOUT_CHANGED");
                    cab=be.getBlockPos();
                }
                if(be instanceof NativeEngine && (!(be instanceof ShaftThruster.Motor motor) || motor.primary()))positions.add(be.getBlockPos());
            }
            AirframeBlock.pairPanels(parts);
            return new Layout(tick,cab,List.copyOf(positions),List.copyOf(parts),
                    new HeadingGuidance.Markers(conflict?null:arrow,conflict),positions.size()>128?"ENGINE_LIMIT_EXCEEDED":null);
        }
    }

    static boolean managed(ServerSubLevel body) {
        var layout=Layout.read(body);
        return layout.cockpit()!=null || layout.fault()!=null;
    }
}
