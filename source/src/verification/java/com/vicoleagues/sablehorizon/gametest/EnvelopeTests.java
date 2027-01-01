package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import static com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind.*;
import static com.vicoleagues.sablehorizon.aero.FlightAssist.*;
import static com.vicoleagues.sablehorizon.gametest.AssistTests.*;

@GameTestHolder("sablehorizon_envelope")
@PrefixGameTestTemplate(false)
public final class EnvelopeTests {
    private static void check(GameTestHelper h,Rig r,String trial,int t){
        var d=r.d;
        var a=r.assist;
        double sum=d.speed()+d.climb()+d.forwardSpeed()+d.bank()+d.pitch()+d.heading()+d.alpha()
                +d.worldY()+d.lift()+d.rotateSpeed()+a.targetSpeed()+a.targetY()+a.targetHeading();
        h.assertTrue(Double.isFinite(sum) && d.speed()<100,"Unbounded "+trial+" t="+t+" speed="+d.speed());
        h.assertTrue(Math.abs(a.pitch())<=1 && Math.abs(a.roll())<=1 && Math.abs(a.yaw())<=1 &&
                a.power()>=0 && a.power()<=1 && r.drive.left()+r.drive.right()<=400.01,"Exceeded control limits "+trial);
        if(t%10==0 || t==24 || t==62 || t==82){
            SableHorizon.LOG.info(String.format(Locale.ROOT,
                    "LIMIT %s %d %.4f %.4f %.4f %.4f %.4f %.4f %.4f %.4f %.4f %.4f %d %d %d %d %d %d",
                    trial,t,d.speed(),d.worldY(),d.climb(),Math.toDegrees(d.bank()),Math.toDegrees(d.pitch()),
                    Math.toDegrees(d.alpha()),d.rotateSpeed(),a.power(),a.targetSpeed(),d.lift(),d.wings(),d.ailerons(),
                    a.mode(),a.damage(),a.protecting()?1:0,a.lowPower()?1:0));
        }
    }
    private static void modify(Rig r,int keepWings,int keepFlaps,boolean both){
        int[] count=new int[4];
        var list=new ArrayList<>(NativeEngine.Layout.read(r.sub).parts());
        list.sort(Comparator.comparingInt(p->Math.abs(p.pos().getX()-r.local.getX())));
        for(var part:list){
            boolean wing=part.kind()==WING;
            if(!wing && part.kind()!=AILERON)continue;
            boolean left=part.pos().getX()<r.local.getX();
            if(!both && left)continue;
            if(count[(left?2:0)+(wing?0:1)]++<(wing?keepWings:keepFlaps))continue;
            // Keep ballast and connectivity while removing the lifting surface.
            r.l.setBlockAndUpdate(part.pos(),Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState());
        }
    }
    @GameTest(template="empty",timeoutTicks=340,batch="envelope")
    public static void fast(GameTestHelper h){
        var r=new Rig(h,30256,32,1024);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<15)return;
            r.command(0);
            if(t==15)launch(r,230,-4.75,0,0,-64);
            if(t==17)r.mode(CRUISE);
            if(t==100)for(int i=0;i<32;i++)r.delta(0,-1);
            check(h,r,"fast",t);
            if(t==20)h.assertTrue(r.d.speed()>57 && r.assist.mode()==CRUISE,"Fast entry not exercised");
            if(t>=20)h.assertTrue(Math.abs(r.d.bank())<.12 && Math.abs(r.d.pitch())<.19 &&
                    Math.abs(r.d.worldY()-230)<6 && !r.d.stalled(),"Fast upset t="+t);
            if(t==90)h.assertTrue(r.assist.lowPower() && r.assist.power()>.99,"Unreachable speed warning missing");
            if(t==307){
                h.assertTrue(Math.abs(r.d.speed()-r.assist.targetSpeed())<.6 && !r.assist.lowPower(),"Speed reduction did not settle");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=258,batch="envelope")
    public static void slow(GameTestHelper h){
        var r=new Rig(h,30656,32,288);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<15)return;
            r.command(1);
            if(t==15){r.mode(ASSIST);launch(r,238,5,0,0,-6);}
            check(h,r,"slow",t);
            if(t==20){
                h.assertTrue(r.d.lowSpeed() && r.assist.protecting() && r.d.stalled(),"Slow entry not exercised");
                try{r.mode(CRUISE);h.fail("Cruise at stall");}catch(IllegalStateException expected){
                    h.assertTrue(expected.getMessage().endsWith("cruise_airborne"),"Wrong stall diagnosis");
                }
            }
            if(t>=20)h.assertTrue(r.d.worldY()>232 && r.d.pitch()>-.20 && Math.abs(r.d.bank())<.15,"Excess recovery dive");
            if(t==100)h.assertTrue(!r.assist.protecting() && r.d.forwardSpeed()>r.d.rotateSpeed() && r.d.climb()>0,"Did not recover");
            if(t==230)r.close(h);
        });
    }
    @GameTest(template="empty",timeoutTicks=455,batch="reduced")
    public static void few(GameTestHelper h){
        var r=new Rig(h,31056,32,544);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<15)return;
            r.command(0);
            if(t==15)modify(r,3,8,true);
            if(t==20)launch(r,230,-1,0,0,-22);
            if(t==24)r.mode(CRUISE);
            check(h,r,"few",t);
            if(t>=24)h.assertTrue(!r.d.unbalanced() && r.d.wings()==6 && r.d.ailerons()==16 &&
                    r.assist.mode()==CRUISE && Math.abs(r.d.bank())<.14 && Math.abs(r.d.worldY()-230)<3 &&
                    Math.abs(r.d.speed()-r.assist.targetSpeed())<1.1,"Balanced reduced-area cruise lost");
            if(t==420)r.close(h);
        });
    }
    private static void lost(GameTestHelper h,boolean both){
        var r=new Rig(h,both?31456:31856,48,192);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<15)return;
            r.command(0);
            if(t==15)launch(r,both?288:250,-2,0,0,-19);
            if(t==20)r.mode(CRUISE);
            if(t==60)modify(r,0,0,both);
            check(h,r,both?"bare":"half",t);
            if(t>=62){
                h.assertTrue(r.assist.mode()==ASSIST && (r.assist.damage()&3)==3 && !r.drive.powered() &&
                        r.d.unbalanced()!=both,"Asymmetric authority or cruise after damage");
                if(both)h.assertTrue(r.d.rotateSpeed()==0 && r.d.wings()+r.d.ailerons()==0,"Ghost lifting area");
            }
            if(t==65){
                try{r.mode(CRUISE);h.fail("Damaged cruise accepted");}catch(IllegalStateException expected){
                    h.assertTrue(expected.getMessage().endsWith("cruise_limited"),"Wrong wing diagnosis");
                }
            }
            if(t==140){
                h.assertTrue(r.d.climb()<-3 && r.d.worldY()<240,"Loss of lift concealed");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=168,batch="damage")
    public static void bare(GameTestHelper h){lost(h,true);}
    @GameTest(template="empty",timeoutTicks=168,batch="damage")
    public static void half(GameTestHelper h){lost(h,false);}
}
