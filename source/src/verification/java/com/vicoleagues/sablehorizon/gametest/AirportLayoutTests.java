package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.Trainer;
import com.vicoleagues.sablehorizon.airport.*;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_airport")
@PrefixGameTestTemplate(false)
public final class AirportLayoutTests {
    @GameTest(template="empty",timeoutTicks=100,batch="terminal")
    public static void widthAndLegacy(GameTestHelper h){
        var p=new BlockPos(-21300,170,12600);
        var origin=new Runway(p,p.east(240));
        var q=p.south(450);
        var old=origin.save();old.remove("Width");old.remove("Layout");
        h.assertTrue(origin.equals(Runway.load(old)) && origin.equals(Runway.parse(p,p.east(240),"84,64,280,144")),"legacy layout");
        for(String invalid:List.of("84,64,280,144,18,1","84,64,280,144,63,0","84,64,280,144,23,1,85,5",
                "84,64,280,144,23,2,140,20","84,64,280,144,23,3","84,64,280,144,23,2,155")){
            try{Runway.parse(p,p.east(240),invalid);h.fail("accepted "+invalid);}catch(IllegalArgumentException expected){}
        }
        var r=new AirportTests.Rig(h,origin,new Runway(q,q.west(240),84,-56,280,-144,15,0,List.of()));
        h.runAtTickTime(25,()->{
            try{r.bind();h.fail("ignored destination width");}
            catch(IllegalStateException expected){h.assertTrue(expected.getMessage().contains("机宽 17"),expected.getMessage());}
            h.assertTrue(!NavigationData.get(r.l).bindings.containsKey(r.sub.getUniqueId()),"leaked failed binding");
            SableHorizon.LOG.info("AIRPORT legacy, width and guide limits");
            r.close(h);
        });
    }

    @GameTest(template="empty",timeoutTicks=14500,batch="terminal")
    public static void reverseAndReturn(GameTestHelper h){
        var p=new BlockPos(21400,170,-13600);
        var q=p.offset(450,0,-352);
        var a=Runway.parse(p,p.north(288),"108,64,280,144,31,1,82,6,162,-12");
        var b=Runway.parse(q,q.south(240),"84,64,280,144,23,2,140,-12");
        h.assertTrue(a.equals(Runway.parse(a.start(),a.end(),a.encode())) && b.equals(Runway.load(b.save())),"lost guide");
        h.assertTrue(a.alternate().direction()==a.direction() && b.alternate().direction()!=b.direction(),"wrong heading");
        for(var layout:List.of(a,b))for(var arm:List.of(layout.primary(),layout.alternate()))
            for(int s=arm.entry();s<=arm.exit();s++){
                var point=arm.point(s,(int)Math.round(arm.taxi(s)));
                h.assertTrue(layout.pavement((int)layout.along(point.getX()+.5,point.getZ()+.5),
                        (int)layout.right(point.getX()+.5,point.getZ()+.5)),"guide off surface");
            }
        var r=new AirportTests.Rig(h,a,b);
        var speed=new AirportTests.TaxiSpeed();
        var parked=Trainer.assemble(r.l,b.pad().above(3),b.direction().getOpposite(),null);
        var data=NavigationData.get(r.l);
        boolean[] events=new boolean[4];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<25)return;
            if(t==25){
                r.bind();
                var route=new NavigationRoute(List.of(new NavigationRoute.Stop(r.from.id(),28),
                        new NavigationRoute.Stop(r.to.id(),12000,false,true,null,null)),a.floor()+34,16,5);
                NavigationService.bind(r.l,parked,UUID.randomUUID(),UUID.randomUUID(),route);
                r.lever(r.from,true);
            }
            var waiting=data.bindings.get(parked.getUniqueId());
            speed.sample(h,r);
            var f=r.binding.airline;
            var arm=f.field();
            h.assertTrue(!waiting.stopped() && waiting.berth==null,"parked aircraft grabbed clearance");
            h.assertTrue(!r.binding.stopped() && f.aborts()==0,"lost control or approach");
            if(t%200==0){
                var pos=r.sub.logicalPose().transformPosition(new Vector3d(r.sub.getMassTracker().getCenterOfMass()));
                SableHorizon.LOG.info("BAY {} {} {} legs={} stand={} error={} t={} heading={}",t,f.phase(),f.reason(),f.legs(),
                        b.side(arm),r.binding.error,arm.right(pos.x,pos.z),Math.toDegrees(r.drive.dynamics().heading()));
            }
            if(f.phase()==AirlineFlight.Phase.TAXI_IN || f.phase()==AirlineFlight.Phase.TAXI_OUT){
                var pos=r.sub.logicalPose().transformPosition(new Vector3d(r.sub.getMassTracker().getCenterOfMass()));
                double s=arm.along(pos.x,pos.z),offset=arm.right(pos.x,pos.z);
                if(b.side(arm)==1 && Math.abs(s-140)<1){
                    h.assertTrue(Math.abs(offset-52)<2.4,"missed curved taxi line "+offset);
                    events[0]=true;
                }
                if(a.side(arm)==0 && Math.abs(s-82)<1){
                    h.assertTrue(Math.abs(offset-70)<2.4,"missed departure guide "+offset);
                    events[1]=true;
                }
            }
            if(f.legs()==1 && f.phase()==AirlineFlight.Phase.STAND && r.binding.stable>=20 && !events[2]){
                var tag=new CompoundTag();
                RunwayTraffic.describeStands(r.l,data,r.to,tag);
                h.assertTrue("DOCKED".equals(tag.getString("StandA")) && "DOCKED".equals(tag.getString("StandB")),"not docked "+tag);
                h.assertTrue(b.side(arm)==1 && AirlineFlight.load(f.save()).field().equals(arm),"B lost across save");
                NavigationService.pause(r.l,r.binding.vehicle,true);
                NavigationService.pause(r.l,r.binding.vehicle,false);
                h.assertTrue(f.field().equals(arm),"B lost on resume");
                events[2]=true;
                r.lever(r.to,true);
            }
            if(!events[3] && f.legs()==1 && f.phase()==AirlineFlight.Phase.ROLL && b.side(arm)==1){
                events[3]=true;
                r.lever(r.to,false);
            }
            if(f.legs()==2 && r.binding.stable>=20){
                speed.verify(h,true);
                h.assertTrue(events[0] && events[1] && events[2] && events[3] && a.side(arm)==0,"missing reverse departure or guide");
                NavigationService.unbind(r.l,parked.getUniqueId());
                SableHorizon.LOG.info("AIRPORT dual stands, guided taxi, reverse landing and departure, resume, round trip");
                r.close(h);
            }
        });
    }
}
