package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_exhaust")
@PrefixGameTestTemplate(false)
public final class ExhaustTests {
    private static BlockPos site(ServerLevel level,int x){
        var p=new BlockPos(x,180,9608);
        level.setChunkForced(x>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        return p;
    }
    private static void finish(GameTestHelper h,BlockPos p){
        h.getLevel().setChunkForced(p.getX()>>4,p.getZ()>>4,false);
        h.succeed();
    }
    private static ShaftThruster.Motor jet(ServerLevel level,BlockPos p){
        return (ShaftThruster.Motor)level.getBlockEntity(p);
    }
    private static void drive(ServerLevel level,BlockPos p,Direction face,int rpm){
        var input=p.relative(face.getOpposite());
        level.setBlockAndUpdate(input,AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING,face));
        ((CreativeMotorBlockEntity)level.getBlockEntity(input)).generatedSpeed.setValue(rpm);
    }
    private static FakePlayer guest(ServerLevel level){
        var guest=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"GroundCrew"));
        guest.setGameMode(GameType.SURVIVAL);
        return guest;
    }
    private static Vec3 wind(ShaftThruster.Motor motor,FakePlayer guest,Vec3 pos){
        guest.setPos(pos);
        guest.setDeltaMovement(Vec3.ZERO);
        guest.hurtMarked=false;
        ThrusterExhaust.pulse(motor,List.of(guest));
        return guest.getDeltaMovement();
    }

    @GameTest(template="empty",timeoutTicks=70)
    public static void groundCrew(GameTestHelper h){
        var l=h.getLevel();
        var p=site(l,10904);
        var q=p.east(4);
        var state=CockpitContent.THRUSTER.get().defaultBlockState();
        l.setBlockAndUpdate(p,state.setValue(ShaftThruster.FACING,Direction.SOUTH));
        l.setBlockAndUpdate(q,state.setValue(ShaftThruster.FACING,Direction.UP));
        drive(l,p,Direction.SOUTH,-256);
        drive(l,q,Direction.UP,256);
        h.runAtTickTime(15,()->{
            var m=jet(l,p);
            var g=guest(l);
            var at=Vec3.atBottomCenterOf(p.south(2));
            var v=wind(m,g,at);
            h.assertTrue(m.appliedThrust()==0 && m.exhaustPower()==1 && v.z>.15 && v.x==0 && v.y==0
                    && g.hurtMarked,"fixed test stand thrust or direction "+v);
            h.assertTrue(wind(m,g,at.add(0,0,2)).z<v.z,"no depth falloff");
            for(var d:List.of(at.add(0,0,5),at.add(0,0,-5),at.add(2,0,0),at.add(0,2,0)))
                h.assertTrue(wind(m,g,d).equals(Vec3.ZERO),"outside the stream "+d);
            l.setBlockAndUpdate(p.south(),Blocks.GLASS.defaultBlockState());
            h.assertTrue(wind(m,g,at).equals(Vec3.ZERO),"blew through glass");
            l.removeBlock(p.south(),false);
            var seat=new SeatEntity(l);
            seat.setPos(at);
            // NeoForge FakePlayer refuses startRiding, so supply its seat directly.
            var rider=new FakePlayer(l,new GameProfile(UUID.randomUUID(),"Seated")){
                @Override public net.minecraft.world.entity.Entity getVehicle(){return seat;}
            };
            h.assertTrue(rider.isPassenger() && wind(m,rider,at).equals(Vec3.ZERO),"seated player");
            seat.discard();
            g.getAbilities().flying=true;
            h.assertTrue(wind(m,g,at).equals(Vec3.ZERO),"flying player");
            g.getAbilities().flying=false;
            var up=jet(l,q);
            var vertical=wind(up,g,Vec3.atBottomCenterOf(q.above()));
            h.assertTrue(vertical.y>.1 && vertical.x==0 && vertical.z==0,"vertical nozzle "+vertical);
            for(int i=0;i<10;i++)ThrusterExhaust.pulse(up,List.of(g));
            h.assertTrue(g.getDeltaMovement().y<=.331,"uncapped upward force");
            g.setGameMode(GameType.SPECTATOR);
            h.assertTrue(wind(m,g,at).equals(Vec3.ZERO),"spectator");
            l.removeBlock(p.north(),false);
            SableHorizon.LOG.info("EXHAUST stand reverse={} vertical={} obstruction, seats, spectator, falloff, cap passed",v,vertical);
        });
        h.runAtTickTime(21,()->{
            h.assertTrue(jet(l,p).exhaustPower()==0,"disconnected shaft");
            finish(h,p);
        });
    }

    @GameTest(template="empty",timeoutTicks=70)
    public static void mergedNozzles(GameTestHelper h){
        var l=h.getLevel();
        var p=site(l,10936);
        var state=CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH);
        for(int n=2;n<=3;n++){
            var base=p.above((n-2)*5);
            for(int y=0;y<n;y++)for(int x=0;x<n;x++)l.setBlockAndUpdate(base.offset(x,y,0),state);
            h.assertTrue(jet(l,base).toggleMerge(),"cannot merge "+n);
            drive(l,base.offset(n-1,n-1,0),Direction.SOUTH,128);
        }
        h.runAtTickTime(15,()->{
            var g=guest(l);
            for(int n=2;n<=3;n++){
                var base=p.above((n-2)*5);
                var at=Vec3.atBottomCenterOf(base.south(2)).add((n-1)*.5,(n-1)*.5,0);
                int active=0;
                for(int y=0;y<n;y++)for(int x=0;x<n;x++){
                    var m=jet(l,base.offset(x,y,0));
                    var v=wind(m,g,at);
                    if(!m.primary())h.assertTrue(v.lengthSqr()==0 && m.exhaustPower()==0,"duplicate member");
                    else{
                        var jet=ThrusterExhaust.at(m);
                        h.assertTrue(Math.abs(jet.origin().x-at.x)<.001 && Math.abs(jet.origin().y-at.y-.5)<.001,
                                "wrong merged center");
                        h.assertTrue(m.exhaustPower()==.5 && v.z>.1,"merged single shaft "+v);
                        active++;
                    }
                }
                h.assertTrue(active==1,"expected a single stream");
            }
            SableHorizon.LOG.info("EXHAUST merged 2x2 and 3x3 single input, centered and one stream each");
            finish(h,p);
        });
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void airplaneThrottle(GameTestHelper h){
        var l=h.getLevel();
        var p=site(l,10968);
        l.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.NORTH));
        l.setBlockAndUpdate(p.above(),CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH));
        drive(l,p.above(),Direction.SOUTH,256);
        var sub=SubLevelAssemblyHelper.assembleBlocks(l,p,List.of(p,p.above(),p.above().north()),
                new BoundingBox3i(p.getX(),180,p.getZ()-1,p.getX()+1,182,p.getZ()+1));
        var local=sub.getPlot().getCenterBlock();
        var pilot=UUID.randomUUID();
        h.runAtTickTime(5,()->{
            var cab=(CockpitControl)l.getBlockEntity(local);
            cab.stopCockpit();
            cab.tuning().mode(TransportMode.AIRPLANE);
            ((CreativeMotorBlockEntity)l.getBlockEntity(local.above().north())).generatedSpeed.setValue(256);
        });
        h.runAtTickTime(16,()->{
            var cab=(CockpitControl)l.getBlockEntity(local);
            var m=jet(l,local.above());
            h.assertTrue(m.thrust()==256 && m.rotorRpm()==256 && m.exhaustPower()==0,"idle shaft created wind");
            var handle=RigidBodyHandle.of(sub);
            handle.teleport(new Vector3d(p.getX(),180,p.getZ()),new Quaterniond().rotateY(Math.PI/2));
            SubLevelContainer.getContainer(l).physicsSystem().updatePose(sub);
            sub.updateLastPose();
            cab.pilot(pilot,1,Direction.NORTH);
            cab.airplane().setPowerLimit(pilot,25);
            ((BlockEntitySubLevelActor)cab).sable$physicsTick(sub,handle,.01);
            var g=guest(l);
            var jet=ThrusterExhaust.at(m);
            var at=jet.origin().add(1.5,-.5,0);
            var v=wind(m,g,at);
            h.assertTrue(jet.axis().x>.999 && m.rotorRpm()==256 && Math.abs(m.exhaustPower()-.25)<.001
                    && v.x>.05 && Math.abs(v.z)<.001,"25% rotated thrust "+m.appliedThrust()+" "+v);
            var wall=local.above().south();
            l.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
            sub.forceUpdateGlobalBounds();
            h.assertTrue(wind(m,g,at).equals(Vec3.ZERO),"blew through a moving hull");
            l.removeBlock(wall,false);
            SableHorizon.LOG.info("EXHAUST rotated 90 degrees force={} N wind={} hull blocked",m.appliedThrust(),v);
            cab.stopPilot(pilot);
        });
        h.runAtTickTime(21,()->{
            var motor=jet(l,local.above());
            h.assertTrue(motor.thrust()==256 && motor.rotorRpm()==256 && motor.exhaustPower()==0,"released throttle still blowing");
            SableHorizon.LOG.info("ROTOR 256 RPM held at idle, 25% thrust and release");
            finish(h,p);
        });
    }
}
