package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.SableHorizon;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.joml.Vector3d;

/** Bounded, on-demand map metadata. Never loads terrain or restores a vehicle. */
public final class MapNetwork {
    private static final Map<ServerPlayer,Long> REQUESTED=new WeakHashMap<>();
    public record Request(String dimension) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->b.writeUtf(p.dimension,128),b->new Request(b.readUtf(128)));
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Snapshot(CompoundTag data) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"map_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Snapshot> CODEC=StreamCodec.of((b,p)->b.writeNbt(p.data),b->{
            var data=b.readNbt(NbtAccounter.create(2*1024*1024));return new Snapshot(data instanceof CompoundTag tag?tag:new CompoundTag());
        });
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event){
        var registrar=event.registrar("7");
        registrar.playToServer(Request.TYPE,Request.CODEC,(packet,context)->context.enqueueWork(()->{
            if(!(context.player() instanceof ServerPlayer player)||ResourceLocation.tryParse(packet.dimension)==null)return;
            long tick=player.server.overworld().getGameTime();Long last=REQUESTED.get(player);
            if(last!=null&&tick>=last&&tick-last<20)return;
            REQUESTED.put(player,tick);
            var data=snapshot(NavigationData.get(player.server),packet.dimension,tick);
            if(packet.dimension.equals(player.serverLevel().dimension().location().toString()))
                addTrains(player.serverLevel(),data);
            context.reply(new Snapshot(data));
        }));
        registrar.playToClient(Snapshot.TYPE,Snapshot.CODEC,(packet,context)->context.enqueueWork(()->ClientMapData.accept(packet.data)));
    }
    public static void addTrains(net.minecraft.server.level.ServerLevel level,CompoundTag data) {
        var fleet=com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.traffic(level,true);
        var trains=new ListTag();
        int[] groups=new int[4];
        for(var t:fleet){
            var row=t.report();
            row.remove("Members");row.remove("Dimension");
            int group=Math.clamp(row.getInt("Priority"),0,3);
            row.putInt("Livery",group+4*groups[group]++);
            trains.add(row);
        }
        if(!trains.isEmpty())data.put("Rail",trains);
    }
    public static CompoundTag snapshot(NavigationData data,String dimension,long tick){
        var out=new CompoundTag();out.putString("Dimension",dimension);var stations=new ListTag();var vehicles=new ListTag();
        var indexes=new java.util.HashMap<java.util.UUID,Integer>();
        for(var station:data.stations.values())if(station.dimension().equals(dimension)){
            var row=new CompoundTag();row.putString("Id",station.id().toString());row.putString("Name",station.name());
            // Optional, display-only v7 additions. Never send the full runway, cockpit,
            // owner or schedule. Unconfigured airports have no painted runway direction.
            var settings=station.settings();
            if(settings.mode()!=TransportMode.AIRSHIP)settings.mode().save(row);
            if(settings.mode()==TransportMode.AIRPLANE && settings.runway()!=null)
                row.putByte("Strip",(byte)Integer.parseInt(settings.runway().designator()));
            // Station yaw uses Minecraft south=0. The chart compass uses north=0.
            if(settings.mode()==TransportMode.AIRSHIP)
                row.putShort("DockBearing",(short)Math.floorMod(Math.round(settings.yaw())+180,360));
            if(settings.mode()==TransportMode.RAIL && settings.platform()!=null){
                var rail=settings.platform();
                row.putInt("TrackX",rail.track().getX());row.putInt("TrackZ",rail.track().getZ());
                row.putString("Entry",rail.direction().getName());
            }
            indexes.put(station.id(),stations.size());
            row.putInt("X",station.pos().getX());row.putInt("Z",station.pos().getZ());
            row.putDouble("Y",settings.mode()==TransportMode.AIRSHIP?station.target().y:station.pos().getY());
            stations.add(row);
        }
        for(var b:data.bindings.values())if(b.dimension.equals(dimension)){
            var row=new CompoundTag();row.putString("Id",b.vehicle.toString());row.putString("Name",b.vehicleName);
            if(b.airline!=null)TransportMode.AIRPLANE.save(row);
            row.putDouble("X",b.x);row.putDouble("Y",b.y);row.putDouble("Z",b.z);
            row.putString("State",b.paused?"PAUSED":b.stopped()?"STOPPED":b.status);row.putString("Fault",b.fault);
            row.putBoolean("Stale",b.sampleTick==Long.MIN_VALUE||tick<b.sampleTick||tick-b.sampleTick>40);
            row.putInt("Next",b.next);row.putInt("CruiseY",b.route.cruiseHeight(b.next));
            row.putDouble("Speed",b.speed);row.putDouble("Limit",b.route.maxSpeed(b.next));
            if(b.airline==null)airship(row,data,b);
            var forward=b.forward==null?new Vector3d(0,0,1):new Vector3d(b.forward.getStepX(),0,b.forward.getStepZ());
            (b.sampleTick==Long.MIN_VALUE?b.orientation:b.actualOrientation).transform(forward);
            row.putDouble("Yaw",Math.toDegrees(Math.atan2(forward.x,-forward.z)));
            int[] path=new int[b.route.stops().size()];
            for(int i=0;i<path.length;i++){
                var stop=b.route.stops().get(i);Integer index=indexes.get(stop.station());
                path[i]=index==null?-1:(index<<1)|(stop.waypoint()?1:0);
            }
            row.putIntArray("Path",path);vehicles.add(row);
        }
        out.put("Stations",stations);out.put("Vehicles",vehicles);return out;
    }
    /** Leave Next, CruiseY and Limit intact for v7 clients. While settled, preview the
     * outgoing leg. FlightLeg restarts and advances Next atomically on departure. */
    private static void airship(CompoundTag row,NavigationData data,NavigationData.Binding b){
        boolean moored=b.flight.phase()==FlightLeg.Phase.HOLDING && !b.route.stops().get(b.next).waypoint()
                && (b.status.equals("AT_STATION")||b.status.equals("WAITING_SIGNAL"));
        int leg=moored?(b.next+1)%b.route.stops().size():b.next;
        int cruise=b.route.cruiseHeight(leg);
        // Do not inherit a raised corridor from the previous leg during departure.
        if(!moored && b.destination!=null && b.destination.id().equals(b.route.stops().get(leg).station())
                && !b.recovery.active() && !b.terrain.blocked)
            cruise=Math.max(cruise,b.terrain.cruise);
        row.putBoolean("Moored",moored);
        row.putInt("LegY",cruise);
        row.putDouble("LegLimit",b.route.maxSpeed(leg));
        if(b.queueSince!=Long.MAX_VALUE && !row.getBoolean("Stale")){
            int rank=BerthManager.rank(data,b);
            if(rank>0)row.putShort("Queue",(short)rank);
        }
    }
    private MapNetwork() {}
}
