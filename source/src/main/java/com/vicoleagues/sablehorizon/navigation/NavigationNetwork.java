package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Menu-scoped commands: clients cannot supply a vehicle UUID or arbitrary route NBT. */
public final class NavigationNetwork {
    public record Action(int container,int operation,String text,int value,int row) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"nav_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((buffer,p)->{
            buffer.writeVarInt(p.container);buffer.writeVarInt(p.operation);buffer.writeUtf(p.text,256);buffer.writeVarInt(p.value);buffer.writeVarInt(p.row);
        },buffer->new Action(buffer.readVarInt(),buffer.readVarInt(),buffer.readUtf(256),buffer.readVarInt(),buffer.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Snapshot(int container,CompoundTag data) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"nav_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Snapshot> CODEC=StreamCodec.of((buffer,p)->{
            buffer.writeVarInt(p.container);buffer.writeNbt(p.data);
        },buffer->{int id=buffer.readVarInt();var data=buffer.readNbt(NbtAccounter.create(65536));return new Snapshot(id,data instanceof CompoundTag compound?compound:new CompoundTag());});
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event) {
        MapNetwork.register(event);
        var registrar=event.registrar("7");
        registrar.playToServer(Action.TYPE,Action.CODEC,(packet,context)->context.enqueueWork(()->{
            if(context.player() instanceof ServerPlayer player&&player.containerMenu instanceof NavigationMenu menu&&menu.containerId==packet.container)menu.action(player,packet.operation,packet.text,packet.value,packet.row);
            if(context.player() instanceof ServerPlayer player && player.containerMenu instanceof com.vicoleagues.sablehorizon.control.PilotMenu menu
                    && menu.containerId == packet.container) menu.action(player, packet.operation, packet.text, packet.value, packet.row);
        }));
        registrar.playToClient(Snapshot.TYPE,Snapshot.CODEC,(packet,context)->context.enqueueWork(()->{
            if(context.player().containerMenu instanceof NavigationMenu menu&&menu.containerId==packet.container)menu.display=packet.data;
            if(context.player().containerMenu instanceof com.vicoleagues.sablehorizon.control.PilotMenu menu && menu.containerId == packet.container) menu.display=packet.data;
        }));
    }
    private NavigationNetwork(){}
}
