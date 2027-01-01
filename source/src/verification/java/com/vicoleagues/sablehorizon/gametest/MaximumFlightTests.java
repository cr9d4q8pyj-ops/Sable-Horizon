package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.airport.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;

@GameTestHolder("sablehorizon_velocity")
@PrefixGameTestTemplate(false)
public final class MaximumFlightTests {
    @GameTest(template="empty")
    public static void settingAndEnvelope(GameTestHelper h){
        for(double acceleration:new double[]{.1,1,5,12,32})for(double velocity:new double[]{0,6,27,68,147,195}){
            double length=AirshipSpeed.distance(velocity,acceleration);
            h.assertTrue(Math.abs(AirshipSpeed.safe(length,acceleration)-velocity)<1.e-6,"stopping profile");
            h.assertTrue(AirshipSpeed.horizon(3,velocity,acceleration)>=length,"reduced command hid braking distance");
        }
        h.assertTrue(AirshipSpeed.command(FlightLimits.UNLIMITED,130,5)>130
                && AirshipSpeed.command(121.5,130,5)==121.5,"airship request");
        for(String value:List.of("-1","-2","0","Infinity","NaN","10000","M","MAXX")){
            try{FlightLimits.parse(value);h.fail("invalid input "+value);}catch(NumberFormatException expected){}
        }
        h.assertTrue(FlightLimits.parse("max")==FlightLimits.UNLIMITED
                && FlightLimits.display(FlightLimits.UNLIMITED).equals("MAX")
                && FlightLimits.parse("148.5")==148.5,"input and display");
        var stop=new NavigationRoute.Stop(UUID.randomUUID(),0,true,false,null,FlightLimits.UNLIMITED);
        var other=new NavigationRoute.Stop(UUID.randomUUID(),20,false,false,null,158.);
        var route=new NavigationRoute(List.of(stop,other),203,FlightLimits.UNLIMITED,16);
        h.assertTrue(route.equals(NavigationRoute.load(route.save())),"cruise mode or leg cap changed");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=620,batch="pilot_max")
    public static void pilotCruise(GameTestHelper h){
        var r=new AssistTests.Rig(h,27392,144,1280);
        double[] peak={0},dip={1.e6},home={0};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<15)return;
            r.command(0);
            if(t==15)AssistTests.launch(r,230,-2,0,0,-20);
            if(t==17)r.mode(com.vicoleagues.sablehorizon.aero.FlightAssist.CRUISE);
            if(t==25)r.delta(3,1);
            if(t==245 || t==337)for(int i=0;i<9;i++)r.delta(2,t==245?1:-1);
            if(t%20==0)r.log("pilot-max",t);
            if(t>=30 && t<485){
                var d=r.d;
                h.assertTrue(r.assist.unlimited() && Double.isFinite(r.assist.targetSpeed())
                        && !d.stalled() && Math.abs(d.worldY()-230)<9 && Math.abs(d.bank())<.65,"unstable pilot t="+t);
                if(t<245)peak[0]=Math.max(peak[0],d.speed());
                else if(t<358)dip[0]=Math.min(dip[0],d.speed());
                else home[0]=Math.max(home[0],d.speed());
                if(t==239)h.assertTrue(!r.assist.lowPower() && r.assist.power()>.95,"unexpected throttle or warning");
            }
            if(t==485){
                SableHorizon.LOG.info("MAX_PILOT peak={} turn={} recovery={}",peak[0],dip[0],home[0]);
                h.assertTrue(peak[0]>25 && dip[0]+2<peak[0] && home[0]>dip[0]+2,"turn regulation");
                r.delta(0,-1);
                h.assertTrue(!r.assist.unlimited() && Math.abs(r.assist.targetSpeed()-r.d.speed()+1)<.01,"step from measured");
            }
            if(t==500){
                r.delta(3,1);r.delta(3,-1);
                h.assertTrue(!r.assist.unlimited() && Math.abs(r.assist.targetSpeed()-r.d.speed())<.01,"recapture");
                r.mode(com.vicoleagues.sablehorizon.aero.FlightAssist.MANUAL);
                h.assertTrue(!r.assist.unlimited(),"sticky authority");
                r.close(h);
            }
        });
    }

    @GameTest(template="empty",timeoutTicks=22500,batch="free_plane")
    public static void longTurnAndReturn(GameTestHelper h){
        testTurn(h,40);
    }
    @GameTest(template="empty",timeoutTicks=22500,batch="free_power")
    public static void highPowerReturn(GameTestHelper h){
        testTurn(h,160);
    }
    private static void testTurn(GameTestHelper h,int rpm){
        var p=new BlockPos(rpm==40?32128:24512,170,27520);
        var fix=p.north(2600);
        var q=fix.east(1950);
        var r=new AirportTests.Rig(h,new Runway(p,p.north(240)),new Runway(q,q.east(240)));
        var data=NavigationData.get(r.l);
        var waypoint=new NavigationData.Station(UUID.randomUUID(),r.from.dimension(),fix,"L");
        data.station(waypoint);
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(r.from.id(),30,false,false,null,90.),
                new NavigationRoute.Stop(waypoint.id(),0,true,false,null,null),new NavigationRoute.Stop(r.to.id(),30)),
                p.getY()+34,FlightLimits.UNLIMITED,5);
        double[] peak={0,0,0},command={0,0,0},turn={0},approach={0},minRange={Double.POSITIVE_INFINITY};
        int[] earlier={0};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                if(rpm!=40)for(var holder:r.sub.getPlot().getLoadedChunks())
                    for(var be:holder.getChunk().getBlockEntities().values())
                        if(be instanceof com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity motor)motor.generatedSpeed.setValue(rpm);
                NavigationService.bind(r.l,r.sub,UUID.randomUUID(),UUID.randomUUID(),route);
                r.binding=data.bindings.get(r.sub.getUniqueId());
            }
            var d=r.drive.dynamics();var f=r.binding.airline;
            r.sample(h,t);
            int next=r.binding.next;
            if(f.phase()==CRUISE){
                peak[next]=Math.max(peak[next],d.speed());
                command[next]=Math.max(command[next],r.drive.director().targetSpeed());
                if(next==1){
                    var pos=r.sub.logicalPose().transformPosition(new Vector3d(r.sub.getMassTracker().getCenterOfMass()));
                    minRange[0]=Math.min(minRange[0],Math.hypot(pos.x-fix.getX()-.5,pos.z-fix.getZ()-.5));
                }
                if(earlier[0]==1 && next==2)turn[0]=d.speed();
                h.assertTrue(Double.isFinite(d.speed()) && !d.stalled(),"stall or non-finite airspeed");
            }
            if(f.phase()==FINAL)approach[0]=Math.max(approach[0],d.speed());
            earlier[0]=next;
            if(f.legs()>=2 && r.binding.stable>=20 && r.binding.waited>=4){
                SableHorizon.LOG.info("MAX_PLANE rpm={} peak={} commands={} gate={} gateDistance={} final={} parked={} aborts={} ticks={}",rpm,
                        Arrays.toString(peak),Arrays.toString(command),turn[0],minRange[0],approach[0],r.binding.error,f.aborts(),t);
                h.assertTrue(f.aborts()==0 && r.signal(r.from) && !r.signal(r.to) && d.speed()<.15,"arrival or parking");
                h.assertTrue(peak[1]>(rpm==40?20:64) && turn[0]>10 && turn[0]<peak[1]-.7 && approach[0]<19
                        && minRange[0]<91,"missed turn or no slowdown");
                data.removeStation(waypoint.id());
                r.close(h);
            }
        });
    }
}
