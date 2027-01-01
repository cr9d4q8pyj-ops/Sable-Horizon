package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.aero.FlightAssist.*;

@GameTestHolder("sablehorizon_training")
@PrefixGameTestTemplate(false)
public final class AssistTests {
    static final class Rig {
        final ServerLevel l;
        final BlockPos pad,local;
        final ServerSubLevel sub;
        final CockpitControl cab;
        final AirplaneDrive drive;
        final AirframeDynamics d;
        final FlightAssist assist;
        final UUID pilot=UUID.randomUUID();
        final int width,length;
        Rig(GameTestHelper h,int x){
            this(h,x,x==15752?144:x==16776?96:16,x==15752?784:x==16776?400:x==20872?224:128);
        }
        Rig(GameTestHelper h,int x,int width,int length){
            this.width=width;
            this.length=length;
            l=h.getLevel();pad=new BlockPos(x,174,13000);
            for(int i=x-16;i<=x+width;i+=16)for(int z=-length;z<=16;z+=16){
                l.setChunkForced(i>>4,(13000+z)>>4,true);
                l.getChunk(i>>4,(13000+z)>>4);
            }
            for(var p:BlockPos.betweenClosed(pad.offset(-11,-3,-105),pad.offset(11,-3,13)))
                l.setBlock(p,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
            sub=Trainer.assemble(l,pad,Direction.NORTH,null);
            var be=NavigationService.cockpit(sub);
            cab=(CockpitControl)be;
            local=be.getBlockPos().subtract(Trainer.CAB);
            drive=cab.airplane();d=drive.dynamics();assist=drive.director();
        }
        void command(int mask){cab.pilot(pilot,mask,Direction.NORTH);}
        void mode(int m){drive.mode(pilot,m,l.getMinBuildHeight(),l.getMaxBuildHeight());}
        void delta(int axis,int step){drive.adjust(pilot,axis,step);}
        void log(String trial,int t){
            SableHorizon.LOG.info(String.format(Locale.ROOT,
                    "AUTO %s t=%d mode=%d v=%.2f y=%.2f h=%.2f pitch=%.2f bank=%.2f aoa=%.2f vz=%.2f thrust=%.1f roll=%.3f elev=%.3f rud=%.3f tv=%.2f ty=%.2f th=%.2f limit=%b protect=%b damage=%d",
                    trial,t,assist.mode(),d.speed(),d.worldY(),Math.toDegrees(d.heading()),Math.toDegrees(d.pitch()),Math.toDegrees(d.bank()),
                    Math.toDegrees(d.alpha()),d.climb(),drive.left()+drive.right(),assist.roll(),assist.pitch(),assist.yaw(),
                    assist.targetSpeed(),assist.targetY(),Math.toDegrees(assist.targetHeading()),assist.lowPower(),assist.protecting(),assist.damage()));
        }
        void close(GameTestHelper h){
            cab.stopPilot(pilot);
            int x=pad.getX();
            for(int i=x-16;i<=x+width;i+=16)for(int z=-length;z<=16;z+=16)l.setChunkForced(i>>4,(13000+z)>>4,false);
            h.succeed();
        }
    }

