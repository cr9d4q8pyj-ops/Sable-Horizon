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

@GameTestHolder("sablehorizon_airport")
@PrefixGameTestTemplate(false)
public final class AirportTests {
    static final class Rig {
        final ServerLevel l;
        final Runway a,b;
        final NavigationData.Station from,to;
        final Set<ChunkPos> chunks=new LinkedHashSet<>();
        final ServerSubLevel sub;
        final AirplaneDrive drive;
        NavigationData.Binding binding;
        String previous="";
        Rig(GameTestHelper h,int x){
            this(h,new BlockPos(x,170,x>10000?16000:0));
        }
        Rig(GameTestHelper h,BlockPos start){
            this(h,new Runway(start,start.north(240)),new Runway(start.offset(432,0,-352),start.offset(432,0,-112)));
        }
        Rig(GameTestHelper h,Runway origin,Runway destination){
            l=h.getLevel();
            a=origin;b=destination;
            from=build(a,"A");to=build(b,"B");
            sub=Trainer.assemble(l,a.pad().above(3),a.direction().getOpposite(),null);
            drive=((CockpitControl)NavigationService.cockpit(sub)).airplane();
        }
        NavigationData.Station build(Runway r,String name){
            var p=r.point(r.stand(),r.hand()>0?r.maxRight()+3:r.minRight()-3).above(2);
            for(int i=0;i<=r.length();i++)for(int j=r.minRight()-3;j<=r.maxRight()+3;j++){
                var col=r.point(i,j);
                if(!r.pavement(i,j) && !col.equals(p.below(2)))continue;
                var chunk=new ChunkPos(col);
                if(chunks.add(chunk)){l.setChunkForced(chunk.x,chunk.z,true);l.getChunk(chunk.x,chunk.z);}
                l.setBlock(col,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
            }
            l.setBlockAndUpdate(p.below(),Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE,AttachFace.FLOOR));
            l.setBlockAndUpdate(p,CockpitContent.STATION.get().defaultBlockState());
            var be=(MachineInfoBlockEntity)l.getBlockEntity(p);
            be.rename(name);be.changeMode("airplane");be.configureRunway(r);
            return be.station();
        }
        void lever(NavigationData.Station station,boolean on){
            var p=station.pos().below();
            l.setBlockAndUpdate(p,l.getBlockState(p).setValue(LeverBlock.POWERED,on));
        }
        boolean signal(NavigationData.Station station){
            return l.getBlockState(station.pos()).getValue(VehicleStationBlock.POWERED);
        }
        void bind(){
            var route=new NavigationRoute(List.of(new NavigationRoute.Stop(from.id(),28,false,true,null,null),new NavigationRoute.Stop(to.id(),28,false,true,null,null)),Math.max(a.floor(),b.floor())+34,16,5);
            NavigationService.bind(l,sub,UUID.randomUUID(),UUID.randomUUID(),route);
            binding=NavigationData.get(l).bindings.get(sub.getUniqueId());
        }
        void sample(GameTestHelper h,int tick){
            var f=binding.airline;
            var r=f.field();
            var d=drive.dynamics();
            var a=drive.director();
            var p=sub.logicalPose().transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
            String status=f.phase()+"/"+f.reason();
            if(!previous.equals(status) || tick%60==0 || tick%4==0 && f.legs()==0 && (f.phase()==FLARE || f.phase()==BRAKE && d.speed()>8))SableHorizon.LOG.info(String.format(Locale.ROOT,
                    "AIRLINE %d %d %s %s s=%.2f t=%.2f y=%.2f v=%.2f climb=%.2f head=%.1f bank=%.1f pitch=%.1f wheel=%d yaw=%.2f pitchIn=%.2f power=%.2f th=%.1f ty=%.2f ref=%.2f abort=%d",
                    tick,f.legs(),r.designator(),status,r.along(p.x,p.z),r.right(p.x,p.z),p.y-r.floor()-d.wheelOffset(),d.speed(),
                    d.climb(),Math.toDegrees(d.heading()),Math.toDegrees(d.bank()),Math.toDegrees(d.pitch()),d.contacts(),
                    a.yaw(),a.pitch(),a.power(),Math.toDegrees(a.targetHeading()),a.targetY(),d.rotateSpeed(),f.aborts()));
            previous=status;
            h.assertTrue(!binding.stopped(),"fault: "+binding.fault);
            h.assertTrue(p.y>r.floor()-2 && Math.abs(d.bank())<1.3,"aircraft left pavement");
        }
        void close(GameTestHelper h){
            NavigationService.unbind(l,sub.getUniqueId());
            for(var chunk:chunks)l.setChunkForced(chunk.x,chunk.z,false);
            h.succeed();
        }
    }
    @GameTest(template="empty",timeoutTicks=15000)
    public static void runwayIncursion(GameTestHelper h){
        var r=new Rig(h,-1800);
        var obstacle=r.b.point(85,0).above();
        var hole=r.a.point(82,7);
        int[] events=new int[6];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25)r.bind();
            r.sample(h,t);
            var f=r.binding.airline;
            if(t==85){r.l.removeBlock(hole,false);r.lever(r.from,true);}
            if(t==100){
                h.assertTrue(f.reason().equals("BLOCKED")&&r.binding.berth==null&&r.signal(r.from),"gap did not block");
                var report=new net.minecraft.nbt.CompoundTag();
                f.describe(report,NavigationData.get(r.l),r.binding);
                h.assertTrue(BlockPos.of(report.getLong("RunwayIssue")).equals(hole),"wrong gap address");
                var view=new net.minecraft.nbt.CompoundTag();view.put("Runway",r.a.save());
                new RunwayTraffic.Survey().report(r.l,view);
                h.assertTrue(view.getString("Pavement").equals("BLOCKED") && BlockPos.of(view.getLong("RunwayIssue")).equals(hole),"bad station report");
                r.l.setBlockAndUpdate(hole,Blocks.GRAY_CONCRETE.defaultBlockState());
            }
            if(t==165)r.lever(r.from,false);
            if(t==210){
                h.assertTrue(f.phase()==TAXI_OUT && f.reason().equals("SIGNAL") && r.drive.dynamics().speed()<.1,"ignored lever off");
                r.lever(r.from,true);
            }
            if(f.phase()==ROLL && events[0]==0){events[0]=t;r.lever(r.from,false);}
            if(f.phase()==CLIMB && events[1]==0){
                h.assertTrue(t>events[0]+30 && !DepartureSignal.powered(r.l,r.from),"aborted committed roll");
                events[1]=t;
            }
            if(f.phase()==FINAL && events[2]==0){
                h.assertTrue(r.to.id().equals(r.binding.berth),"no landing clearance");
                r.l.setBlockAndUpdate(obstacle,Blocks.IRON_BLOCK.defaultBlockState());
                events[2]=t;
            }
            if(f.phase()==GO_AROUND && events[3]==0){
                h.assertTrue(f.reason().equals("BLOCKED") && r.binding.berth==null && r.drive.dynamics().speed()>12,"failed go around");
                var report=new net.minecraft.nbt.CompoundTag();
                f.describe(report,NavigationData.get(r.l),r.binding);
                h.assertTrue(BlockPos.of(report.getLong("RunwayIssue")).equals(obstacle),"wrong obstruction address");
                events[3]=t;
            }
            if(events[3]>0 && f.phase()==ORBIT && events[4]==0){
                h.assertTrue(f.reason().equals("BLOCKED"),"did not wait outside occupied airport");
                events[4]=t;
            }
            if(events[4]>0 && t==events[4]+600){
                h.assertTrue(f.phase()==ORBIT && r.drive.dynamics().speed()>12 && !r.signal(r.to),"premature approach");
                r.l.removeBlock(obstacle,false);
                events[5]=t;
            }
            if(f.legs()==1 && r.signal(r.to)){
                h.assertTrue(Arrays.stream(events).allMatch(i->i>0) && f.aborts()==1,"incomplete test");
                SableHorizon.LOG.info("AIRPORT incursion {} landing={}",Arrays.toString(events),t);
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=4100,batch="dispatch")
    public static void rejectedTakeoff(GameTestHelper h){
        var r=new Rig(h,-7300);
        var block=r.a.point(105,1).above();
        int[] events=new int[4];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                r.bind();r.lever(r.from,true);
                var motors=NativeEngine.Layout.read(r.sub).engines();
                h.assertTrue(!motors.isEmpty(),"test needs live native motors");
                for(var pos:motors)EngineControlState.enabled(NavigationAccess.entity(r.l,pos),false);
            }
            var f=r.binding.airline;
            if(t==103){
                h.assertTrue(f.phase()==STAND && f.reason().equals("POWER") && r.binding.berth==null && r.signal(r.from),
                        "no-thrust aircraft holding reservation: "+f.phase()+"/"+f.reason());
                for(var pos:NativeEngine.Layout.read(r.sub).engines())EngineControlState.enabled(NavigationAccess.entity(r.l,pos),true);
                events[0]=t;
            }
            if(f.phase()==ROLL && events[1]==0){
                r.l.setBlockAndUpdate(block,Blocks.STONE.defaultBlockState());
                events[1]=t;
            }
            if(f.phase()==REJECTED && events[2]==0){
                h.assertTrue(f.reason().equals("BLOCKED") && t-events[1]<=9,"late rejection");
                events[2]=t;
                r.l.removeBlock(block,false);
            }
            if(events[2]>0 && t>events[2]+90){
                var restored=AirlineFlight.load(f.save());
                h.assertTrue(restored.phase()==REJECTED && "BLOCKED".equals(restored.reason()) && r.binding.berth==null
                        && r.drive.dynamics().speed()<.05 && r.drive.dynamics().braking() && !r.signal(r.from),"unsafe restart");
                NavigationService.pause(r.l,r.binding.vehicle,true);
                try{NavigationService.pause(r.l,r.binding.vehicle,false);h.fail("restarted mid runway");}
                catch(IllegalStateException expected){}
                events[3]=t;
                SableHorizon.LOG.info("AIRPORT power restored, rejected roll, no restart {}",Arrays.toString(events));
                r.close(h);
            }
        });
    }
    /** Observe horizontal velocity of the actual loaded rigid body for a full
     * second. A brief peak or a change to just the requested speed cannot pass. */
    static final class TaxiSpeed {
        private final int[] consecutive=new int[2], longest=new int[2];
        private final double[] peak=new double[2];
        private double turnPeak;
        void sample(GameTestHelper h,Rig rig){
            var f=rig.binding.airline;
            var phase=f.phase();
            var d=rig.drive.dynamics();
            double ground=Math.sqrt(Math.max(0,d.speed()*d.speed()-d.climb()*d.climb()));
            if(phase==ENTRY || phase==EXIT || phase==LINE_UP){
                turnPeak=Math.max(turnPeak,ground);
                h.assertTrue(ground<3.3,"excess speed into "+phase+": "+ground);
            }
            int leg=phase==TAXI_OUT?0:phase==TAXI_IN?1:-1;
            if(leg<0){
                consecutive[0]=consecutive[1]=0;
                return;
            }
            double target=rig.drive.director().targetSpeed();
            h.assertTrue(ground<5.95 && target<=5.62,"taxi overspeed "+ground+" target="+target);
            peak[leg]=Math.max(peak[leg],ground);
            boolean stable=d.nativeContacts()>=2 && Math.abs(target-5.61)<.01 && Math.abs(ground-5.61)<.18;
            consecutive[leg]=stable?consecutive[leg]+1:0;
            longest[leg]=Math.max(longest[leg],consecutive[leg]);
        }
        void verify(GameTestHelper h,boolean guided){
            SableHorizon.LOG.info("TAXI measured guided={} out={} in={} turn={} sprintTicks={}/{}",
                    guided,peak[0],peak[1],turnPeak,longest[0],longest[1]);
            h.assertTrue(longest[0]>=20 && longest[1]>=20 && turnPeak>2,
                    "taxi did not settle near sprint speed, guided="+guided+" ticks="+Arrays.toString(longest));
        }
    }
    @GameTest(template="empty",timeoutTicks=42000)
    public static void circuit(GameTestHelper h){
        var r=new Rig(h,400);
        var speed=new TaxiSpeed();
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25)r.bind();
            if(t==90){
                h.assertTrue(r.binding.airline.reason().equals("SIGNAL") && r.signal(r.from) && !r.signal(r.to),"no standby/dock power");
                r.lever(r.from,true);r.lever(r.to,true);
            }
            r.sample(h,t);
            speed.sample(h,r);
            h.assertTrue(r.binding.airline.aborts()==0,"unexpected go around");
            if(r.binding.airline.phase()!=STAND && r.binding.airline.phase()!=TAXI_OUT)
                h.assertTrue(!r.signal(r.from)&&!r.signal(r.to),"premature station output");
            if(r.binding.airline.legs()>=6 && r.binding.stable>=20 && r.binding.waited>=4){
                h.assertTrue(r.signal(r.from) && !r.signal(r.to),"missing final signal");
                speed.verify(h,false);
                SableHorizon.LOG.info("AIRPORT three circuits legs={} ticks={} error={} go_arounds={}",r.binding.airline.legs(),t,
                        r.binding.error,r.binding.airline.aborts());
                r.close(h);
            }
        });
    }
}
