package com.vicoleagues.sablehorizon.gametest;

import ace.flight.block.SmartVectorThrusterBlock;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_v080")
@PrefixGameTestTemplate(false)
public final class PilotFlightTests {
    @GameTest(template="empty",timeoutTicks=540,batch="pilot_turn")
    public static void turnThenClimb(GameTestHelper h) {
        fly(h,1);
    }
    @GameTest(template="empty",timeoutTicks=540,batch="pilot_offset")
    public static void offsetTurnThenDescend(GameTestHelper h) {
        fly(h,-1);
    }
    private static void fly(GameTestHelper h,int sign) {
        var level=h.getLevel();
        var center=h.absolutePos(new BlockPos(3,6,3));
        var blocks=new ArrayList<BlockPos>();
        blocks.add(center);
        level.setBlockAndUpdate(center,CockpitContent.CAB.get().defaultBlockState());
        var engine=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_flight_control:creative_smart_vector_thruster"));
        for(var side:Direction.values()){
            var pos=center.relative(side);
            blocks.add(pos);
            level.setBlockAndUpdate(pos,engine.defaultBlockState().setValue(SmartVectorThrusterBlock.FACING,side));
        }
        if(sign<0){
            blocks.add(center.east(2));
            level.setBlockAndUpdate(center.east(2),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(center.getX()-1,center.getY()-1,
                center.getZ()-1,center.getX()+3,center.getY()+2,center.getZ()+2));
        var cab=(FlightCockpit)NavigationService.cockpit(sub);
        NavigationFixtures.bind(h,sub);
        var session=UUID.randomUUID();
        h.onEachTick(new Runnable(){
            double y0,yaw,previous,release,peakTilt,drift,maxY=Double.NEGATIVE_INFINITY;
            public void run(){
                long t=h.getTick();
                if(t<5)return;
                if(t==5){
                    var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(sub);
                    handle.teleport(new Vector3d(20480*sign,180,32768),new org.joml.Quaterniond());
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);
                    sub.updateLastPose();
                }
                var r=cab.getLastResult();
                if(t%40==0&&r!=null)SableHorizon.LOG.info("PILOT_TORQUE requested={} allocated={} position={}",java.util.Arrays.toString(r.targetTorque()),java.util.Arrays.toString(r.actualTorque()),sub.logicalPose().position());
                var q=sub.logicalPose().orientation();
                var pos=NavigationService.cockpitPosition(sub,cab);
                var front=q.transform(new Vector3d(0,0,1));
                double now=Math.atan2(front.x,front.z);
                if(t==40){y0=pos.y;previous=now;}
                if(t>=40){
                    yaw+=sign*Math.toDegrees(Math.IEEEremainder(now-previous,2*Math.PI));
                    previous=now;
                    peakTilt=Math.max(peakTilt,Math.toDegrees(Math.acos(Math.clamp(q.transform(new Vector3d(0,1,0)).y,-1,1))));
                    if(t<=340)drift=Math.max(drift,Math.abs(pos.y-y0));
                }
                if(t==280)release=yaw;
                if(t>=380)maxY=Math.max(maxY,sign*pos.y);
                if(t%40==0)SableHorizon.LOG.info("PILOT_TEST t={} y={} yaw={} release={} drift={} tilt={} state={}",t,pos.y,yaw,release,drift,peakTilt,cab.cockpitStatus());
                if(t==340){
                    h.assertTrue(release>90,"insufficient steering "+release);
                    h.assertTrue(Math.abs(yaw-release)<25,"continued turning "+(yaw-release));
                    h.assertTrue(drift<2 && peakTilt<10,"altitude or tilt unstable");
                }
                if(t==500){
                    h.assertTrue(sign*(pos.y-y0)>1 && maxY-sign*pos.y<1,"climb or braking failed "+pos.y+" peak "+maxY);
                    cab.stopPilot(session);
                    NavigationService.unbind(level,sub.getUniqueId());
                    h.succeed();return;
                }
                cab.pilot(session,t<40?0:t<280?(sign>0?65:129):t<340?1:t<380?(sign>0?32:16):0,Direction.SOUTH);
            }
        });
    }
}
