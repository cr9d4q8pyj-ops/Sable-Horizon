package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import com.vicoleagues.sablehorizon.navigation.*;
import java.nio.file.*;
import java.util.*;

@EventBusSubscriber(modid="sablehorizon",value=Dist.CLIENT)
public class LoopbackTest {
    static final boolean HOST=Boolean.getBoolean("orbit.host");
    static final Path dir=Path.of(System.getProperty("orbit.folder"));
    static final int port=Integer.getInteger("orbit.port");
    static boolean started;
    static int ticks,age,action,delay;
    static boolean rejoined;
    static int assemblyAge,shutdown;
    static UUID vehicle;
    static void write(String key,String value){
        try{Files.writeString(dir.resolve(key),value);}catch(Exception ex){throw new RuntimeException(ex);}
    }
    static boolean has(String key){return Files.exists(dir.resolve(key));}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) throws Exception {
        var mc=Minecraft.getInstance();
        if(++age>2200){SableHorizon.LOG.error("PAIR timeout {} {}",mc.screen,action);mc.stop();return;}
        if(!started && mc.screen instanceof TitleScreen title && mc.getOverlay()==null){
            if(!HOST){
                if(!has("ready") || (has("guest") && !has("empty")))return;
                started=true;
                String address="127.0.0.1:"+port;
                ConnectScreen.startConnecting(title,mc,ServerAddress.parseString(address),new ServerData("Local Test",address,ServerData.Type.LAN),false,null);
                return;
            }
            started=true;
            var config=new LevelSettings("Orbit",GameType.SURVIVAL,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("Pair"+System.currentTimeMillis(),config,new WorldOptions(123,false,false),
                r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),title);
            return;
        }
        if(has("done")){
            if(HOST&&!has("exit"))return;
            if(++shutdown==(HOST?25:1)){
                if(mc.level!=null)mc.level.disconnect();
                mc.disconnect();
                mc.setScreen(new TitleScreen());
                if(!HOST)write("exit","ok");
            }
            if(shutdown>(HOST?35:10))mc.stop();
            return;
        }
        if(mc.player==null||mc.level==null)return;
        var server=mc.getSingleplayerServer();
        if(++ticks==20 && HOST)server.execute(()->{
            try{
                server.setUsesAuthentication(false);
                server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),port);
                write("ready","yes");
            }catch(Exception ex){throw new RuntimeException(ex);}
        });
        if(!HOST&&ticks==35)write("joined","ok");
        if(HOST&&has("guest")&&!has("empty"))server.execute(()->{
            if(server.getPlayerList().getPlayers().size()==1)write("empty","ok");
        });
        if(HOST&&has("joined")&&action==0 && ++delay==1){
            server.execute(()->{
                var level=server.overworld();
                for(int x=1;x<=15;x++)for(int z=1;z<=15;z++)level.setBlockAndUpdate(new BlockPos(x,99,z),Blocks.SMOOTH_STONE.defaultBlockState());
                var players=server.getPlayerList().getPlayers();
                for(var p:players)p.teleportTo(level,8.5+(p==players.getFirst()?.5:-.5),100,10.9,180f,16f);
            });
        }
        if(HOST&&delay==35&&action==0){
            action=1;
            server.execute(()->{
                var level=server.overworld();
                var players=server.getPlayerList().getPlayers();
                if(players.size()!=2)throw new AssertionError("two clients required");
                var center=new BlockPos(8,100,7);
                var blocks=new ArrayList<BlockPos>();
                for(int i=-2;i<=2;i++){
                    var pos=center.offset(i,0,0);blocks.add(pos);
                    level.setBlockAndUpdate(pos,i==0?CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.SOUTH):
                          CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH));
                }
                var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(6,100,7,11,101,8));
                vehicle=sub.getUniqueId();
                write("assembled",vehicle.toString());
            });
        }
        // A real player binds a schedule only after discovery and client synchronization.
        if(HOST&&has("assembled")&&++assemblyAge==30){
            server.execute(()->{
                var level=server.overworld();
                var players=server.getPlayerList().getPlayers();
                var sub=(dev.ryanhcode.sable.sublevel.ServerSubLevel)dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).getSubLevel(vehicle);
                var cab=NavigationService.cockpit(sub).getBlockPos();
                var route=new ArrayList<NavigationRoute.Stop>();
                for(int x:new int[]{2,14}){
                    var pos=new BlockPos(x,100,2);level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
                    route.add(new NavigationRoute.Stop(((MachineInfoBlockEntity)level.getBlockEntity(pos)).station().id(),100));
                }
                NavigationService.bind(level,sub,players.getFirst().getUUID(),UUID.randomUUID(),new NavigationRoute(route,120));
                NavigationService.pause(level,sub.getUniqueId(),true);
                for(var p:players){
                    p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(CockpitContent.LINKER.get()));
                    p.inventoryMenu.broadcastChanges();
                    SableHorizon.LOG.info("PAIR player={} op={}",p.getName().getString(),p.hasPermissions(2));
                }
                write("cab",""+cab.asLong());
            });
        }
        if(!has("cab")||!mc.player.getMainHandItem().is(CockpitContent.LINKER.get()))return;
        var cab=BlockPos.of(Long.parseLong(Files.readString(dir.resolve("cab"))));
        action++;
        if(action==45){
            var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(mc.level);
            if(container.getSubLevel(UUID.fromString(Files.readString(dir.resolve("assembled"))))==null)
                throw new AssertionError("client missing body");
            SableHorizon.LOG.info("PAIR client received body");
        }
        if(action==50||action==75&&HOST){
            var pos=action==50?cab.east():cab;
            var hit=new BlockHitResult(Vec3.atCenterOf(pos).add(0,0,.5),Direction.SOUTH,pos,false);
            var result=mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit);
            SableHorizon.LOG.info("PAIR input {} result={}",pos,result);
            if(!result.consumesAction())throw new AssertionError("event lost");
        }
        if(action==68){
            int marks=EngineLinker.preview(mc.player.getMainHandItem()).getLongArray("Marks").length;
            SableHorizon.LOG.info("PAIR preview marks={}",marks);
            if(marks!=(HOST?1:0))throw new AssertionError("authority");
            if(!HOST && !rejoined){
                write("guest","ok");
                mc.level.disconnect();
                mc.disconnect();
                mc.setScreen(new TitleScreen());
                rejoined=true;
                started=false;
                action=ticks=0;
                return;
            }
            if(!HOST){
                SableHorizon.LOG.info("PAIR rejoined with guest permissions");
                write("returned","ok");
            }
        }
        if(HOST&&action>100&&has("returned")&&!has("checking")){
            write("checking","ok");
            server.execute(()->{
                if(server.getPlayerList().getPlayers().size()!=2)throw new AssertionError("reconnect");
                for(int x:new int[]{-2,-1,1,2})
                    if(EngineControlState.enabled(NavigationAccess.entity(server.overworld(),cab.offset(x,0,0)))!=(x==1))throw new AssertionError("commit");
                SableHorizon.LOG.info("PAIR passed");
                write("done","ok");
            });
        }
    }
}
