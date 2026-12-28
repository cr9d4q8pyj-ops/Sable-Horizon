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

import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.NativeCockpit;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.UUID;
import java.util.ArrayList;

@GameTestHolder("sablehorizon_native")
@PrefixGameTestTemplate(false)
public final class IndependentTests {
    static ServerSubLevel assemble(GameTestHelper h,int origin,boolean asymmetric){
        var level=h.getLevel();
        var a=new BlockPos(origin,160,4104);
        level.getChunk(origin>>4,256);
        var positions=new java.util.ArrayList<BlockPos>();
        positions.add(a);
        level.setBlockAndUpdate(a,CockpitContent.CAB.get().defaultBlockState());
        for(int x:new int[]{-1,1}){
            positions.add(a.offset(x,0,0));
            level.setBlockAndUpdate(a.offset(x,0,0),CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.DOWN));
            var motor=a.offset(x,1,0);
            positions.add(motor);
            level.setBlockAndUpdate(motor,com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.DOWN));
        }
        for(int sign:new int[]{-1,1})for(boolean lift:new boolean[]{true,false}){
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

        positions.add(a.above());
        level.setBlockAndUpdate(a.above(),CockpitContent.LOOK_HERE.get().defaultBlockState().setValue(LookHereBlock.FACING,Direction.SOUTH));
        if(asymmetric){
            positions.add(a.offset(1,2,0));
            level.setBlockAndUpdate(a.offset(1,2,0),Blocks.STONE.defaultBlockState());
        }
        return SubLevelAssemblyHelper.assembleBlocks(level,a,positions,new BoundingBox3i(
                origin-3,160,4100,origin+4,163,4109));
    }
    static void start(ServerSubLevel sub,Vector3d point){
        var level=sub.getLevel();
        var cab=NavigationService.cockpit(sub);
        for(var holder:sub.getPlot().getLoadedChunks())for(var be:List.copyOf(holder.getChunk().getBlockEntities().values()))
            if(be instanceof CreativeMotorBlockEntity motor)motor.generatedSpeed.setValue(256);
        var offset=NavigationService.cockpitPosition(sub,cab).sub(sub.logicalPose().position());
        sub.logicalPose().orientation().transformInverse(offset);
        var handle=RigidBodyHandle.of(sub);
        handle.teleport(new Vector3d(point).sub(offset),new Quaterniond());
        handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),handle.getAngularVelocity(new Vector3d()).negate());
        SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);
        sub.updateLastPose();
    }
    @GameTest(template="empty",timeoutTicks=550,batch="native_damage")
    public static void damage(GameTestHelper h){
        var level=h.getLevel();
        level.setChunkForced(300,256,true);
        var sub=assemble(h,4808,true);
        var cab=(NativeCockpit)NavigationService.cockpit(sub);
        var p=cab.getBlockPos();
        var target=new Vector3d(4808,180,4104);
        double[] peak=new double[2];
        h.onEachTick(()->{
            int t=(int)h.getTick()-5;
            if(t<0)return;
            if(t==0){start(sub,target);cab.holdPosition(target,new Quaterniond());}
            if(t==80||t==160){
                var broken=p.offset(t==80?1:-1,0,0);
                level.removeBlock(broken.above(),false);
                level.removeBlock(broken,false);
            }
            if(t==250||t==290){
                var motor=(CreativeMotorBlockEntity)level.getBlockEntity(p.offset(0,1,1));
                motor.generatedSpeed.setValue(t==250?0:256);
            }
            var up=sub.logicalPose().orientation().transform(new Vector3d(0,1,0));
            var point=NavigationService.cockpitPosition(sub,cab);
            peak[0]=Math.max(peak[0],Math.abs(point.y-180));
            peak[1]=Math.max(peak[1],Math.toDegrees(Math.acos(Math.clamp(up.y,-1,1))));
            if(t%25==0)SableHorizon.LOG.info("DAMAGE t={} y={} tilt={} peak={} engines={}",t,point.y,Math.toDegrees(Math.acos(Math.clamp(up.y,-1,1))),peak,cab.telemetry().controlled());
            if(t==70||t==140||t==210||t==270||t==470)
                h.assertTrue(cab.telemetry().controlled()==(t==70?14:t==140?13:t==270?11:12),"wrong surviving engine count");
            if(t==470){
                level.setChunkForced(300,256,false);
                h.assertTrue(peak[1]<3 && Math.abs(point.y-180)<.5,"damage compensation failed");
                cab.stopCockpit();h.succeed();
            }
        });
    }

    private static NavigationData reload(NavigationData data,net.minecraft.server.level.ServerLevel level){
        try {
            var file=java.nio.file.Files.createTempFile("horizon-nav-",".dat");
            try {
                net.minecraft.nbt.NbtIo.writeCompressed(data.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),file);
                return NavigationData.load(net.minecraft.nbt.NbtIo.readCompressed(file,net.minecraft.nbt.NbtAccounter.unlimitedHeap()),level.registryAccess());
            } finally {java.nio.file.Files.deleteIfExists(file);}
        } catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
    }

    @GameTest(template="empty",timeoutTicks=5600,batch="independent_route")
    public static void route(GameTestHelper h){
        var level=h.getLevel();
        var container=SubLevelContainer.getContainer(level);
        level.setChunkForced(306,256,true);
        var sub=assemble(h,4904,false);
        // Known terrain fixture. No tickets remain along the offline route.
        for(int x=511;x<=515;x++)for(int z=511;z<=515;z++)level.getChunk(x,z);
        var id=sub.getUniqueId();
        var data=NavigationData.get(level);
        var stations=new ArrayList<NavigationData.Station>();
        for(int i=0;i<3;i++){
            var p=new BlockPos(8200+(i==1?32:0),160,8200+(i==2?32:0));
            level.setBlockAndUpdate(p,CockpitContent.STATION.get().defaultBlockState());
            stations.add(((MachineInfoBlockEntity)level.getBlockEntity(p)).station());
        }
        var route=new NavigationRoute(stations.stream().map(s->new NavigationRoute.Stop(s.id(),40)).toList(),178);
        var session=UUID.randomUUID();
        h.runAtTickTime(5,()->{
            start(sub,stations.getFirst().target());
            NavigationService.bind(level,sub,new UUID(0,0),UUID.randomUUID(),route);
            level.setChunkForced(306,256,false);
        });
        var phases=new java.util.HashSet<String>();
        int[] state={0,-1,-1,-1};
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<10)return;
            var b=data.bindings.get(id);
            h.assertTrue(b!=null && !b.stopped(),"route fault "+(b==null?"missing":b.fault));
            var live=(ServerSubLevel)container.getSubLevel(id);
            if(live==null){h.assertTrue(state[3]>0 && t-state[3]<60,"restore timeout");return;}
            var cab=(NativeCockpit)NavigationService.cockpit(live);
            var pos=NavigationService.cockpitPosition(live,cab);
            h.assertTrue(!b.status.equals("WAITING_BERTH"),"single ship queued for its own berth");
            boolean first=phases.add(b.status);
            if(t%100==0||first)SableHorizon.LOG.info("INDEPENDENT t={} visits={} next={} status={} p={} err={} active={}",t,state[0],b.next,b.status,pos,b.error,cab.telemetry().controlled());
            if(t>100)for(var station:stations)
                h.assertTrue(level.getChunkSource().getChunkNow(station.pos().getX()>>4,station.pos().getZ()>>4)==null,"station chunk loaded");
            if(state[0]==1&&state[1]<0&&b.status.equals("CRUISING")){
                state[1]=t;
                NavigationService.pause(level,id,true);
            }
            if(state[1]>0&&t-state[1]<20){cab.pilot(session,32,Direction.SOUTH);return;}
            if(state[1]>0&&t-state[1]==20){
                h.assertTrue(!cab.canPilot(UUID.randomUUID()),"pilot lock missing");
                cab.stopPilot(session);NavigationService.resumeFrom(level,id,1);return;
            }
            if(state[0]==2&&state[2]<0&&b.status.equals("CRUISING"))state[2]=t;
            if(state[2]>0&&(t-state[2]==0||t-state[2]==15)){
                for(var holder:live.getPlot().getLoadedChunks())for(var be:List.copyOf(holder.getChunk().getBlockEntities().values()))
                    if(be instanceof CreativeMotorBlockEntity motor)motor.generatedSpeed.setValue(t==state[2]?0:256);
            }
            if(state[2]>0&&t-state[2]==10)h.assertTrue(cab.telemetry().controlled()==0,"power loss not applied");
            if(state[0]==3 && state[3]<0 && b.status.equals("CRUISING")){
                state[3]=t;
                var holding=container.getHoldingChunkMap();
                holding.saveAll();

                com.vicoleagues.sablehorizon.server.RetentionManager.unanchor(level,id);
                holding.moveToUnloaded(live,new net.minecraft.world.level.ChunkPos(BlockPos.containing(pos.x,pos.y,pos.z)));
                data.bindings.put(id,b);
                holding.saveAll();
                var restored=reload(data,level).bindings.get(id);
                h.assertTrue(restored.next==b.next && restored.flight.phase()==b.flight.phase(),"phase lost");
                h.assertTrue(container.getSubLevel(id)==null&&restored.pointer!=null,"missing disk pointer");
                data.bindings.put(id,restored);
                SableHorizon.LOG.info("ROUTE_RELOAD id={} pointer={}",id,restored.pointer);
                return;
            }
            if(b.status.equals("AT_STATION")&&b.next==state[0]%3){
                h.assertTrue(pos.distance(stations.get(b.next).target())<1,"missed dock");
                SableHorizon.LOG.info("DOCKED stop={} t={} err={}",b.next,t,pos.distance(stations.get(b.next).target()));
                if(++state[0]==4){
                    h.assertTrue(state[1]>0&&state[2]>0&&state[3]>0&&live!=sub&&phases.containsAll(List.of("CLIMBING","ALIGNING_DEPARTURE","ALIGNING_ARRIVAL","DESCENDING","CRUISING","PAUSED")),"incomplete route");
                    NavigationService.unbind(level,id);
                    h.succeed();
                }
            }
        });
    }
}
