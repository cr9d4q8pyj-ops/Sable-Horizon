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
    @GameTest(template="empty",timeoutTicks=5000,batch="base")
    public static void base(GameTestHelper h){fly(h,"base");}
    @GameTest(template="empty",timeoutTicks=5000,batch="offset")
    public static void offset(GameTestHelper h){fly(h,"offset");}
    @GameTest(template="empty",timeoutTicks=5000,batch="heavy")
    public static void heavy(GameTestHelper h){fly(h,"heavy");}

    private static void fly(GameTestHelper h,String rig){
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
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            if(rig.equals("base")||x==0&&z==0)continue;
            if(rig.equals("offset")&&(x!=1||z!=0))continue;
            var b=center.offset(x,0,z);
            if(blocks.contains(b)){
                if(rig.equals("heavy"))continue;
                b=center.east(2);
            }
            blocks.add(b);level.setBlockAndUpdate(b,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(center.getX()-1,center.getY()-1,
                center.getZ()-1,center.getX()+3,center.getY()+2,center.getZ()+2));
        var cab=(FlightCockpit)NavigationService.cockpit(sub);
        NavigationFixtures.bind(h,sub);
        var session=UUID.randomUUID();
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(sub);
        var motion=new PoseMotion();
        java.io.PrintWriter out;
        try{out=new java.io.PrintWriter(new java.io.BufferedWriter(new java.io.FileWriter(rig+".csv")));}
        catch(java.io.IOException e){throw new RuntimeException(e);}
        out.println("scene,t,keys,mode,mass,x,y,z,cx,cy,cz,yaw,tilt,pitch,roll,vx,vy,vz,omega,engines,requested,allocated,torque,actualTorque,state");
        String[] scenes={"left6","right6","left12","right12","side","loss","handoff","reverse","vertical"};
        h.onEachTick(()->{
            int clock=(int)h.getTick()-10;
            if(clock<0)return;
            int i=clock/500,t=clock%500;
            if(i==scenes.length){
                out.close();cab.stopCockpit();NavigationService.unbind(level,sub.getUniqueId());h.succeed();return;
            }
            String scene=scenes[i];
            if(t==0){
                cab.stopCockpit();motion.reset();
                handle.teleport(new Vector3d(4096,180,4096),new org.joml.Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(sub);sub.updateLastPose();
                cab.configureNavigation(scene.endsWith("12")?12:6,5);
            }
            var q=sub.logicalPose().orientation();
            var pos=NavigationService.cockpitPosition(sub,cab);
            var mass=sub.getMassTracker();
            var c=sub.logicalPose().transformPosition(new Vector3d(mass.getCenterOfMass()));
            var f=q.transform(new Vector3d(0,0,1));
            var up=q.transform(new Vector3d(0,1,0));
            var right=q.transform(new Vector3d(1,0,0));
            var v=handle.getLinearVelocity(new Vector3d());
            var w=handle.getAngularVelocity(new Vector3d());
            int keys=t<60?0:t<300?(scene.startsWith("right")?129:65):t<360?1:0;
            if(i==7)keys=t<60?0:t<180?65:t<300?129:0;
            if(i==8)keys=t<60?0:t<120?32:t<260?0:t<320?16:0;
            if(i==5)keys=t>=60&&t<140?65:0;
            if(i==6)keys=t>=120&&t<200?65:0;
            boolean auto=i==6&&(t<120||t>=240);
            String mode=auto?"auto":i==6&&t>=200&&t<240?"hold":"pilot";
            var r=cab.getLastResult();
            if(t==90&&r!=null)for(var side:Direction.values()){
                var e=(ace.flight.block.SmartVectorThrusterBlockEntity)level.getBlockEntity(cab.getBlockPos().relative(side));
                SableHorizon.LOG.info("NOZZLE {} angle={} offset={} force={}",e.getNozzleDirection(),e.halfAngleDeg,java.util.Arrays.toString(e.getBodyThrustCenterOffset()),java.util.Arrays.toString(e.allocatedForce));
            }
            boolean active=r!=null&&cab.claimedCount()>0&&t>0;
            var row=new StringBuilder(scene+","+t+","+keys+","+mode);
            for(double value:new double[]{mass.getMass(),pos.x,pos.y,pos.z,c.x,c.y,c.z,Math.atan2(f.x,f.z),
                    Math.acos(Math.clamp(up.y,-1,1)),Math.asin(Math.clamp(-f.y,-1,1)),Math.atan2(right.y,up.y),
                    v.x,v.y,v.z,w.y,cab.claimedCount(),active?new Vector3d(r.targetForce()).length():0,
                    active?r.actualForceMag():0,active?new Vector3d(r.targetTorque()).length():0,active?r.actualTorqueMag():0})
                row.append(',').append(value);
            out.println(row+","+cab.telemetry().state());
            if(t==499)out.flush();
            if((i==4||i==5)&&(t==120||t==(i==4?220:140))){
                for(var side:Direction.values())if(i==5||side==Direction.EAST)
                    cab.setEngineControlEnabled(level.getBlockEntity(cab.getBlockPos().relative(side)),t!=120);
            }
            if(auto){
                if(t==240)motion.reset();
                cab.navigateTo(new Vector3d(4096,180,t<120?4140:4120),new org.joml.Quaterniond());
                var sample=motion.sample(pos,q,level.getGameTime(),w.cross(new Vector3d(pos).sub(c),new Vector3d()).add(v),w);
                cab.observeNavigationMotion(sample.velocity(),sample.omega());
            }else if(mode.equals("hold")){
                if(t==200)cab.stopPilot(session);
            }else cab.pilot(session,keys,Direction.SOUTH);
        });
    }
}
