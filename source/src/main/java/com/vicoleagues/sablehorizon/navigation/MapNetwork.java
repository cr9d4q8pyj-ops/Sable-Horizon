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
            REQUESTED.put(player,tick);context.reply(new Snapshot(snapshot(NavigationData.get(player.server),packet.dimension,tick)));
        }));
        registrar.playToClient(Snapshot.TYPE,Snapshot.CODEC,(packet,context)->context.enqueueWork(()->ClientMapData.accept(packet.data)));
    }
    public static CompoundTag snapshot(NavigationData data,String dimension,long tick){
        var out=new CompoundTag();out.putString("Dimension",dimension);var stations=new ListTag();var vehicles=new ListTag();
        var indexes=new java.util.HashMap<java.util.UUID,Integer>();
        for(var station:data.stations.values())if(station.dimension().equals(dimension)){
            var row=new CompoundTag();row.putString("Id",station.id().toString());row.putString("Name",station.name());
            indexes.put(station.id(),stations.size());row.putInt("X",station.pos().getX());row.putInt("Z",station.pos().getZ());row.putDouble("Y",station.target().y);stations.add(row);
        }
        for(var b:data.bindings.values())if(b.dimension.equals(dimension)){
            var row=new CompoundTag();row.putString("Id",b.vehicle.toString());row.putString("Name",b.vehicleName);
            row.putDouble("X",b.x);row.putDouble("Y",b.y);row.putDouble("Z",b.z);
            row.putString("State",b.paused?"PAUSED":b.stopped()?"STOPPED":b.status);row.putString("Fault",b.fault);
            row.putBoolean("Stale",b.sampleTick==Long.MIN_VALUE||tick<b.sampleTick||tick-b.sampleTick>40);
            row.putInt("Next",b.next);row.putInt("CruiseY",b.route.cruiseHeight(b.next));
            row.putDouble("Speed",b.speed);row.putDouble("Limit",b.route.maxSpeed(b.next));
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
    private MapNetwork() {}
}
