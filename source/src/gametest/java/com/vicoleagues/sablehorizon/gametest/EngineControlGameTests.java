package com.vicoleagues.sablehorizon.gametest;

import ace.flight.api.IFCCThruster;
import ace.flight.block.SmartVectorThrusterBlock;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import ace.flight.item.FlightControlToolGunItem;
import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_v070")
@PrefixGameTestTemplate(false)
public final class EngineControlGameTests {
    private record Rig(ServerSubLevel sub,FlightCockpit cab,List<BlockEntity> engines,ServerPlayer player) {}
    private static final ResourceLocation ENGINE=ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster");
    private static final ResourceLocation GUN=ResourceLocation.parse("create_flight_control:flight_control_tool_gun");
    private static ServerPlayer player(GameTestHelper h){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"HorizonEngine"));
        p.setGameMode(GameType.SURVIVAL);p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(BuiltInRegistries.ITEM.get(GUN)));return p;
    }
    private static Rig rig(GameTestHelper h,boolean external){
        var level=h.getLevel();var center=h.absolutePos(new BlockPos(3,5,3));var positions=new ArrayList<BlockPos>();
        level.setBlockAndUpdate(center,CockpitContent.CAB.get().defaultBlockState());positions.add(center);
        var engine=BuiltInRegistries.BLOCK.get(ENGINE);
        for(var side:Direction.values()){
            var pos=center.relative(side);positions.add(pos);level.setBlockAndUpdate(pos,engine.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,side));
        }
        if(external){var pos=center.east(2);positions.add(pos);level.setBlockAndUpdate(pos,BuiltInRegistries.BLOCK.get(ResourceLocation.parse("aeronautics:propeller_bearing")).defaultBlockState());}
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,positions,new BoundingBox3i(center.getX()-1,center.getY()-1,center.getZ()-1,center.getX()+3,center.getY()+2,center.getZ()+2));
        NavigationFixtures.bind(h,sub);var cab=(FlightCockpit)NavigationService.cockpit(sub);var p=player(h);
        var route=NavigationData.get(level).bindings.get(sub.getUniqueId()).route;NavigationService.bind(level,sub,p.getUUID(),UUID.randomUUID(),route);
        var engines=new ArrayList<BlockEntity>();
        for(var holder:sub.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
            if(be instanceof SmartVectorThrusterBlockEntity||be instanceof IFCCThruster)engines.add(be);
        return new Rig(sub,cab,List.copyOf(engines),p);
    }
    private static void near(ServerPlayer player,ServerSubLevel sub,BlockPos pos){
        var point=sub.logicalPose().transformPosition(new Vector3d(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5));player.setPos(point.x,point.y+1,point.z+2);
    }
    private static boolean click(ServerPlayer player,BlockPos pos){
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        var event=new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,pos,hit);NeoForge.EVENT_BUS.post(event);
        if(!event.isCanceled())player.getMainHandItem().useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit));
        return event.isCanceled();
    }
    @GameTest(template="empty",timeoutTicks=120,batch="engine_toggle")
    public static void gunTogglesOneEngineAndPersistsWithoutReclaim(GameTestHelper h){
        var rig=rig(h,false);var engine=(SmartVectorThrusterBlockEntity)rig.engines.getFirst();
        h.assertTrue(EngineControlState.enabled(engine),"New engine must default to enabled");
        h.runAtTickTime(20,()->{
            h.assertTrue(rig.cab.claimedCount()==6,"Fixture did not claim all default engines");near(rig.player,rig.sub,engine.getBlockPos());
            h.assertTrue(click(rig.player,engine.getBlockPos()),"Cockpit tool-gun interaction was not intercepted");
            h.assertTrue(!EngineControlState.enabled(engine)&&engine.getLinkedComputerPos()==null,"Engine was not released");
            h.assertTrue(rig.cab.working&&rig.cab.claimedCount()==5&&!rig.cab.hasLinkedThrusterAt(engine.getBlockPos()),"Toggle stopped other engines or retained allocator slot");
            var saved=engine.saveWithFullMetadata(h.getLevel().registryAccess());
            var loaded=BlockEntity.loadStatic(engine.getBlockPos(),engine.getBlockState(),saved,h.getLevel().registryAccess());
            h.assertTrue(loaded!=null&&!EngineControlState.enabled(loaded),"Engine opt-out was lost during actual block-entity save/load");
        });
        h.runAtTickTime(65,()->{
            h.assertTrue(!EngineControlState.enabled(engine)&&engine.getLinkedComputerPos()==null&&rig.cab.claimedCount()==5,"Periodic scan reclaimed an excluded engine");
            near(rig.player,rig.sub,engine.getBlockPos());click(rig.player,engine.getBlockPos());
            h.assertTrue(EngineControlState.enabled(engine)&&engine.isLinkedTo(rig.cab.getBlockPos())&&rig.cab.claimedCount()==6,"Second click did not restore control");
            click(rig.player,engine.getBlockPos());h.assertTrue(EngineControlState.enabled(engine),"Duplicate same-tick click toggled twice");
            h.assertTrue(NavigationData.get(h.getLevel()).bindings.get(rig.sub.getUniqueId()).fault.isEmpty(),"Engine toggle faulted the route");
            NavigationService.unbind(h.getLevel(),rig.sub.getUniqueId());h.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=120,batch="engine_toggle_all")
    public static void allReleasedEnginesWaitAndForeignControllerIsNotStolen(GameTestHelper h){
        var rig=rig(h,false);var engine=(SmartVectorThrusterBlockEntity)rig.engines.getFirst();
        h.runAtTickTime(20,()->{
            for(var e:rig.engines){near(rig.player,rig.sub,e.getBlockPos());click(rig.player,e.getBlockPos());}
            h.assertTrue(rig.cab.claimedCount()==0&&!rig.cab.isContributing(),"Fully manual craft still receives cockpit forces");
        });
        h.runAtTickTime(65,()->{
            h.assertTrue(rig.cab.claimedCount()==0&&NavigationData.get(h.getLevel()).bindings.get(rig.sub.getUniqueId()).fault.isEmpty(),"All-engine opt-out faulted navigation or was undone");
            var foreign=rig.cab.getBlockPos().east(8);engine.setLinkedComputer(engine.getBlockPos(),foreign);
            near(rig.player,rig.sub,engine.getBlockPos());click(rig.player,engine.getBlockPos());
            h.assertTrue(!EngineControlState.enabled(engine)&&foreign.equals(engine.getLinkedComputerPos()),"Rebinding stole another controller's engine");
            engine.clearLinkedComputer();
        });
        h.runAtTickTime(66,()->{
            near(rig.player,rig.sub,engine.getBlockPos());click(rig.player,engine.getBlockPos());
            h.assertTrue(rig.cab.claimedCount()==1&&rig.cab.isContributing(),"Could not resume after all engines were excluded");
            h.assertTrue(rig.engines.stream().filter(EngineControlState::enabled).count()==1,"Rebind unintentionally enabled other engines");
            NavigationService.unbind(h.getLevel(),rig.sub.getUniqueId());h.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=100,batch="engine_tool_scope")
    public static void nativeToolSelectionAndOwnerChecksRemainAvailable(GameTestHelper h){
        var rig=rig(h,false);var engine=rig.engines.getFirst();var other=player(h);
        h.runAtTickTime(20,()->{
            near(other,rig.sub,engine.getBlockPos());click(other,engine.getBlockPos());
            h.assertTrue(EngineControlState.enabled(engine)&&rig.cab.claimedCount()==6,"Non-owner changed engine control");
            near(rig.player,rig.sub,engine.getBlockPos());
            var protectedClick=new PlayerInteractEvent.RightClickBlock(rig.player,InteractionHand.MAIN_HAND,engine.getBlockPos(),new BlockHitResult(Vec3.atCenterOf(engine.getBlockPos()),Direction.UP,engine.getBlockPos(),false));
            protectedClick.setCanceled(true);NeoForge.EVENT_BUS.post(protectedClick);
            h.assertTrue(EngineControlState.enabled(engine),"Previously canceled interaction still changed control");
            rig.player.setShiftKeyDown(true);
            h.assertTrue(!click(rig.player,engine.getBlockPos()),"Sneaking could not use the native tool");
            h.assertTrue(EngineControlState.enabled(engine),"Native selection changed cockpit eligibility");rig.player.setShiftKeyDown(false);
            FlightControlToolGunItem.beginSelectionGroup(rig.player.getMainHandItem());
            h.assertTrue(!click(rig.player,engine.getBlockPos()),"Native selection-group mode was intercepted");
            h.assertTrue(EngineControlState.enabled(engine),"Selection group toggled control");
            var pos=h.absolutePos(new BlockPos(12,4,12));h.getLevel().setBlockAndUpdate(pos,BuiltInRegistries.BLOCK.get(ENGINE).defaultBlockState());
            var p=player(h);p.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+2);
            h.assertTrue(!click(p,pos)&&pos.equals(FlightControlToolGunItem.getSelected(p.getMainHandItem())),"Native tool selection broke outside cockpit craft");
            NavigationService.unbind(h.getLevel(),rig.sub.getUniqueId());h.succeed();
        });
    }
    @GameTest(template="empty",timeoutTicks=100,batch="engine_external")
    public static void aeronauticsEngineUsesTheSamePersistentToggle(GameTestHelper h){
        var rig=rig(h,true);var external=rig.engines.stream().filter(e->e instanceof IFCCThruster&&!(e instanceof SmartVectorThrusterBlockEntity)).findFirst();
        h.assertTrue(external.isPresent(),"Aeronautics engine adapter was not found");var engine=external.orElseThrow();
        h.runAtTickTime(20,()->{
            near(rig.player,rig.sub,engine.getBlockPos());click(rig.player,engine.getBlockPos());
            h.assertTrue(!EngineControlState.enabled(engine)&&!((IFCCThruster)engine).isFCCLinked(),"Aeronautics engine stayed cockpit-controlled");
            var loaded=BlockEntity.loadStatic(engine.getBlockPos(),engine.getBlockState(),engine.saveWithFullMetadata(h.getLevel().registryAccess()),h.getLevel().registryAccess());
            h.assertTrue(loaded!=null&&!EngineControlState.enabled(loaded),"Aeronautics engine lost opt-out on save/load");
        });
        h.runAtTickTime(65,()->{
            h.assertTrue(!((IFCCThruster)engine).isFCCLinked(),"Aeronautics engine was automatically reclaimed");
            near(rig.player,rig.sub,engine.getBlockPos());click(rig.player,engine.getBlockPos());
            h.assertTrue(EngineControlState.enabled(engine),"Aeronautics engine could not re-enable cockpit control");
            NavigationService.unbind(h.getLevel(),rig.sub.getUniqueId());h.succeed();
        });
    }
}
