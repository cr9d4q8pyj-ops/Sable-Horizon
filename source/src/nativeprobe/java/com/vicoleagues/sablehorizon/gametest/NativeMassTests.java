package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.navigation.HoverGuidance;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.Direction;
import com.vicoleagues.sablehorizon.navigation.DescentWarning;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;

@GameTestHolder("sablehorizon_native")
@PrefixGameTestTemplate(false)
public final class NativeMassTests {
    @GameTest(template="empty",timeoutTicks=60)
    public static void readSableWithoutFlightControl(GameTestHelper h) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_flight_control"),"expected no Flight Control");
        var level=h.getLevel();
        var a=h.absolutePos(new BlockPos(2,4,2));
        var b=a.east();
        level.setBlockAndUpdate(a,CockpitContent.CAB.get().defaultBlockState());
        level.setBlockAndUpdate(b,Blocks.STONE.defaultBlockState());
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,b),new BoundingBox3i(
                a.getX(),a.getY(),a.getZ(),a.getX()+2,a.getY()+1,a.getZ()+1));
        h.runAtTickTime(3,()->{
            var data=body.getMassTracker();
            var inertia=data.getInertiaTensor();
            h.assertTrue(data.getMass()>0&&data.getCenterOfMass().isFinite()&&inertia.determinant()>0,"invalid mass data");
            var gravity=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level,body.logicalPose().position());
            var demand=new HoverGuidance().compute(new Vector3d(),new Vector3d(),new Quaterniond(),new Vector3d(),
                    data.getMass(),inertia,gravity,.05);
            h.assertTrue(demand.force().y>0&&demand.force().distance(new Vector3d(gravity).mul(-data.getMass()))<1e-6,"invalid hover demand");
            SableHorizon.LOG.info("NATIVE_MASS mass={} center={} inertiaDet={} hover={}",data.getMass(),data.getCenterOfMass(),inertia.determinant(),demand.force());
            h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=60,batch="coast")
    public static void comparePipelineWithLogicalPose(GameTestHelper h) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_flight_control"),"must isolate Sable");
        var level=h.getLevel();
        var a=h.absolutePos(new BlockPos(2,4,2));
        level.setChunkForced(1280,62500,true);
        level.getChunk(1280,62500);
        level.setBlockAndUpdate(a,Blocks.STONE.defaultBlockState());
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a),new BoundingBox3i(
                a.getX(),a.getY(),a.getZ(),a.getX()+1,a.getY()+1,a.getZ()+1));
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        var sample=new dev.ryanhcode.sable.companion.math.Pose3d();
        h.onEachTick(()->{
            int t=(int)h.getTick()-3;
            if(t<0)return;
            var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            if(t==0){
                handle.teleport(new Vector3d(20480,180,1000000),new Quaterniond());
                handle.addLinearAndAngularVelocity(new Vector3d(6,0,6).sub(handle.getLinearVelocity(new Vector3d())),
                        handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(body);body.updateLastPose();
            }
            var nativePos=system.getPipeline().readPose(body,sample).position();
            var logical=body.logicalPose().position();
            var v=handle.getLinearVelocity(new Vector3d());
            SableHorizon.LOG.info("COAST t={} pipelineX={} pipelineZ={} logicalX={} logicalZ={} vx={} vz={}",
                    t,nativePos.x,nativePos.z,logical.x(),logical.z(),v.x,v.z);
            h.assertTrue(nativePos.isFinite()&&v.isFinite(),"invalid sample");
            if(t==5){
                level.setChunkForced(1280,62500,false);
                h.assertTrue(nativePos.x>20481&&v.z>5,"body stopped or unloaded");
                h.assertTrue(Math.abs(nativePos.z-logical.z())<.001,"pose mismatch");
                h.succeed();
            }
        });
    }

    @GameTest(template="empty",timeoutTicks=40,batch="allocation")
    public static void allocateWithoutFlightControl(GameTestHelper h) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_flight_control"),"Flight Control loaded");
        var jets=new ThrustAllocator.Jet[6];
        var basis=new Vector3d[]{new Vector3d(1,0,0),new Vector3d(0,1,0),new Vector3d(0,0,1)};
        for(int i=0;i<6;i++){
            var direction=new Vector3d(basis[i/2]).mul(i%2==0?1:-1);
            jets[i]=new ThrustAllocator.Jet(new Vector3d(direction).mul(-2),direction,10,Math.PI/6);
        }
        for(var axis:basis)for(int sign:new int[]{-1,1})for(boolean twist:new boolean[]{false,true}){
            var f=new Vector3d(axis).mul(twist?0:sign*4);
            var t=new Vector3d(axis).mul(twist?sign*4:0);
            var result=ThrustAllocator.solve(jets,f,t);
            h.assertTrue(result.force().distance(f)<.2&&result.torque().distance(t)<.1,
                    "six-axis demand failed "+f+" "+t+" got "+result.force()+" "+result.torque());
        }
        var zero=new ThrustAllocator.Jet(new Vector3d(),basis[0],0,0);
        var fixed=new ThrustAllocator.Jet(new Vector3d(),basis[1],3,0);
        var limited=ThrustAllocator.solve(new ThrustAllocator.Jet[]{zero,fixed},new Vector3d(8,20,-1),basis[2]);
        h.assertTrue(limited.force().distance(new Vector3d(0,3,0))<1e-7&&limited.torque().length()<1e-7,"fixed limit");
        h.assertTrue(ThrustAllocator.solve(new ThrustAllocator.Jet[0],basis[0],basis[1]).force().length()==0,"phantom thrust");
        SableHorizon.LOG.info("NATIVE_ALLOCATOR six axes in both directions, fixed nozzle and zero capacity passed");
        h.succeed();
    }

    // Test-only nozzle, no registered motor or power source. Exercise the production impulse path.
    @GameTest(template="empty",timeoutTicks=140,batch="actuation")
    public static void boundedLiftWithoutFlightControl(GameTestHelper h) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_flight_control"), "unexpected Flight Control");
        var level=h.getLevel();
        var a=h.absolutePos(new BlockPos(2,4,2));
        level.setChunkForced(256,256,true);
        level.getChunk(256,256);
        level.setBlockAndUpdate(a,Blocks.STONE.defaultBlockState());
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a),new BoundingBox3i(
                a.getX(),a.getY(),a.getZ(),a.getX()+1,a.getY()+1,a.getZ()+1));
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        var guidance=new HoverGuidance();
        guidance.target(new Vector3d(4104,182,4104),new Quaterniond());
        h.onEachTick(()->{
            int t=(int)h.getTick()-3;
            if(t<0)return;
            var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            if(t==0){
                handle.teleport(new Vector3d(4104,180,4104),new Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                        handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(body);
                body.updateLastPose();
            }
            var pose=body.logicalPose();
            var data=body.getMassTracker();
            var v=handle.getLinearVelocity(new Vector3d());
            var g=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(level,pose.position());
            var demand=guidance.compute(pose.position(),v,pose.orientation(),handle.getAngularVelocity(new Vector3d()),
                    data.getMass(),data.getInertiaTensor(),g,.05);
            double cap=t<100?data.getMass()*18:0;
            var jet=new ThrustAllocator.Jet(new Vector3d(),new Vector3d(0,1,0),cap,0);
            var result=com.vicoleagues.sablehorizon.navigation.SableActuation.apply(body,handle,
                    new ThrustAllocator.Jet[]{jet},pose.orientation().transformInverse(demand.force()),new Vector3d(),.05);
            h.assertTrue(result.force().length()<=cap+1e-6,"nozzle cap exceeded");
            if(t%10==0) SableHorizon.LOG.info("NATIVE_LIFT t={} y={} vy={} force={}",t,pose.position().y(),v.y,result.force().y);
            if(t>=90&&t<=100) h.assertTrue(Math.abs(pose.position().y()-182)<.4 && Math.abs(v.y)<.7,"failed to stabilize");
            if(t==110){
                level.setChunkForced(256,256,false);
                h.assertTrue(v.y < -3 && pose.position().y()<181.5,"expected descent after cutoff");
                h.succeed();
            }
        });
    }

    @GameTest(template="empty",timeoutTicks=60,batch="clearance")
    public static void loadedTerrainOnly(GameTestHelper h) {
        var level=h.getLevel();
        var a=h.absolutePos(new BlockPos(2,2,2));
        int x=a.getX(),z=a.getZ();
        var box=new BoundingBox3d(x,180,z,x+1,181,z+1);
        var obstacle=new BlockPos(x,172,z);
        var original=level.getBlockState(obstacle);
        try {
            level.setBlockAndUpdate(obstacle,Blocks.STONE.defaultBlockState());
            h.assertTrue(DescentWarning.sample(level,box,-8,5)==DescentWarning.State.NEAR,"missed obstacle");
            h.assertTrue(DescentWarning.sample(level,box,-1,5)==DescentWarning.State.NONE,"slow descent warning");
            h.assertTrue(DescentWarning.sample(level,box,5,5)==DescentWarning.State.NONE,"climb warning");
            h.assertTrue(DescentWarning.sample(level,box,-8,5)==DescentWarning.State.NEAR,"lost warning");
            int far=(x>>4)+1000;
            var remote=new BoundingBox3d(far*16,180,z,far*16+1,181,z+1);
            h.assertTrue(DescentWarning.sample(level,remote,-8,5)==DescentWarning.State.UNKNOWN,"unknown treated as clear");
            h.assertTrue(level.getChunkSource().getChunkNow(far,z>>4)==null,"probe loaded chunk");
        } finally {
            level.setBlockAndUpdate(obstacle,original);
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=180,batch="shaft")
    public static void realShaftLift(GameTestHelper h) { shaftTrial(h, false); }

    @GameTest(template="empty",timeoutTicks=150,batch="feedback")
    public static void feedbackShaft(GameTestHelper h) { shaftTrial(h, true); }

    private static void shaftTrial(GameTestHelper h, boolean feedback) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_flight_control"),"unexpected flight control");
        var level=h.getLevel();
        h.assertTrue(level.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "sablehorizon","shaft_thruster")).isPresent(),"missing thruster recipe");
        var a=h.absolutePos(new BlockPos(2,3,2));
        var block=CockpitContent.THRUSTER.get();
        for(var exhaust:Direction.values()){
            var state=block.defaultBlockState().setValue(ShaftThruster.FACING,exhaust);
            for(var face:Direction.values()) h.assertTrue(block.hasShaftTowards(level,a,state,face)==(face==exhaust.getOpposite()),
                    "shaft on wrong face");
        }
        int chunk=feedback ? 260 : 264;
        level.setChunkForced(chunk,256,true);
        level.getChunk(chunk,256);
        level.setBlockAndUpdate(a,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.DOWN));
        level.setBlockAndUpdate(a.above(),com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,a.above()),new BoundingBox3i(
                a.getX(),a.getY(),a.getZ(),a.getX()+1,a.getY()+2,a.getZ()+1));
        var local=body.getPlot().getCenterBlock();
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        h.onEachTick(()->{
            int t=(int)h.getTick()-5;
            if(t<0)return;
            var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            var motor=(CreativeMotorBlockEntity)level.getBlockEntity(local.above());
            var jet=(ShaftThruster.Motor)level.getBlockEntity(local);
            if(t==0){
                motor.generatedSpeed.setValue(feedback ? -22 : 128);
            }
            if(t==(feedback ? 10 : 0)){
                handle.teleport(new Vector3d(chunk*16+8,180,4104),new Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                        handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(body);
                body.updateLastPose();
            }
            var vy=handle.getLinearVelocity(new Vector3d()).y;
            if(t%5==0) SableHorizon.LOG.info("SHAFT t={} mass={} rpm={} thrust={} y={} vy={}",t,
                    body.getMassTracker().getMass(),jet.getSpeed(),jet.thrust(),body.logicalPose().position().y(),vy);
            if(t==20){
                float stress=jet.getOrCreateNetwork().getActualStressOf(jet);
                SableHorizon.LOG.info("SHAFT stress={}",stress);
                h.assertTrue(stress==8*Math.abs(jet.getSpeed()) && (feedback || stress==1024),"wrong shaft stress "+stress);
            }
            if(feedback){
                // Test bench drives a Create speed control. No artificial impulses or pose writes after initialization.
                if(t>=10){
                    double dy=body.logicalPose().position().y()-180;
                    int rpm=(int)Math.clamp(Math.round(22-6*dy-7.5*vy),1,128);
                    if(motor.generatedSpeed.getValue()!=-rpm) motor.generatedSpeed.setValue(-rpm);
                }
                if(t>=15) h.assertTrue(jet.thrust()>0 && Math.abs(vy)<.3
                        && Math.abs(body.logicalPose().position().y()-180)<.25,"unfeedback lift");
                if(t==110){
                    level.setChunkForced(chunk,256,false);
                    h.succeed();
                }
                return;
            }
            if(t==20){
                h.assertTrue(jet.thrust()==128 && jet.appliedThrust()==128 && vy>1 && body.logicalPose().position().y()>180,"shaft did not lift body");
                level.removeBlock(local.above(),false);
            }
            if(t>=25) h.assertTrue(jet.thrust()==0 && jet.appliedThrust()==0,"thrust after shaft removal");
            if(t==140){
                h.assertTrue(vy<0,"did not descend after power loss");
                level.setChunkForced(chunk,256,false);
                h.succeed();
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=470,batch="native_cockpit")
    public static void nativeCabFlight(GameTestHelper h){
        var level=h.getLevel();
        var a=h.absolutePos(new BlockPos(2,3,2));
        level.setChunkForced(270,256,true);
        level.getChunk(270,256);
        level.setBlockAndUpdate(a,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.DOWN));
        level.setBlockAndUpdate(a.above(),com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        level.setBlockAndUpdate(a.above(2),CockpitContent.CAB.get().defaultBlockState());
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,a.above(),a.above(2)),new BoundingBox3i(
                a.getX(),a.getY(),a.getZ(),a.getX()+1,a.getY()+3,a.getZ()+1));
        var local=body.getPlot().getCenterBlock();
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        var id=java.util.UUID.randomUUID();
        double[] baseline=new double[2];
        h.onEachTick(()->{
            int t=(int)h.getTick()-5;
            if(t<0)return;
            var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            var motor=(CreativeMotorBlockEntity)level.getBlockEntity(local.above());
            var cab=(com.vicoleagues.sablehorizon.compat.flight.NativeCockpit)level.getBlockEntity(local.above(2));
            if(t==0){
                motor.generatedSpeed.setValue(240);
                handle.teleport(new Vector3d(4328,180,4104),new Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                        handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(body);
                body.updateLastPose();
                cab.holdPosition(com.vicoleagues.sablehorizon.navigation.NavigationService.cockpitPosition(body,cab),new Quaterniond());
            }
            double y=body.logicalPose().position().y(),vy=handle.getLinearVelocity(new Vector3d()).y;
            if(t%10==0)SableHorizon.LOG.info("NATIVE_CAB t={} mass={} y={} vy={} state={}",t,body.getMassTracker().getMass(),y,vy,cab==null?"REMOVED":cab.telemetry());
            if(t==100)h.assertTrue(Math.abs(y-180)<.25 && cab.telemetry().controlled()==1,"hold failed "+y);
            if(t>=100&&t<130)cab.pilot(id,32,Direction.SOUTH);
            if(t==120)h.assertTrue(!cab.canPilot(java.util.UUID.randomUUID()),"pilot collision");
            if(t==130)baseline[0]=y;
            if(t==210){
                h.assertTrue(baseline[0]>182 && Math.abs(vy)<.6 && cab.telemetry().state().equals("HOLDING"),"handoff failed "+y);
                baseline[1]=y;
                motor.generatedSpeed.setValue(0);
            }
            if(t==230){
                h.assertTrue(cab.telemetry().controlled()==0 && y<baseline[1]-2,"phantom thrust");
                motor.generatedSpeed.setValue(240);
            }
            if(t==420){
                h.assertTrue(Math.abs(y-baseline[1])<.5,"failed to recover");
                cab.stopCockpit();
            }
            if(t==440){
                h.assertTrue(!cab.animationWorking() && vy<0,"standalone output leaked");
                level.removeBlock(local.above(2),false);
            }
            if(t==450){
                h.assertTrue(vy < -10,"cockpit removal triggered uncontrolled thrust");
                level.setChunkForced(270,256,false);
                h.succeed();
            }
        });
    }
    @GameTest(template="empty",timeoutTicks=260,batch="native_yaw")
    public static void nativeYaw(GameTestHelper h){turn(h,false);}

    @GameTest(template="empty",timeoutTicks=260,batch="native_cruise")
    public static void nativeCruise(GameTestHelper h){turn(h,true);}

    private static void turn(GameTestHelper h,boolean cruise){
        var level=h.getLevel();
        int chunk=cruise?280:276;
        var a=new BlockPos(chunk*16+8,160,4104);
        for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++)level.setChunkForced(chunk+i,256+j,true);
        level.getChunk(chunk,256);
        var positions=new java.util.ArrayList<BlockPos>();
        positions.add(a);
        level.setBlockAndUpdate(a,CockpitContent.CAB.get().defaultBlockState());
        for(int x:new int[]{-1,1}){
            positions.add(a.offset(x,0,0));
            level.setBlockAndUpdate(a.offset(x,0,0),Blocks.STONE.defaultBlockState());
        }
        if(cruise)for(int sign:new int[]{-1,1})for(boolean lift:new boolean[]{true,false}){
            var jet=lift?a.offset(0,0,sign):a.offset(2*sign,0,0);
            var face=lift?Direction.DOWN:sign>0?Direction.WEST:Direction.EAST;
            var motor=jet.relative(face.getOpposite());
            level.setBlockAndUpdate(jet,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,face));
            level.setBlockAndUpdate(motor,com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,face));
            positions.add(jet);
            positions.add(motor);
        }
        for(int x:new int[]{-1,1})for(int z:new int[]{-1,1})for(boolean lift:new boolean[]{true,false}){
            var jet=a.offset(x,0,z*(lift?1:2));
            var face=lift?Direction.DOWN:z>0?Direction.NORTH:Direction.SOUTH;
            var motor=jet.relative(face.getOpposite());
            level.setBlockAndUpdate(jet,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,face));
            level.setBlockAndUpdate(motor,com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,face));
            positions.add(jet);
            positions.add(motor);
        }
        var body=SubLevelAssemblyHelper.assembleBlocks(level,a,positions,new BoundingBox3i(
                a.getX()-3,a.getY(),a.getZ()-4,a.getX()+4,a.getY()+2,a.getZ()+5));
        var local=body.getPlot().getCenterBlock();
        var system=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).physicsSystem();
        var id=java.util.UUID.randomUUID();
        double[] peak=new double[2];
        h.onEachTick(()->{
            int t=(int)h.getTick()-5;
            if(t<0)return;
            var handle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            var cab=(com.vicoleagues.sablehorizon.compat.flight.NativeCockpit)level.getBlockEntity(local);
            if(t==0){
                for(var p:positions)if(level.getBlockEntity(local.offset(p.subtract(a))) instanceof CreativeMotorBlockEntity motor)
                    motor.generatedSpeed.setValue(256);
                handle.teleport(new Vector3d(chunk*16+8,180,4104),new Quaterniond());
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                        handle.getAngularVelocity(new Vector3d()).negate());
                system.updatePose(body);
                body.updateLastPose();
            }
            cab.pilot(id,t>=40&&t<140?(cruise?65:64):0,Direction.SOUTH);
            var q=body.logicalPose().orientation();
            var nose=q.transform(new Vector3d(0,0,1));
            var tilt=Math.toDegrees(Math.acos(Math.clamp(q.transform(new Vector3d(0,1,0)).y,-1,1)));
            double y=body.logicalPose().position().y();
            peak[0]=Math.max(peak[0],Math.abs(y-180));
            peak[1]=Math.max(peak[1],tilt);
            if(t%20==0)SableHorizon.LOG.info("NATIVE_YAW cruise={} t={} y={} nose={} peakY={} tilt={} count={} pos={}",cruise,t,y,nose,peak[0],peak[1],cab.telemetry(),body.logicalPose().position());
            if(t==220){
                for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++)level.setChunkForced(chunk+i,256+j,false);
                double finalSpeed=handle.getLinearVelocity(new Vector3d()).length();
                SableHorizon.LOG.info("TURN_END cruise={} speed={}",cruise,finalSpeed);
                h.assertTrue(finalSpeed<.5,"residual speed");
                if(cruise)h.assertTrue(body.logicalPose().position().distance(chunk*16+8,180,4104)>3,"did not move");
                h.assertTrue(cab.telemetry().controlled()==(cruise?12:8)&&nose.z<0 && peak[0]<.5 && peak[1]<2,"turn or height");
                cab.stopPilot(id);
                h.succeed();
            }
        });
    }
}
