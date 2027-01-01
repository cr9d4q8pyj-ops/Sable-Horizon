package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.*;
import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind.*;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_envelope")
@PrefixGameTestTemplate(false)
public final class EnvelopeAirportTests {
    private static void change(AirportTests.Rig r,Map<BlockPos,BlockState> save,int keep,boolean both){
        int cx=NavigationService.cockpit(r.sub).getBlockPos().getX();
        int[] n=new int[4];
        for(var part:new ArrayList<>(NativeEngine.Layout.read(r.sub).parts())){
            if(part.kind()!=WING && part.kind()!=AILERON)continue;
            boolean left=part.pos().getX()<cx;
            if(!both && left)continue;
            if(n[(left?2:0)+(part.kind()==WING?0:1)]++<keep)continue;
            save.putIfAbsent(part.pos(),r.l.getBlockState(part.pos()));
            r.l.setBlockAndUpdate(part.pos(),Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState());
        }
    }
    @GameTest(template="empty",timeoutTicks=320,batch="apron")
    public static void loading(GameTestHelper h){
        var r=new AirportTests.Rig(h,-28608);
        var save=new HashMap<BlockPos,BlockState>();
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){r.bind();change(r,save,0,false);r.lever(r.from,true);}
            var f=r.binding.airline;
            var d=r.drive.dynamics();
            if(t>50 && t<=210)h.assertTrue(f.phase()==STAND && r.binding.berth==null && !r.drive.powered() &&
                    d.speed()<.15,"Unsafe departure "+f.phase()+"/"+f.reason());
            if(t==100 || t==155 || t==210){
                String expected=t==100?"UNBALANCED":t==155?"WING_LOAD":"NO_WING";
                SableHorizon.LOG.info("LIMIT preflight {} expected={} ref={} wings={} flaps={} speed={}",f.reason(),expected,
                        d.rotateSpeed(),d.wings(),d.ailerons(),d.speed());
                h.assertTrue(f.reason().equals(expected),"preflight "+expected+" got "+f.reason());
                r.lever(r.from,false);
                save.forEach(r.l::setBlockAndUpdate);
            }
            if(t==108)change(r,save,2,true);
            if(t==165)change(r,save,0,true);
            if(t==115 || t==173 || t==221)r.lever(r.from,true);
            if(t==272){
                h.assertTrue(f.phase()==TAXI_OUT && r.drive.powered() && !d.unbalanced(),"Repair did not restore service");
                SableHorizon.LOG.info("LIMIT preflight repaired, resumed taxi");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=3100,batch="apron")
    public static void midair(GameTestHelper h){
        var r=new AirportTests.Rig(h,-29888);
        int[] lost={0};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){r.bind();r.lever(r.from,true);}
            var f=r.binding.airline;
            var d=r.drive.dynamics();
            if(lost[0]==0 && f.phase()==CLIMB && d.worldY()>r.a.floor()+14){
                change(r,new HashMap<>(),0,false);lost[0]=t;
            }
            if(lost[0]>0 && t-lost[0]==9){
                var loaded=AirlineFlight.load(f.save());
                h.assertTrue(loaded.phase()==EMERGENCY && loaded.reason().equals("UNBALANCED")
                        && d.unbalanced() && !r.drive.powered() && r.binding.berth==null && r.drive.director().targetSpeed()==0,
                        "Powered route after wing loss "+f.phase()+"/"+f.reason());
                SableHorizon.LOG.info("LIMIT midair wing lost, thrust idle, berth released, warning restored");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=3200,batch="traffic")
    public static void crossing(GameTestHelper h){
        var r=new AirportTests.Rig(h,-31360);
        var cab=NavigationService.cockpit(r.sub).getBlockPos();
        var aisle=cab.north(7);
        var passenger=new FakePlayer(r.l,new GameProfile(UUID.randomUUID(),"Aisle"));
        var crossing=new FakePlayer(r.l,new GameProfile(UUID.randomUUID(),"Crossing"));
        int[] roll={0};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                r.bind();
                r.l.setBlockAndUpdate(aisle.above(4),Blocks.WHITE_CONCRETE.defaultBlockState());
                passenger.setGameMode(GameType.SURVIVAL);
                r.lever(r.from,true);
            }
            var f=r.binding.airline;
            if(f.phase()==ROLL)roll[0]++;
            int i=roll[0];
            if(t>=35 && i<38){
                double y=i>10 && i<23?1.16*Math.sin((i-10)*Math.PI/13):i>27?.25:0;
                var feet=r.sub.logicalPose().transformPosition(new Vector3d(aisle.getX()+.5,aisle.getY()+1+y,aisle.getZ()+.5));
                passenger.setPos(feet.x,feet.y,feet.z);
                if(t==35)r.l.addNewPlayer(passenger);
                h.assertTrue(AircraftOccupants.aboard(r.l,r.sub,passenger),"Cabin contact lost, height="+y);
                h.assertTrue(!"OCCUPIED".equals(f.reason()) && f.phase()!=REJECTED,"Passenger stopped departure");
            }
            if(i==38 && f.phase()==ROLL){
                crossing.setGameMode(GameType.SURVIVAL);
                crossing.setPos(r.a.point(130,0).above().getBottomCenter());
                r.l.addNewPlayer(crossing);
            }
            if(i>40)h.fail("Crossing ignored");
            if(f.phase()==REJECTED){
                h.assertTrue(i>=38 && f.reason().equals("OCCUPIED"),"Wrong reason for rejected takeoff "+i);
                NavigationService.pause(r.l,r.binding.vehicle,true);
                h.assertTrue(AirlineFlight.load(f.save()).reason().equals("OCCUPIED"),"Rejection reason cleared on pause");
                r.l.removePlayerImmediately(passenger,Entity.RemovalReason.DISCARDED);
                r.l.removePlayerImmediately(crossing,Entity.RemovalReason.DISCARDED);
                SableHorizon.LOG.info("LIMIT aisle passenger cleared, crossing rejected, pause retained reason");
                r.close(h);
            }
        });
    }
}