    @GameTest(template="empty",timeoutTicks=910)
    public static void cruiseTracking(GameTestHelper h){
        var r=new Rig(h,15752);
        double[] takeover=new double[4];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<20)return;
            if(t<=852 && t%2==0)r.command(t<204?(t>=120 && t<132?33:1):t>=690 && t<708?8|32:0);
            if(t==204)r.mode(CRUISE);
            if(t==300){
                r.delta(0,1);r.delta(1,1);
                for(int i=0;i<4;i++)r.delta(2,1);
            }
            if(t==499)h.assertTrue(Math.abs(Math.toDegrees(r.d.heading())-20)<2,"Right turn did not settle");
            if(t==500)for(int i=0;i<6;i++)r.delta(2,-1);
            if(t%20==0)r.log("track",t);
            if(t==685){
                h.assertTrue(r.assist.mode()==CRUISE,"Cruise disappeared");
                h.assertTrue(Math.abs(r.d.worldY()-r.assist.targetY())<1.2,"Height hold");
                h.assertTrue(Math.abs(r.d.speed()-r.assist.targetSpeed())<.6,"Speed hold");
                h.assertTrue(Math.abs(Math.toDegrees(r.d.heading()-r.assist.targetHeading()))<3,"Heading hold");
            }
            if(t==688){takeover[0]=r.assist.targetY();takeover[1]=r.assist.targetHeading();}
            if(t==708){takeover[2]=r.d.worldY();takeover[3]=r.d.heading();}
            if(t==700)h.assertTrue(r.assist.overriding() && r.assist.roll()==1 && r.assist.pitch()==1,"Manual axis takeover");
            if(t==718){
                // Do not assume every physics profile leaves the wheels at the
                // same height. Compare the held target to the release sample.
                double y=r.assist.targetY(),heading=r.assist.targetHeading();
                h.assertTrue(!r.assist.overriding() && r.assist.mode()==CRUISE
                        && y>takeover[0]+1 && heading<takeover[1]-Math.toRadians(1)
                        && Math.abs(y-takeover[2])<.12 && Math.abs(heading-takeover[3])<Math.toRadians(.25),
                        "Release "+Arrays.toString(takeover)+" captured "+y+" "+heading);
                SableHorizon.LOG.info("AUTOTEST capture dy={} dheading={}",y-takeover[2],Math.toDegrees(heading-takeover[3]));
            }
            if(t==820){
                double start=r.assist.targetHeading();
                for(int i=0;i<36;i++)r.delta(2,-1);
                h.assertTrue(Math.abs(r.assist.targetHeading()-start-Math.PI)<1e-6,"Heading rollover");
                for(int i=0;i<36;i++)r.delta(2,1);
            }
            if(t==870){
                h.assertTrue(!r.drive.piloted() && r.assist.mode()==MANUAL && !r.drive.powered(),"Expired cruise");
                SableHorizon.LOG.info("AUTOTEST cruise tracked three axes, override and timeout");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=565)
    public static void stabilizeAndCut(GameTestHelper h){
        var r=new Rig(h,16776);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<20)return;
            if(t%2==0)r.command(t<370?1|(t>=120&&t<132?32:t>=214&&t<244?8:0):0);
            if(t==244)r.mode(ASSIST);
            if(t==370)r.mode(CRUISE);
            if(t==414)r.drive.setPowerLimit(r.pilot,5);
            if(t==474)r.command(2);
            if(t%20==0)r.log("stable",t);
            if(t==245)h.assertTrue(r.d.bank()>.20,"No bank disturbance");
            if(t==369)h.assertTrue(Math.abs(r.d.bank())<.06 && Math.abs(r.d.pitch())<.09,"Failed to level");
            if(t==470)h.assertTrue(r.assist.lowPower() && r.d.climb()<0 && r.drive.left()+r.drive.right()<=20.01,"No power warning or invented lift");
            if(t==478){
                h.assertTrue(r.assist.mode()==MANUAL && !r.drive.powered() && r.drive.left()+r.drive.right()==0,"Brake did not disengage");
                SableHorizon.LOG.info("AUTOTEST attitude leveled, low power descends, manual brake");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=108)
    public static void controlAuthority(GameTestHelper h){
        var r=new Rig(h,17800);
        var p=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"CruiseTester")){
            @Override public OptionalInt openMenu(net.minecraft.world.MenuProvider provider,
                    java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer){
                this.containerMenu=provider.createMenu(40,getInventory(),this);
                return OptionalInt.of(40);
            }
        };
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(r.pad.getX()+.5,r.pad.getY()+1,r.pad.getZ());
        h.runAtTickTime(12,()->{
            PilotMenu.open(p,r.local.north(2),false);
            var m=(PilotMenu)p.containerMenu;
            m.action(p,PilotMenu.FLIGHT_MODE,"",MANUAL,0);
            h.assertTrue(!r.drive.piloted() && m.display.getString("Error").isEmpty(),"Home stole parked cabin");
            m.action(p,PilotMenu.FLIGHT_MODE,"",ASSIST,0);
            h.assertTrue(r.drive.piloted() && r.assist.mode()==ASSIST && !r.drive.powered(),"Assist before W");
        });
        h.runAtTickTime(13,()->{
            var m=(PilotMenu)p.containerMenu;
            m.action(p,PilotMenu.INPUT,"",1,65);
            m.action(p,PilotMenu.FLIGHT_MODE,"",CRUISE,0);
            h.assertTrue(m.display.getString("Error").endsWith("cruise_airborne") && r.assist.mode()==ASSIST
                    && r.drive.powered() && r.drive.limit()==65,"Ground cruise accepted or pilot evicted");
            m.action(p,PilotMenu.FLIGHT_MODE,"",10,0);
            for(int i=0;i<3;i++)m.action(p,PilotMenu.ADJUST,"",i,999);
            m.action(p,PilotMenu.INPUT,"",2,65);
            h.assertTrue(!r.drive.powered() && r.drive.piloted() && r.assist.mode()==ASSIST && r.drive.keys()==2,"Adjustment swallowed brake");
        });
        h.runAtTickTime(14,()->{
            var m=(PilotMenu)p.containerMenu;
            m.action(p,PilotMenu.FLIGHT_MODE,"",MANUAL,0);
            h.assertTrue(r.assist.mode()==MANUAL && m.display.getString("Error").isEmpty(),"Home failed");
            m.action(p,PilotMenu.FLIGHT_MODE,"",ASSIST,0);
            m.removed(p);
            h.assertTrue(!r.drive.piloted() && r.assist.mode()==MANUAL,"Lease after menu close");
            SableHorizon.LOG.info("AUTOTEST ground rejected, authority retained, brake priority, close released");
            r.close(h);
        });
    }
    static void launch(Rig r,double y,double pitch,double vx,double vy,double vz){
        var h=RigidBodyHandle.of(r.sub);
        h.teleport(new Vector3d(r.pad.getX(),y,r.pad.getZ()),new Quaterniond().rotateX(Math.toRadians(pitch)));
        SubLevelContainer.getContainer(r.l).physicsSystem().updatePose(r.sub);
        r.sub.updateLastPose();
        h.addLinearAndAngularVelocity(h.getLinearVelocity(new Vector3d()).negate().add(vx,vy,vz),
                h.getAngularVelocity(new Vector3d()).negate());
    }
    @GameTest(template="empty",timeoutTicks=160)
    public static void protection(GameTestHelper h){
        var r=new Rig(h,18824);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<12)return;
            if(t%2==0)r.command(t>=16 && t<23?33:1);
            if(t==12)launch(r,178,0,0,-6,-10);
            if(t==14){
                h.assertTrue(r.d.hardSink(),"Sink not reported at "+r.d.clearance()+" climb "+r.d.climb()+" contacts "+r.d.contacts());
                launch(r,200,0,15,0,-.1);
            }
            if(t==16){
                h.assertTrue(r.d.lowSpeed(),"Lateral drift used as forward speed");
                try {r.mode(CRUISE);h.fail("Side slip accepted");}
                catch(IllegalStateException expected){h.assertTrue(expected.getMessage().endsWith("cruise_airborne"),"Wrong slip diagnosis");}
                r.mode(ASSIST);
                launch(r,200,20,0,0,-14);
            }
            if(t==18)r.log("warning",t);
            if(t==18)h.assertTrue(r.assist.protecting() && r.assist.pitch()<0 && r.d.stalled(),"No stall protection");
            if(t%20==0)r.log("recover",t);
            if(t==136){
                h.assertTrue(!r.assist.protecting() && r.d.forwardSpeed()>11 && !r.d.stalled(),"No stall recovery");
                SableHorizon.LOG.info("AUTOTEST sink, slip, stall and recovery");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=172)
    public static void stackedAirframe(GameTestHelper h){
        var r=new Rig(h,19848);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<14)return;
            if(t%2==0)r.command(t<24?1:0);
            if(t==14){
                for(int side:new int[]{-1,1})for(int span=5;span<=8;span++){
                    var front=r.local.offset(side*span,0,span==5?0:1);
                    h.assertTrue(r.l.isEmptyBlock(front.above()),"Fixed wing slot occupied");
                    r.l.setBlockAndUpdate(front.above(),r.l.getBlockState(front));
                    var pos=front.south(2);
                    h.assertTrue(r.l.isEmptyBlock(pos.above()),"Fixture obscures navigation light");
                    r.l.setBlockAndUpdate(pos.above(),r.l.getBlockState(pos));
                }
            }
            if(t==19){
                var parts=NativeEngine.Layout.read(r.sub).parts();
                long pairs=parts.stream().filter(AirframeBlock.Section::paired).count()/2;
                double mass=r.sub.getMassTracker().getMass();
                SableHorizon.LOG.info("AUTOTEST stacked pairs={} sections={} mass={} rotate={}",pairs,parts.size(),mass,r.d.rotateSpeed());
                h.assertTrue(pairs==16 && parts.size()==67 && Math.abs(mass-104.5)<.001 && r.d.ailerons()==24 && r.d.wings()==30,"Missing stack physics");
                double expect=13.07493*Math.sqrt(mass/96.5*(22*.56+16*.55)/(14*.56+16*.448+8*.55+16*.44));
                h.assertTrue(Math.abs(expect-r.d.rotateSpeed())<.01,"Incorrect effective area");
                launch(r,200,0,0,0,-15);
            }
            if(t==24)r.mode(CRUISE);
            if(t==36){
                for(int side:new int[]{-1,1}){
                    r.l.setBlockAndUpdate(r.local.offset(2*side,0,1),Blocks.WHITE_CONCRETE.defaultBlockState());
                    r.l.removeBlock(r.local.offset(side*6,1,3),false);
                    r.l.removeBlock(r.local.offset(side*6,0,1),false);
                }
            }
            if(t%20==0)r.log("stack",t);
            if(t==74){
                h.assertTrue(r.d.wings()==28 && r.d.ailerons()==22 && NativeEngine.Layout.read(r.sub).parts().stream().filter(AirframeBlock.Section::paired).count()==24,"Pair survived removal");
                h.assertTrue((r.assist.damage()&35)==35 && r.assist.lowPower(),"Missing wing, aileron or thrust warning");
                h.assertTrue(r.drive.left()+r.drive.right()==0 && r.d.climb()<-.2,"Missing motors sustain altitude");
                for(int z=7;z<=8;z++)for(int y=1;y<=2;y++)r.l.removeBlock(r.local.offset(0,y,z),false);
            }
            if(t==80){
                h.assertTrue((r.assist.damage()&8)!=0 && r.assist.mode()==ASSIST,"Cruise after loss of heading control");
                SableHorizon.LOG.info("AUTOTEST stack repair, wing and shaft loss, glide and control degradation");
                r.close(h);
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=225)
    public static void damagedWing(GameTestHelper h){
        var r=new Rig(h,20872);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<12)return;
            if(t%2==0)r.command(t<22?1:0);
            if(t==12)launch(r,210,0,0,0,-15);
            if(t==22)r.mode(CRUISE);
            if(t==40)r.l.removeBlock(r.local.offset(7,0,1),false);
            if(t%40==0)r.log("asymmetry",t);
            if(t==136){
                h.assertTrue(r.assist.damage()==1 && r.assist.mode()==CRUISE && Math.abs(r.assist.roll())>.01
                        && Math.abs(r.d.bank())<.23,"One-sided damage undetected or uncompensated");
                r.l.setBlockAndUpdate(r.local.offset(7,0,1),r.l.getBlockState(r.local.offset(-7,0,1)));
            }
            if(t==175){
                h.assertTrue(r.d.wings()==22 && r.assist.damage()==0 && r.assist.mode()==CRUISE,"Damage warning survived repair");
                r.mode(MANUAL);
                h.assertTrue(!r.drive.powered() && r.drive.left()+r.drive.right()==0,"Manual mode left cruise thrust");
                SableHorizon.LOG.info("AUTOTEST asymmetric wing loss and repair");
                r.close(h);
            }
        });
    }
}
