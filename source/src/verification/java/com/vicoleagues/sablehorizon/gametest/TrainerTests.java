package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_training")
@PrefixGameTestTemplate(false)
public final class TrainerTests {
    private static void runway(ServerLevel level,BlockPos p,int left,int right,int length,boolean build){
        for(int x=(p.getX()-left)>>4;x<=(p.getX()+right)>>4;x++)for(int z=(p.getZ()-length)>>4;z<=(p.getZ()+165)>>4;z++){
            level.setChunkForced(x,z,build);
            if(build)level.getChunk(x,z);
        }
        if(build)for(var at:BlockPos.betweenClosed(p.offset(-left,-3,-length),p.offset(right,-3,165)))
            level.setBlock(at,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
    }
    private static void log(int t,BlockPos origin,ServerSubLevel sub,CockpitControl cab,int stick){
        var drive=cab.airplane();var d=drive.dynamics();
        var pose=sub.logicalPose();
        var p=pose.transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
        var v=RigidBodyHandle.of(sub).getLinearVelocity(new Vector3d());
        SableHorizon.LOG.info(String.format(Locale.ROOT,
                "TRIAL t=%d keys=%d xyz=%.2f,%.2f,%.2f v=%.2f,%.2f,%.2f air=%.2f pitch=%.2f roll=%.2f yaw=%.2f alpha=%.2f lift=%.1f thrust=%.0f gear=%d",
                t,stick,p.x-origin.getX()-.5,p.y-origin.getY(),p.z-origin.getZ()-.5,
                v.x,v.y,v.z,d.speed(),Math.toDegrees(d.pitch()),Math.toDegrees(d.bank()),Math.toDegrees(d.heading()),
                Math.toDegrees(d.alpha()),d.lift(),drive.left()+drive.right(),d.contacts()));
    }
    private static final class Circuit {
        final BlockPos origin;
        final ServerSubLevel sub;
        final CockpitControl cab;
        final UUID session=UUID.randomUUID();
        int airborne=-1,landed=-1,cruise,glide;
        double rotationSpeed,cutHeight,flareHeight;
        double peak,bank,turn,touchSpeed,touchRate,previousRate,peakSpeed;
        Circuit(ServerLevel level,BlockPos origin){
            this.origin=origin;
            sub=Trainer.assemble(level,origin,Direction.NORTH,null);
            cab=(CockpitControl)NavigationService.cockpit(sub);
        }
        void step(GameTestHelper h,int index,int t){
            var drive=cab.airplane();var d=drive.dynamics();
            int keys=ManualCircuit.keys(t), percent=ManualCircuit.power(t);
            if(t>=20 && (t%4==0 || keys!=ManualCircuit.keys(t-1) || percent!=ManualCircuit.power(t-1))){
                cab.pilot(session,keys,Direction.NORTH);
                drive.setPowerLimit(session,percent);
            }
            if(t%10==0 && index==0)log(t,origin,sub,cab,keys);
            if(t<10)return;
            if(t==14){
                var m=sub.getMassTracker();
                SableHorizon.LOG.info("TRIAL mass={} parts={} rotate={}",m.getMass(),
                        NativeEngine.Layout.read(sub).parts().size(),d.rotateSpeed());
                h.assertTrue(d.gear()==3 && d.contacts()==3 && d.misaligned()==0,"Gear or alignment");
                h.assertTrue(d.wings()>0&&d.ailerons()>0&&d.elevators()>0&&d.rudders()>0,"Missing surface");
            }
            if(t==90)h.assertTrue(d.contacts()==3 && d.speed()>8 && drive.left()==200 && drive.right()==200,"Ground roll or thrust");
            if(t>90 && d.contacts()==0 && d.clearance()>.5 && airborne<0)airborne=t;
            if(airborne>=0 && landed<0){
                if(d.contacts()>0){landed=t;touchSpeed=d.speed();touchRate=previousRate;}
                peak=Math.max(peak,d.clearance());
                peakSpeed=Math.max(peakSpeed,d.speed());
                bank=Math.max(bank,Math.abs(Math.toDegrees(d.bank())));
                turn=Math.max(turn,Math.abs(Math.toDegrees(d.heading())));
                if(d.clearance()>5 && Math.abs(d.bank())<.06 && Math.abs(d.climb())<1 && d.speed()>11)cruise++;
                if(drive.left()+drive.right()==0 && d.speed()>8 && d.contacts()==0)glide++;
                h.assertTrue(!d.stalled() && Double.isFinite(d.speed()) && Double.isFinite(d.clearance()),"Stall or invalid data at "+t);
            }
            previousRate=d.climb();
            if(t!=ManualCircuit.FINISH)return;
            var point=sub.logicalPose().transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
            double miss=Math.abs(point.x-origin.getX()-.5-128);
            SableHorizon.LOG.info(String.format(Locale.ROOT,
                    "AIRTEST circuit=%d takeoff=%d landing=%d peak=%.2f m peakSpeed=%.2f m/s bank=%.1f turn=%.1f cruise=%d glide=%d touchSpeed=%.2f touchRate=%.2f offset=%.2f stopped=%.3f wheels=%d",
                    index+1,airborne,landed,peak,peakSpeed,bank,turn,cruise,glide,touchSpeed,touchRate,miss,d.speed(),d.contacts()));
            h.assertTrue(airborne>90 && airborne<180 && peak>9 && bank>15 && turn>165,"Did not complete takeoff and turn");
            h.assertTrue(cruise>=20 && glide>=16 && landed>700 && landed<810 && touchSpeed>6 && touchRate>-3,"Cruise, glide, or touchdown missed");
            h.assertTrue(miss<12 && d.speed()<.05 && d.contacts()==3 && Math.abs(d.bank())<.03 && Math.abs(d.pitch())<.03,"Did not park on second runway");
            cab.stopPilot(session);
        }
    }
    /** Three different timings for a first lesson: W, short Space, S and a short flare. */
    @GameTest(template="empty",timeoutTicks=610)
    public static void runwayLesson(GameTestHelper h){
        var level=h.getLevel();
        var origin=new BlockPos(10504,174,9928);
        runway(level,origin,12,72,266,true);
        Circuit[] flights={new Circuit(level,origin),new Circuit(level,origin.east(28)),new Circuit(level,origin.east(56))};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            for(int i=0;i<flights.length;i++){
                var c=flights[i];
                int start=114+i*6,cut=150+9*i;
                int keys=t<20?0:(t<cut?1:2);
                int flare=194+i*19;
                if(t>=start && t<start+10+2*i || t>=flare && t<flare+18)keys|=32;
                if(t>=20 && (t%4==0 || t==start || t==start+10+2*i || t==cut || t==flare || t==flare+18))
                    c.cab.pilot(c.session,keys,Direction.NORTH);
                var d=c.cab.airplane().dynamics();
                if(t==start)c.rotationSpeed=d.speed();
                if(t==cut)c.cutHeight=d.clearance();
                if(t==flare)c.flareHeight=d.clearance();
                if(i==1 && t>=120 && t<=340 && t%20==0)SableHorizon.LOG.info(
                        String.format(Locale.ROOT,"LESSON t=%d speed=%.2f height=%.2f climb=%.2f pitch=%.2f gear=%d",
                                t,d.speed(),d.clearance(),d.climb(),Math.toDegrees(d.pitch()),d.contacts()));
                if(t>=start && d.clearance()>.5 && d.contacts()==0 && c.airborne<0)c.airborne=t;
                if(c.airborne>=0 && c.landed<0){
                    if(d.contacts()>0){c.landed=t;c.touchSpeed=d.speed();c.touchRate=c.previousRate;}
                    c.peak=Math.max(c.peak,d.clearance());
                    if(!c.cab.airplane().powered() && d.contacts()==0)c.glide++;
                    h.assertTrue(!d.stalled(),"Straight lesson stalled at "+i+"/"+t);
                }
                c.previousRate=d.climb();
                if(t==500){
                    var p=c.sub.logicalPose().transformPosition(new Vector3d(c.sub.getMassTracker().getCenterOfMass()));
                    double distance=c.origin.getZ()+1.63-p.z;
                    SableHorizon.LOG.info(String.format(Locale.ROOT,
                        "AIRTEST lesson=%d rotate=%d duration=%d cut=%d air=%.2f cutHeight=%.2f flareHeight=%.2f peak=%.2f glide=%d landing=%d speed=%.2f rate=%.2f stopDist=%.2f stopped=%.3f",
                        i+1,start,10+i*2,cut,c.rotationSpeed,c.cutHeight,c.flareHeight,c.peak,c.glide,c.landed,c.touchSpeed,c.touchRate,distance,d.speed()));
                    h.assertTrue(c.peak>1 && c.glide>15 && c.touchRate>-3 && c.landed>cut && d.speed()<.05 && d.contacts()==3
                            && distance<150 && Math.abs(p.x-c.origin.getX()-.5)<4,"Straight lesson missed "+i);
                    c.cab.stopPilot(c.session);
                }
            }
            if(t==500){
                runway(level,origin,12,72,266,false);
                h.succeed();
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=2650)
    public static void repeatedManualFlight(GameTestHelper h){
        var level=h.getLevel();var origin=new BlockPos(10504,174,10504);
        runway(level,origin,22,232,225,true);
        var circuits=new Circuit[3];
        h.onEachTick(()->{
            int tick=(int)h.getTick();
            int index=tick/860,t=tick%860;
            if(index>=3)return;
            if(t==0)circuits[index]=new Circuit(level,origin.east(index*28));
            circuits[index].step(h,index,t);
            if(t==ManualCircuit.FINISH && index==2){
                runway(level,origin,22,232,225,false);
                h.succeed();
            }
        });
    }
}
