package com.vicoleagues.sablehorizon.airport;

import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** Server-thread only. A reservation is a property of a live binding. There is no second
 * lock table to reconstruct after a restart. Pavement probes never load terrain. */
public final class RunwayTraffic {
    public enum State { CLEAR, UNKNOWN, OCCUPIED, BLOCKED, MISSING }
    private final Runway field;
    private final AABB bounds;
    private final int minRight,maxRight;
    private final List<Tile> tiles;
    private long checked=Long.MIN_VALUE;
    private State last=State.UNKNOWN;
    private BlockPos blockedColumn,unloadedColumn;
    void describe(net.minecraft.nbt.CompoundTag tag,String reason){
        var pos=switch(reason){case "UNKNOWN" -> unloadedColumn;case "BLOCKED" -> blockedColumn;default -> null;};
        if(pos!=null)tag.putLong("RunwayIssue",pos.asLong());
    }
    /** A surface report belongs to one open station screen. It never grants clearance. */
    public static final class Survey {
        private RunwayTraffic probe;
        public void report(ServerLevel level,net.minecraft.nbt.CompoundTag tag){
            var runway=Runway.load(tag.getCompound("Runway"));
            if(probe==null || !probe.field.equals(runway))probe=new RunwayTraffic(runway);
            long now=level.getGameTime();
            if(probe.checked==Long.MIN_VALUE || now-probe.checked>=20){
                probe.last=probe.pavement(level,true);
                probe.checked=now;
            }
            tag.putString("Pavement",probe.last.name());
            probe.describe(tag,probe.last.name());
        }
    }
    private record Tile(int x,int z,BitSet columns){}
    RunwayTraffic(Runway f){
        field=f;bounds=f.bounds();minRight=f.minRight();maxRight=f.maxRight();
        var table=new LinkedHashMap<Long,Tile>();
        for(int s=0;s<=f.length();s++)for(int t=minRight;t<=maxRight;t++){
            if(!f.pavement(s,t))continue;
            var pos=f.point(s,t);
            var tile=table.computeIfAbsent(ChunkPos.asLong(pos),key->new Tile(pos.getX()>>4,pos.getZ()>>4,new BitSet(256)));
            tile.columns.set((pos.getZ()&15)*16+(pos.getX()&15));
        }
        tiles=List.copyOf(table.values());
    }
    public static void checkLayout(ServerLevel level,Station station,Runway field){
        var bounds=field.bounds();
        var border=level.getWorldBorder();
        var centre=field.centre();
        var reverse=field.layout()==Runway.RECIPROCAL?field.alternate().centre():centre;
        int radius=Math.abs(field.orbit());
        if(!border.isWithinBounds(bounds.minX,bounds.minZ) || !border.isWithinBounds(bounds.maxX-.001,bounds.maxZ-.001)
                || !border.isWithinBounds(centre.offset(radius,0,radius)) || !border.isWithinBounds(centre.offset(-radius,0,-radius))
                || !border.isWithinBounds(reverse.offset(radius,0,radius)) || !border.isWithinBounds(reverse.offset(-radius,0,-radius))
                || level.isOutsideBuildHeight(field.start()) || field.floor()+40>=level.getMaxBuildHeight())
            throw new IllegalArgumentException("跑道或等待区超出可用世界边界");
        var p=station.pos().getCenter();
        if(p.x>=bounds.minX && p.x<bounds.maxX && p.z>=bounds.minZ && p.z<bounds.maxZ || !field.pad().closerThan(station.pos(),80))
            throw new IllegalArgumentException("站点应在跑道及滑行区外，距等待位不超过 80 格");
        for(var other:NavigationData.get(level).stations.values()){
            if(other.id().equals(station.id()) || !other.dimension().equals(station.dimension()) ||
                    other.settings().mode()!=TransportMode.AIRPLANE || other.settings().runway()==null)continue;
            if(bounds.intersects(other.settings().runway().bounds()))
                throw new IllegalArgumentException("与「"+other.name()+"」跑道或滑行区重叠");
        }
    }
    public static State stationState(ServerLevel l,Station station,Runway r){
        if(station==null || station.settings().mode()!=TransportMode.AIRPLANE || station.settings().runway()==null
                || station.settings().runway().side(r)<0
                || !station.dimension().equals(l.dimension().location().toString()))return State.MISSING;
        var pos=station.pos();
        if(l.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)return State.UNKNOWN;
        return NavigationAccess.entity(l,pos) instanceof MachineInfoBlockEntity be && be.identifies(station.id()) ?
                State.CLEAR:State.MISSING;
    }
    public static void describeStands(ServerLevel level,NavigationData data,Station station,net.minecraft.nbt.CompoundTag tag){
        var layout=station.settings().runway();
        if(layout==null)return;
        tag.putString("StandA",standState(level,data,station,layout.primary()));
        if(layout.layout()!=Runway.SINGLE)tag.putString("StandB",standState(level,data,station,layout.alternate()));
    }
    private static String standState(ServerLevel level,NavigationData data,Station station,Runway arm){
        long now=level.getGameTime();
        for(var b:data.bindings.values()){
            if(b.airline==null || b.stopped() || b.paused || !station.dimension().equals(b.dimension) ||
                    !arm.equals(b.airline.field()))continue;
            if(b.airline.phase()==AirlineFlight.Phase.STAND && b.stable>=20 && b.sampleTick!=Long.MIN_VALUE &&
                    now-b.sampleTick<10 && NavigationService.isDocked(level,b,station.id()))return "DOCKED";
            if(live(b,now) || b.airline.phase()==AirlineFlight.Phase.TAXI_IN &&
                    b.sampleTick!=Long.MIN_VALUE && now-b.sampleTick<10)return "RESERVED";
        }
        if(level.getChunkSource().getChunkNow(arm.pad().getX()>>4,arm.pad().getZ()>>4)==null)return "UNKNOWN";
        // An unbound or paused machine on the pad is a physical obstruction too.
        var pad=new AABB(arm.pad()).inflate(3,0,3).expandTowards(0,9,0);
        for(var sub:SubLevelContainer.getContainer(level).queryIntersecting(new BoundingBox3d(pad)))
            if(!sub.isRemoved())return "OCCUPIED";
        return "FREE";
    }
    private boolean intersects(double x0,double z0,double x1,double z1){
        double a=field.along(x0,z0),b=field.along(x1,z1);
        double c=field.right(x0,z0),d=field.right(x1,z1);
        int low=(int)Math.floor(Math.min(c,d)),high=(int)Math.ceil(Math.max(c,d));
        for(int s=Math.max(0,(int)Math.floor(Math.min(a,b)));s<=Math.min(field.length(),(int)Math.ceil(Math.max(a,b)));s++)
            for(int t=Math.max(low,minRight);t<=Math.min(high,maxRight);t++)
                if(field.pavement(s,t))return true;
        return false;
    }
    private boolean occupied(ServerLevel l,ServerSubLevel own){
        for(var sub:SubLevelContainer.getContainer(l).queryIntersecting(new BoundingBox3d(bounds))){
            if(sub==own || sub.isRemoved())continue;
            var b=sub.boundingBox();
            if(intersects(b.minX(),b.minZ(),b.maxX(),b.maxZ()))return true;
        }
        // Wildlife and other mobs do not reserve pavement. Only players on foot
        // or in another vehicle can interrupt this aircraft's clearance.
        for(var person:l.getEntitiesOfClass(Player.class,bounds,e->e.isAlive()&&!e.isSpectator())){
            var b=person.getBoundingBox();
            if(intersects(b.minX,b.minZ,b.maxX,b.maxZ) && !AircraftOccupants.aboard(l,own,person,field.floor()))return true;
        }
        return false;
    }
    private State pavement(ServerLevel l,boolean scan){
        var pos=new BlockPos.MutableBlockPos();
        int y=field.start().getY();
        for(var tile:tiles){
            var chunk=l.getChunkSource().getChunkNow(tile.x,tile.z);
            if(chunk==null){
                int k=tile.columns.nextSetBit(0);
                int x=tile.x*16+(k&15),z=tile.z*16+(k>>4);
                if(unloadedColumn==null || unloadedColumn.getX()!=x || unloadedColumn.getZ()!=z)
                    unloadedColumn=new BlockPos(x,y,z);
                return State.UNKNOWN;
            }
            if(!scan)continue;
            var bits=tile.columns;
            for(int k=bits.nextSetBit(0);k>=0;k=bits.nextSetBit(k+1)){
                int x=k&15,z=k>>4;
                int high=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
                pos.set(tile.x*16+x,y,tile.z*16+z);
                var state=chunk.getBlockState(pos);
                if(high!=y || !state.isCollisionShapeFullBlock(l,pos) || !state.getFluidState().isEmpty()){
                    blockedColumn=high>y?pos.above(high-y):pos.immutable();
                    return State.BLOCKED;
                }
            }
        }
        return State.CLEAR;
    }
    public static boolean live(Binding b,long tick){
        return b.airline!=null && !b.stopped() && !b.paused && b.berth!=null &&
                (b.sampleTick==Long.MIN_VALUE?b.unavailableTicks<40:tick-b.sampleTick<10);
    }
    /** Only the lowest holding slot may intercept final. A delayed arrival
     * retains its priority across the back half of the orbit and across saves. */
    static int queue(ServerLevel level,NavigationData data,Binding b){
        long now=level.getGameTime();
        if(b.queueSince==Long.MAX_VALUE){b.queueSince=now;data.setDirty();}
        int slot=0;
        var id=b.route.stops().get(b.next).station();
        for(var other:data.bindings.values()){
            if(other==b || other.airline==null || other.paused || other.stopped() || !other.dimension.equals(b.dimension)
                    || other.queueSince==Long.MAX_VALUE || !id.equals(other.route.stops().get(other.next).station())
                    || other.unavailableTicks>=40 || other.sampleTick!=Long.MIN_VALUE && now-other.sampleTick>10)continue;
            if(other.queueSince<b.queueSince || other.queueSince==b.queueSince && other.vehicle.compareTo(b.vehicle)<0)slot++;
        }
        if(b.holdingSlot!=slot){b.holdingSlot=slot;data.setDirty();}
        return slot;
    }
    static void leave(Binding b){
        b.holdingSlot=-1;b.queueSince=Long.MAX_VALUE;
    }
    State inspect(ServerLevel l,NavigationData data,Binding b,ServerSubLevel sub,boolean fresh){
        long now=l.getGameTime();
        for(var other:data.bindings.values()){
            if(other!=b && other.dimension.equals(b.dimension) && live(other,now)
                    && bounds.intersects(other.airline.field().bounds())
                    && (b.berth==null || b.vehicle.compareTo(other.vehicle)>0))return State.OCCUPIED;
        }
        boolean scan=checked!=now && (fresh || checked==Long.MIN_VALUE || now-checked>=(last==State.CLEAR?8:5));
        var result=pavement(l,scan);
        if(scan){checked=now;last=result;}
        if(result!=State.CLEAR)return result;
        if(last!=State.CLEAR)return last;
        return occupied(l,sub)?State.OCCUPIED:State.CLEAR;
    }
}
