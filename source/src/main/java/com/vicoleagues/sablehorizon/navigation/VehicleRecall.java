package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.item.Items;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Explicit server-side recovery action; normal navigation never teleports a body. */
public final class VehicleRecall {
    private VehicleRecall(){}
    public static int cost(NavigationData data,UUID vehicle){
        var binding=data.bindings.get(vehicle);
        return binding!=null&&!binding.stopped()&&data.valid(binding.dimension,binding.route)?1:5;
    }
    public static String dimension(ServerPlayer player,UUID vehicle){
        var binding=NavigationData.get(player.serverLevel()).bindings.get(vehicle);
        var contact=RadarContacts.get(player.server).contacts.get(vehicle);
        if(binding==null&&contact==null)throw new IllegalStateException("雷达已无该载具的信息");
        return binding!=null?binding.dimension:contact.dimension;
    }
    public static int recall(ServerPlayer player,UUID vehicle,UUID stationId){
        if(!player.getAbilities().mayBuild)throw new IllegalStateException("当前游戏模式不能召回载具");
        var data=NavigationData.get(player.serverLevel());var binding=data.bindings.get(vehicle);
        var station=data.stations.get(stationId);
        String dimension=dimension(player,vehicle);
        if(station==null||!station.dimension().equals(dimension))throw new IllegalStateException("请选择载具所在维度的站点");
        var level=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(dimension)));
        if(level==null)throw new IllegalStateException("载具所在维度不可用");
        BerthManager.refresh(level,data);
        if(data.bindings.values().stream().anyMatch(other->stationId.equals(other.berth)&&!other.vehicle.equals(vehicle)))throw new IllegalStateException("目标泊位已被占用或预约，请选择其他站点");
        int charge=player.getAbilities().instabuild?0:cost(data,vehicle);
        if(player.getInventory().countItem(Items.ENDER_PEARL)<charge)throw new IllegalStateException("末影珍珠不足，需要 "+charge+" 个");
        // Recall deliberately loads its destination and native saved body, including faulted flights.
        station.settings().mode().requireAirship();
        level.getChunkAt(station.pos());
        if(!(level.getBlockEntity(station.pos()) instanceof MachineInfoBlockEntity info)
                ||!info.getBlockState().is(CockpitContent.STATION.get())||!info.station().id().equals(stationId))
            throw new IllegalStateException("目标站点已被移除");
        var container=SubLevelContainer.getContainer(level);var raw=container.getSubLevel(vehicle);
        if(!(raw instanceof ServerSubLevel)){
            var contact=RadarContacts.get(player.server).contacts.get(vehicle);
            var pointer=binding!=null&&binding.pointer!=null?binding.pointer:contact==null?null:contact.pointer;
            // Native holding storage locates an unloaded dependency group by chunk + UUID.
            // A just-unloaded body may still be in memory and have no disk index yet.
            if(contact!=null&&contact.holdingChunk!=null&&(pointer==null||!pointer.chunkPos().equals(contact.holdingChunk)))
                pointer=new dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer(contact.holdingChunk,(short)0,(short)0);
            if(pointer==null)throw new IllegalStateException("载具尚无可恢复的存档，请先加载该载具");
            container.getHoldingChunkMap().snatchAndLoad(pointer,vehicle);raw=container.getSubLevel(vehicle);
        }
        if(!(raw instanceof ServerSubLevel sub)||sub.isRemoved())throw new IllegalStateException("载具恢复失败，未扣除末影珍珠");
        var group=new LinkedHashSet<ServerSubLevel>();group.add(sub);
        SubLevelHelper.getConnectedChain(sub).forEach(member->{if(member instanceof ServerSubLevel body)group.add(body);});
        group.addAll(SubLevelHelper.getLoadingDependencyChain(sub));
        // A passenger coach may have no cab. Inspect the entire dependency group
        // before changing any controller, inventory, binding or pose.
        for(var body:group)if(com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.railway(body))
            throw new IllegalStateException("sablehorizon.rail.rail_recall");
        var cab=NavigationService.cockpit(sub);
        if(cab instanceof CockpitControl c)c.tuning().mode().requireAirship();
        var forward=HeadingGuidance.scan(sub);
        if(forward.conflict())throw new IllegalStateException("载具的看这里方向冲突，请先修正");
        var localForward=forward.forward()!=null?forward.forward():cab==null?net.minecraft.core.Direction.NORTH:cab.getBlockState().getValue(CockpitBlock.FACING);
        var rotation=HeadingGuidance.orientation(localForward,station.settings().heading(),HeadingGuidance.upright(sub.logicalPose().orientation()));
        var oldOrigin=new Vector3d(sub.logicalPose().position());
        // Work from local geometry so a non-unit sampled rotation or distant world
        // coordinates cannot introduce error through a world/local round trip.
        var offset=cab==null?new Vector3d():new Vector3d(cab.getBlockPos().getX()+.5,cab.getBlockPos().getY()+.5,cab.getBlockPos().getZ()+.5)
                .sub(sub.logicalPose().rotationPoint()).mul(sub.logicalPose().scale());
        var newOrigin=station.target().sub(rotation.transform(offset));
        var delta=new Quaterniond(rotation).mul(new Quaterniond(sub.logicalPose().orientation()).conjugate()).normalize();
        record Move(ServerSubLevel body,RigidBodyHandle handle,Vector3d position,Quaterniond rotation){}
        var moves=new ArrayList<Move>();
        for(var member:group){
            var handle=RigidBodyHandle.of(member);
            if(member.isRemoved()||!handle.isValid())throw new IllegalStateException("载具物理结构尚未就绪");
            var position=delta.transform(new Vector3d(member.logicalPose().position()).sub(oldOrigin)).add(newOrigin);
            var orientation=member==sub?new Quaterniond(rotation):new Quaterniond(delta).mul(member.logicalPose().orientation()).normalize();
            moves.add(new Move(member,handle,position,orientation));
        }
        for(var other:player.server.getPlayerList().getPlayers())
            if(other.containerMenu instanceof com.vicoleagues.sablehorizon.control.PilotMenu menu&&group.stream().anyMatch(body->menu.controls(body.getUniqueId())))other.closeContainer();
        for(var move:moves){
            var control=NavigationService.cockpit(move.body);
            if(control instanceof CockpitControl controller)controller.stopCockpit();
        }
        for(var move:moves){
            move.handle.teleport(move.position,move.rotation);
            move.handle.addLinearAndAngularVelocity(move.handle.getLinearVelocity(new Vector3d()).negate(),move.handle.getAngularVelocity(new Vector3d()).negate());
            container.physicsSystem().updatePose(move.body);move.body.updateLastPose();move.body.updateBoundingBox();move.body.forceUpdateGlobalBounds();
        }
        if(binding!=null){
            binding.paused=true;binding.berth=null;binding.queueSince=Long.MAX_VALUE;binding.recovery.clear();binding.flight.restart();binding.waited=0;binding.stalled=0;binding.bestError=Double.POSITIVE_INFINITY;
            binding.headingStop=-1;binding.headingPhase=null;binding.destination=null;binding.outputStopped=true;
            binding.orientation.set(rotation);binding.actualOrientation.set(rotation);binding.arrivalMotion.reset();
            var point=cab==null?station.target():NavigationService.cockpitPosition(sub,cab);
            binding.x=point.x;binding.y=point.y;binding.z=point.z;binding.error=0;binding.speed=0;binding.status=binding.stopped()?"STOPPED":"PAUSED";
            for(int i=0;i<binding.route.stops().size();i++)if(binding.route.stops().get(i).station().equals(stationId)){binding.next=i;break;}
            data.setDirty();
        }
        RetentionManager.recalled(level,group);
        if(cab instanceof CockpitControl control&&control.supportsNavigation()){
            try{control.holdPosition(station.target(),rotation);}
            catch(RuntimeException failure){com.vicoleagues.sablehorizon.SableHorizon.LOG.warn("Recalled body {} has no standby thrust",vehicle,failure);}
        }
        for(int slot=0,left=charge;left>0&&slot<player.getInventory().getContainerSize();slot++){
            var stack=player.getInventory().getItem(slot);if(!stack.is(Items.ENDER_PEARL))continue;
            int used=Math.min(left,stack.getCount());stack.shrink(used);left-=used;
        }
        player.getInventory().setChanged();player.inventoryMenu.broadcastChanges();
        RadarContacts.get(player.server).sample(level);
        var target=station.target();level.playSound(null,target.x,target.y,target.z,SoundEvents.ENDERMAN_TELEPORT,SoundSource.BLOCKS,1,1);
        if(player.level()!=level||player.position().distanceToSqr(target.x,target.y,target.z)>256)
            player.playNotifySound(SoundEvents.ENDERMAN_TELEPORT,SoundSource.BLOCKS,1,1);
        return charge;
    }
}
