package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.Trainer;
import com.vicoleagues.sablehorizon.airport.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_airport")
@PrefixGameTestTemplate(false)
public final class AirportOperatorTests {
    private static final InteractionHand HAND=InteractionHand.MAIN_HAND;
    private static final class Operator extends FakePlayer {
        Operator(GameTestHelper h){
            super(h.getLevel(),new GameProfile(UUID.randomUUID(),"Dispatcher"));
            setGameMode(GameType.SURVIVAL);
            setItemInHand(HAND,new ItemStack(CockpitContent.SCHEDULE.get()));
        }
        @Override public OptionalInt openMenu(net.minecraft.world.MenuProvider p,
                java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer){
            containerMenu=p.createMenu(40,getInventory(),this);
            return OptionalInt.of(40);
        }
        void near(BlockPos pos){
            var sub=NavigationAccess.subAt(serverLevel(),pos);
            var point=new Vector3d(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
            if(sub!=null)sub.logicalPose().transformPosition(point);
            setPos(point.x,point.y,point.z);
        }
        void click(GameTestHelper h,BlockPos pos){
            near(pos);
            var context=new UseOnContext(this,HAND,new BlockHitResult(pos.getCenter(),Direction.UP,pos,false));
            h.assertTrue(getItemInHand(HAND).getItem().useOn(context).consumesAction(),"use rejected at "+pos);
        }
        NavigationMenu station(BlockPos pos,int op,String text){
            near(pos);
            var menu=new NavigationMenu(20,getInventory(),NavigationMenu.STATION,pos,HAND,null);
            menu.action(this,op,text,0,0);
            return menu;
        }
    }
    private static void reject(GameTestHelper h,Runnable attempt){
        try{attempt.run();}catch(IllegalArgumentException|IllegalStateException e){return;}
        h.fail("invalid layout accepted");
    }
    @GameTest(template="empty",timeoutTicks=6500,batch="dispatch")
    public static void surveyAndTakeOver(GameTestHelper h){
        var rig=new AirportTests.Rig(h,23000);
        var l=rig.l;
        var player=new Operator(h);
        var data=NavigationData.get(l);
        var a=rig.a;
        // A FakePlayer has no player tickets. Reproduce a real pilot's loaded view
        // locally during takeover. Suspended schedules must not keep the world loaded.
        var gate=rig.b.point(-rig.b.back()-20,0);
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++){
            var cp=new net.minecraft.world.level.ChunkPos((gate.getX()>>4)+x,(gate.getZ()>>4)+z);
            rig.chunks.add(cp);l.setChunkForced(cp.x,cp.z,true);l.getChunk(cp.x,cp.z);
        }
        var cab=NavigationService.cockpit(rig.sub);
        var pilot=cab.getBlockPos().relative(a.direction());
        var desk=rig.from.pos();
        var info=(MachineInfoBlockEntity)l.getBlockEntity(desk);
        var other=desk.relative(Direction.NORTH,4);
        l.setBlockAndUpdate(other,CockpitContent.STATION.get().defaultBlockState());
        var conflict=(MachineInfoBlockEntity)l.getBlockEntity(other);
        conflict.changeMode("airplane");
        reject(h,()->conflict.configureRunway(a));
        reject(h,()->new Runway(a.start(),a.start().north(150)));
        reject(h,()->new Runway(a.start(),a.end().east(1)));
        reject(h,()->new Runway(a.start(),a.end().above()));
        reject(h,()->new Runway(a.start(),a.end(),5,-64,280,144));
        reject(h,()->new Runway(a.start(),a.end(),84,-45,280,144));
        reject(h,()->new Runway(a.start(),a.end(),84,-64,280,64));
        player.getAbilities().mayBuild=false;
        reject(h,()->RunwaySurvey.start(player,info));
        player.getAbilities().mayBuild=true;
        player.station(desk,NavigationMenu.SURVEY,"");
        reject(h,()->RunwaySurvey.mark(player,a.start()));
        player.click(h,a.start());
        player.click(h,a.end());
        var view=NavigationMenu.snapshot(player,NavigationMenu.STATION,desk,HAND,0,"");
        h.assertTrue(view.contains("Draft") && Runway.load(view.getCompound("Draft")).equals(a),"missing preview");
        h.assertTrue(!player.station(desk,NavigationMenu.RUNWAY,"84,53,280,144").display.getString("Error").isEmpty(),"invalid edit");
        player.station(desk,NavigationMenu.RUNWAY,"84,64,280,150");
        h.assertTrue(info.station().settings().runway().orbit()==150,"save failed");
        info.changeMode("airship");info.configureStation(13,270);info.changeMode("airplane");
        h.assertTrue(info.station().settings().runway().orbit()==150 && info.station().settings().height()==13,"lost settings");
        player.click(h,desk);player.click(h,rig.to.pos());
        var route=NavigationRoute.fromItem(player.getItemInHand(HAND),data);
        h.assertTrue(route.stops().size()==2 && route.maxSpeed()==16 && route.cruiseHeight()==205
                && data.valid(rig.from.dimension(),route),"schedule defaults: "+route);
        var custom=route.withCruiseHeight(201);
        h.assertTrue(ModeRules.editedRoute(data,custom,custom.stops()).cruiseHeight()==201,"custom legal altitude reset");
        int[] takeover={0};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                player.click(h,cab.getBlockPos());
                rig.binding=data.bindings.get(rig.sub.getUniqueId());
                h.assertTrue(rig.binding!=null,"item did not bind");
                reject(h,()->info.configureRunway(a));
            }
            rig.sample(h,t);
            var b=rig.binding;
            if(b.airline.phase()==FINAL && takeover[0]==0){
                takeover[0]=t;
                player.near(pilot);
                PilotMenu.open(player,pilot,false);
                var menu=(PilotMenu)player.containerMenu;
                menu.action(player,PilotMenu.INPUT,"",0,100);
                h.assertTrue(!b.paused && b.berth!=null && rig.drive.director().scheduled(),"opening instruments disrupted flight");
                menu.action(player,PilotMenu.FLIGHT_MODE,"",0,0);
                h.assertTrue(b.paused && b.berth==null && rig.drive.piloted() && !rig.drive.director().scheduled(),"manual takeover failed");
                menu.action(player,PilotMenu.INPUT,"",1,70);
            }
            if(takeover[0]!=0 && t==takeover[0]+4){
                h.assertTrue(!rig.sub.isRemoved(),"sub unloaded during manual control");
                h.assertTrue(rig.drive.powered() && rig.drive.limit()==70 && rig.drive.dynamics().speed()>12,"manual control lost");
                player.near(pilot);
                var menu=(PilotMenu)player.containerMenu;
                menu.action(player,PilotMenu.REJOIN,"",0,0);
                h.assertTrue(b.paused && rig.drive.piloted(),"rejoin took a held axis");
                menu.action(player,PilotMenu.INPUT,"",0,70);
                menu.action(player,PilotMenu.REJOIN,"",0,0);
                h.assertTrue(!b.paused && b.airline.phase()==CRUISE,"resume: "+menu.display.getString("Error"));
            }
            if(b.airline.legs()==1 && rig.signal(rig.to)){
                h.assertTrue(takeover[0]>0 && b.berth==null,"did not test takeover");
                SableHorizon.LOG.info("AIRPORT survey, item, manual override t={}, resumed t={}",takeover[0],t);
                l.removeBlock(other,false);
                rig.close(h);
            }
        });
    }
}
