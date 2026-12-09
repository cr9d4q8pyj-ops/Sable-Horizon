package com.vicoleagues.sablehorizon.compat.flight;

import ace.flight.api.IFCCThruster;
import ace.flight.api.IFCCToolGunSelectionRedirect;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import ace.flight.item.FlightControlToolGunItem;
import com.vicoleagues.sablehorizon.cockpit.EngineControlState;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Server-authoritative ordinary right click; native selection modes keep their original behavior. */
public final class EngineControlToolGun {
    private record Clicks(long tick,String dimension,Set<BlockPos> positions) {}
    private static final WeakHashMap<ServerPlayer,Clicks> CLICKS=new WeakHashMap<>();
    public static void rightClick(PlayerInteractEvent.RightClickBlock event,ItemStack tool){
        if(event.getEntity().isShiftKeyDown()||FlightControlToolGunItem.isSelectionGroupMode(tool)||FlightControlToolGunItem.hasLoadedSelectionGroup(tool))return;
        if(event.getLevel().isClientSide()){
            if(clientCockpitEngine(event.getLevel(),event.getPos()))consume(event);
            return;
        }
        if(!(event.getLevel() instanceof ServerLevel level)||!(event.getEntity() instanceof ServerPlayer player))return;
        var sub=NavigationAccess.subAt(level,event.getPos());if(sub==null)return;
        var engine=resolve(level,event.getPos());
        if(engine==null||NavigationAccess.subAt(level,engine.getBlockPos())!=sub)return;
        try{
            var cab=NavigationService.cockpit(sub);if(!(cab instanceof FlightCockpit cockpit))return;
            consume(event);
            if(!player.getAbilities().mayBuild||!NavigationAccess.inReach(player,level,event.getPos()))return;
            var binding=NavigationData.get(level).bindings.get(sub.getUniqueId());
            if(binding!=null&&!binding.owner.equals(player.getUUID())&&!player.hasPermissions(2))
                throw new IllegalStateException("sablehorizon.engine.owner_only");
            long tick=level.getGameTime();String dimension=level.dimension().location().toString();var last=CLICKS.get(player);
            if(last==null||last.tick!=tick||!last.dimension.equals(dimension)){last=new Clicks(tick,dimension,new HashSet<>());CLICKS.put(player,last);}
            if(!last.positions.add(engine.getBlockPos().immutable()))return;
            boolean enabled=!EngineControlState.enabled(engine);
            cockpit.setEngineControlEnabled(engine,enabled);
            FlightControlToolGunItem.clearSelected(tool);
            player.getInventory().setChanged();player.inventoryMenu.broadcastChanges();
            player.displayClientMessage(Component.translatable(enabled?"sablehorizon.engine.bound":"sablehorizon.engine.unbound")
                    .withStyle(enabled?ChatFormatting.GREEN:ChatFormatting.YELLOW),true);
        }catch(IllegalArgumentException|IllegalStateException failure){
            consume(event);player.displayClientMessage(Component.translatable(failure.getMessage()==null?"sablehorizon.engine.failed":failure.getMessage()).withStyle(ChatFormatting.RED),true);
        }
    }
    private static void consume(PlayerInteractEvent.RightClickBlock event){
        event.setUseBlock(TriState.FALSE);event.setUseItem(TriState.FALSE);event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);
    }
    /** Resolve the same physical actuator used by the native gun (clusters and redirected blocks). */
    private static BlockEntity entity(net.minecraft.world.level.Level level,BlockPos pos){
        if(level instanceof ServerLevel server)return NavigationAccess.entity(server,pos);
        var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        if(!container.inBounds(pos))return null;
        var holder=container.getChunkHolder(new net.minecraft.world.level.ChunkPos(pos));
        return holder==null?null:holder.getChunk().getBlockEntity(pos);
    }
    private static boolean clientCockpitEngine(net.minecraft.world.level.Level level,BlockPos clicked){
        var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        if(!container.inBounds(clicked))return false;
        var plot=container.getPlot(new net.minecraft.world.level.ChunkPos(clicked));var engine=resolve(level,clicked);
        if(plot==null||engine==null||container.getPlot(new net.minecraft.world.level.ChunkPos(engine.getBlockPos()))!=plot)return false;
        int checked=0;
        for(var holder:plot.getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values()){
            if(++checked>4096)return false;
            if(be.getBlockState().is(com.vicoleagues.sablehorizon.cockpit.CockpitContent.CAB.get()))return true;
        }
        return false;
    }
    public static BlockEntity resolve(net.minecraft.world.level.Level level,BlockPos clicked){
        BlockPos pos=clicked;
        for(int i=0;i<4;i++){
            var entity=entity(level,pos);if(entity==null)return null;BlockPos anchor=pos;
            if(entity instanceof IFCCToolGunSelectionRedirect redirect)anchor=redirect.getFCCToolGunSelectionAnchorPos();
            else if(entity instanceof SmartVectorThrusterBlockEntity smart)anchor=smart.getClusterControllerPosOrSelf();
            else if(entity instanceof IFCCThruster thruster)anchor=thruster.getFCCLinkAnchorPos(pos);
            else return null;
            if(anchor==null)return null;
            if(anchor.equals(pos))return entity instanceof SmartVectorThrusterBlockEntity||entity instanceof IFCCThruster?entity:null;
            pos=anchor;
        }
        return null;
    }
    private EngineControlToolGun() {}
}
