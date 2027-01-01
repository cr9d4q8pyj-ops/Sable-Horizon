package com.vicoleagues.sablehorizon.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_plane")
@PrefixGameTestTemplate(false)
public final class MergedEngineTests {
    private static BlockPos site(ServerLevel level,int x) {
        var p=new BlockPos(x,180,9416);
        level.setChunkForced(x>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        return p;
    }

    private static void finish(GameTestHelper h,BlockPos p) {
        h.getLevel().setChunkForced(p.getX()>>4,p.getZ()>>4,false);
        h.succeed();
    }

    private static ShaftThruster.Motor jet(ServerLevel level,BlockPos p) {
        return (ShaftThruster.Motor)level.getBlockEntity(p);
    }

    private static List<BlockPos> square(ServerLevel level,BlockPos p,Direction facing,int n) {
        var positions=new ArrayList<BlockPos>();
        var state=CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,facing);
        var horizontal=facing.getAxis()==Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        var vertical=facing.getAxis()==Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
        for(int y=0;y<n;y++)for(int x=0;x<n;x++){
            var pos=p.relative(horizontal,x).relative(vertical,y);
            level.setBlockAndUpdate(pos,state);
            positions.add(pos);
        }
        return positions;
    }

    private static BlockPos checkGroup(GameTestHelper h,List<BlockPos> positions,int n,double expected) {
        var level=h.getLevel();
        var center=new Vector3d();
        for(var p:positions)center.add(p.getX()+.5,p.getY()+.5,p.getZ()+.5);
        center.div(positions.size());
        BlockPos primary=null;
        for(var p:positions){
            var motor=jet(level,p);
            h.assertTrue(motor!=null && motor.size()==n && motor.center().distance(center)<1e-6,
                    "wrong "+n+"x"+n+" member or center at "+p);
            if(motor.primary()){
                h.assertTrue(primary==null,"multiple primaries at "+p);
                primary=p;
                h.assertTrue(Math.abs(motor.thrust()-expected)<.001,
                        n+"x"+n+" expected "+expected+" N, got "+motor.thrust()+" N");
                h.assertTrue(Math.abs(Math.abs(motor.rotorRpm())-expected/(n==2?5:12))<.001,
                        "effective RPM at "+p+" got "+motor.rotorRpm());
            }else h.assertTrue(motor.thrust()==0 && motor.rotorRpm()==0,"duplicate member output at "+p);
        }
        h.assertTrue(primary!=null,"missing primary for "+n+"x"+n);
        return primary;
    }

    private static void checkSingle(GameTestHelper h,BlockPos p) {
        var motor=jet(h.getLevel(),p);
        h.assertTrue(motor!=null && motor.size()==1 && motor.primary(),"not an independent jet at "+p);
    }

    @GameTest(template="empty")
    public static void transformedParts(GameTestHelper h) {
        var level=h.getLevel();
        var origin=site(level,9800);
        for(var face:Direction.values())for(int n:new int[]{2,3}){
            var cells=square(level,origin,face,n);
            var master=jet(level,origin);
            h.assertTrue(master.toggleMerge(),"could not merge fixture");
            for(var axis:Direction.Axis.values())for(var mirror:net.minecraft.world.level.block.Mirror.values()){
                var t=new com.simibubi.create.content.contraptions.StructureTransform(BlockPos.ZERO,axis,
                        net.minecraft.world.level.block.Rotation.CLOCKWISE_90,mirror);
                var moved=new ArrayList<ShaftThruster.Motor>();
                for(var p:cells){
                    var state=t.apply(level.getBlockState(p));
                    var point=t.applyWithoutOffset(p.subtract(origin));
                    moved.add(new ShaftThruster.Motor(point,state));
                }
                var first=moved.getFirst();
                h.assertTrue(moved.stream().filter(ShaftThruster.Motor::primary).count()==1
                        && moved.stream().allMatch(m->m.anchor().equals(first.anchor())
                        && m.center().equals(first.center()) && m.size()==n),
                        "lost group during "+face+"/"+axis+"/"+mirror);
            }
            var primary=master.controller();
            com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(primary,false);
            h.assertTrue(cells.stream().allMatch(p->jet(level,p).controller()==primary &&
                    !com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(jet(level,p))),"group disable failed");
            com.vicoleagues.sablehorizon.cockpit.EngineControlState.enabled(primary,true);
            h.assertTrue(master.toggleMerge(),"split after control change failed");
            for(var p:cells)level.removeBlock(p,false);
        }
        SableHorizon.LOG.info("MERGE 108 Create rotation and mirror layouts verified");
        finish(h,origin);
    }

    @GameTest(template="empty")
    public static void mergeAllFaces(GameTestHelper h) {
        var level=h.getLevel();
        var origin=site(level,9704);
        int row=0;
        for(var face:Direction.values())for(int n:new int[]{2,3}){
            var cells=square(level,origin.above(row++*5),face,n);
            for(var p:cells)checkSingle(h,p);
            // A 3x3 corner also belongs to a valid 2x2. The larger square must win.
            h.assertTrue(jet(level,cells.getFirst()).toggleMerge(),"merge failed for "+face+" x"+n);
            var primary=checkGroup(h,cells,n,0);
            var other=cells.getFirst().equals(primary)?cells.getLast():cells.getFirst();
            h.assertTrue(jet(level,other).toggleMerge(),"non-primary could not split group");
            for(var p:cells)checkSingle(h,p);
        }
        SableHorizon.LOG.info("MERGE six orientations and both tiers split correctly");
        finish(h,origin);
    }

    @GameTest(template="empty",timeoutTicks=50)
    public static void rejectAndRepair(GameTestHelper h) {
        var level=h.getLevel();
        var origin=site(level,9736);
        var bad=square(level,origin,Direction.SOUTH,2);
        level.setBlockAndUpdate(bad.getLast(),CockpitContent.THRUSTER.get().defaultBlockState()
                .setValue(ShaftThruster.FACING,Direction.NORTH));
        h.assertTrue(!jet(level,origin).toggleMerge(),"accepted reversed nozzle");
        for(var p:bad)checkSingle(h,p);
        var row=origin.above(5);
        square(level,row,Direction.SOUTH,2);
        square(level,row.east(),Direction.SOUTH,2);
        h.assertTrue(!jet(level,row.east()).toggleMerge(),"arbitrarily picked one of two equal squares");
        var small=square(level,origin.above(10),Direction.UP,2);
        var large=square(level,origin.above(15),Direction.SOUTH,3);
        h.assertTrue(jet(level,small.getFirst()).toggleMerge() && jet(level,large.get(4)).toggleMerge(),"setup failed");
        var controller=checkGroup(h,small,2,0);
        var master=checkGroup(h,large,3,0);
        var member=large.getLast().equals(master)?large.getFirst():large.getLast();
        h.runAtTickTime(2,()->{
            level.removeBlock(controller,false);
            level.removeBlock(member,false);
        });
        h.runAtTickTime(5,()->{
            for(var p:small)if(!p.equals(controller))checkSingle(h,p);
            for(var p:large)if(!p.equals(member))checkSingle(h,p);
            SableHorizon.LOG.info("MERGE invalid geometry rejected, broken groups returned to singles");
            finish(h,origin);
        });
    }

    private static void power(ServerLevel level,BlockPos nozzle,int rpm){
        ((CreativeMotorBlockEntity)level.getBlockEntity(nozzle.north())).generatedSpeed.setValue(rpm);
    }

    private static void load(GameTestHelper h,BlockPos pos,float expected){
        var m=jet(h.getLevel(),pos);
        h.assertTrue(m.hasNetwork() && Math.abs(m.calculateStressApplied()-expected)<.001
                && Math.abs(m.getOrCreateNetwork().members.getOrDefault(m,-1f)-expected)<.001,
            "unexpected Create network load at "+pos+" wanted "+expected+" got "+m.calculateStressApplied());
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void everyInputPort(GameTestHelper h){
        var level=h.getLevel();
        var base=site(level,9880);
        var rigs=new ArrayList<List<BlockPos>>();
        for(int n=2;n<=3;n++)for(int port=0;port<n*n;port++){
            var group=square(level,base.above(rigs.size()*5),Direction.SOUTH,n);
            rigs.add(group);
            var selected=group.get(port);
            h.assertTrue(jet(level,selected).toggleMerge(),"Merge before connecting port "+port);
            level.setBlockAndUpdate(selected.north(),AllBlocks.SHAFT.getDefaultState()
                    .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,Direction.Axis.Z));
            level.setBlockAndUpdate(selected.north(2),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(DirectionalBlock.FACING,Direction.SOUTH));
            power(level,selected.north(),(port&1)==0?128:-128);
        }
        h.runAtTickTime(20,()->{
            for(int i=0;i<rigs.size();i++){
                var group=rigs.get(i);
                boolean small=i<4;
                checkGroup(h,group,small?2:3,small?640:1536);
                var chosen=group.get(small?i:i-4);
                load(h,chosen,small?32:72);
                for(var pos:group)if(!pos.equals(chosen)){
                    h.assertTrue(jet(level,pos).getSpeed()==0,"Power leaked into disconnected input "+pos);
                }
                level.removeBlock(chosen.north(),false);
            }
        });
        h.runAtTickTime(30,()->{
            for(var group:rigs)checkGroup(h,group,group.size()==4?2:3,0);
            SableHorizon.LOG.info("MERGE ports=13 rpm=128 thrust=640/1536 load=32/72 disconnected=off");
            finish(h,base);
        });
    }

    @GameTest(template="empty",timeoutTicks=65)
    public static void signedRotorSpeed(GameTestHelper h){
        var level=h.getLevel();
        var origin=site(level,9928);
        var cells=square(level,origin,Direction.SOUTH,3);
        h.assertTrue(jet(level,cells.getLast()).toggleMerge(),"merge failed");
        for(var p:List.of(cells.getFirst(),cells.getLast())){
            level.setBlockAndUpdate(p.north(),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(DirectionalBlock.FACING,Direction.SOUTH));
            power(level,p,p.equals(origin)?40:-144);
        }
        h.runAtTickTime(18,()->{
            var hub=checkGroup(h,cells,3,1104);
            h.assertTrue(jet(level,hub).rotorRpm()==92,"mixed drive must retain first active sign");
            level.removeBlock(origin.north(),false);
        });
        h.runAtTickTime(33,()->{
            var hub=checkGroup(h,cells,3,1728);
            h.assertTrue(jet(level,hub).rotorRpm()==-144,"reference must transfer to last port");
            level.removeBlock(cells.getLast().north(),false);
        });
        h.runAtTickTime(48,()->{
            checkGroup(h,cells,3,0);
            SableHorizon.LOG.info("ROTOR +40/-144 -> +92 RPM, transfer -144 RPM, stop 0, 1104/1728/0 N");
            finish(h,origin);
        });
    }

    @GameTest(template="empty",timeoutTicks=90)
    public static void singleShaftDrivesWholeRotor(GameTestHelper h){
        var level=h.getLevel();
        var p=site(level,9848);
        var groups=List.of(square(level,p,Direction.SOUTH,2),square(level,p.above(5),Direction.SOUTH,3));
        for(var group:groups){
            var port=group.getLast();
            h.assertTrue(jet(level,port).toggleMerge()&&!jet(level,port).primary(),"expected corner input");
            level.setBlockAndUpdate(port.north(),AllBlocks.SHAFT.getDefaultState()
                    .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,Direction.Axis.Z));
            level.setBlockAndUpdate(port.north(2),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(DirectionalBlock.FACING,Direction.SOUTH));
            power(level,port.north(),-96);
        }
        h.runAtTickTime(13,()->{
            for(var group:groups){
                boolean small=group.size()==4;
                var hub=checkGroup(h,group,small?2:3,small?480:1152);
                h.assertTrue(jet(level,hub).rotorRpm()==-96,"single corner rotation");
                load(h,group.getLast(),small?32:72);
                var second=group.get(1);
                level.setBlockAndUpdate(second.north(),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                        .setValue(DirectionalBlock.FACING,Direction.SOUTH));
                power(level,second,96);
            }
        });
        h.runAtTickTime(25,()->{
            for(var group:groups){
                boolean small=group.size()==4;
                var hub=checkGroup(h,group,small?2:3,small?480:1152);
                h.assertTrue(jet(level,hub).rotorRpm()==96,"reference port");
                load(h,group.getLast(),small?16:36);
                load(h,group.get(1),small?16:36);
                level.removeBlock(group.getLast().north(),false);
            }
        });
        h.runAtTickTime(37,()->{
            for(var group:groups){
                boolean small=group.size()==4;
                var hub=checkGroup(h,group,small?2:3,small?480:1152);
                h.assertTrue(jet(level,hub).rotorRpm()==96,"reference port");
                load(h,group.get(1),small?32:72);
                level.removeBlock(group.get(1).north(),false);
            }
        });
        h.runAtTickTime(50,()->{
            for(var group:groups){
                checkGroup(h,group,group.size()==4?2:3,0);
                level.setBlockAndUpdate(group.getLast().north(),AllBlocks.SHAFT.getDefaultState()
                        .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,Direction.Axis.Z));
            }
        });
        h.runAtTickTime(62,()->{
            for(var group:groups){
                var hub=checkGroup(h,group,group.size()==4?2:3,group.size()==4?480:1152);
                h.assertTrue(jet(level,hub).rotorRpm()==-96,"reconnection rotation");
                h.assertTrue(jet(level,group.getFirst()).toggleMerge(),"split under power");
            }
        });
        h.runAtTickTime(70,()->{
            for(var group:groups){
                load(h,group.getLast(),8);
                h.assertTrue(jet(level,group.getLast()).thrust()==96,"shaft lost after split");
            }
            SableHorizon.LOG.info("MERGE single-shaft 96 RPM -> 480/1152 N, load 32/72, double share, disconnect and split passed");
            finish(h,p);
        });
    }

    private static void impulse(GameTestHelper h,ServerSubLevel sub,List<BlockPos> small,List<BlockPos> large,
                                double left,double right) {
        var level=h.getLevel();
        var first=checkGroup(h,small,2,left);
        var second=checkGroup(h,large,3,right);
        var layout=NativeEngine.Layout.read(sub);
        h.assertTrue(layout.fault()==null && layout.engines().size()==2
                && layout.engines().containsAll(List.of(first,second)),"expected two merged engine primaries");
        var cab=(CockpitControl)level.getBlockEntity(sub.getPlot().getCenterBlock());
        var handle=RigidBodyHandle.of(sub);
        var pilot=UUID.randomUUID();
        var velocity=handle.getLinearVelocity(new Vector3d());
        var spin=handle.getAngularVelocity(new Vector3d());
        double dt=.01;
        cab.pilot(pilot,1,Direction.NORTH);
        ((BlockEntitySubLevelActor)cab).sable$physicsTick(sub,handle,dt);
        // Include every member's own physics callback to catch a second, off-centre impulse.
        for(var group:List.of(small,large))for(var p:group)jet(level,p).sable$physicsTick(sub,handle,dt);
        var force=sub.logicalPose().orientation().transformInverse(handle.getLinearVelocity(new Vector3d()).sub(velocity))
                .mul(sub.getMassTracker().getMass()/dt);
        var delta=handle.getAngularVelocity(new Vector3d()).sub(spin);
        var drive=cab.airplane();
        SableHorizon.LOG.info("MERGE left={} right={} force={} deltaOmega={}",drive.left(),drive.right(),force,delta);
        h.assertTrue(Math.abs(drive.left()-left)<.001 && Math.abs(drive.right()-right)<.001,"wrong merged output or side");
        h.assertTrue(force.distance(new Vector3d(0,0,-left-right))<.01 && delta.length()<1e-6,
                "missing, duplicate or off-centre impulse");
        cab.stopPilot(pilot);
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void assembledShaftGroups(GameTestHelper h) {
        var level=h.getLevel();
        var p=site(level,9768);
        level.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.NORTH));
        level.setBlockAndUpdate(p.west(),Blocks.OAK_PLANKS.defaultBlockState());
        var parts=new ArrayList<>(List.of(p,p.west()));
        var small=square(level,p.west(3),Direction.SOUTH,2);
        var large=square(level,p.east(),Direction.SOUTH,3);
        for(var group:List.of(small,large)){
            h.assertTrue(jet(level,group.getFirst()).toggleMerge(),"merge before assembly failed");
            for(var pos:group){
                level.setBlockAndUpdate(pos.north(),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                        .setValue(DirectionalBlock.FACING,Direction.SOUTH));
                parts.add(pos);
                parts.add(pos.north());
            }
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,parts,new BoundingBox3i(
                p.getX()-3,p.getY(),p.getZ()-1,p.getX()+4,p.getY()+3,p.getZ()+1));
        var local=sub.getPlot().getCenterBlock();
        var shift=local.subtract(p);
        var left=small.stream().map(pos->pos.offset(shift)).toList();
        var right=large.stream().map(pos->pos.offset(shift)).toList();
        h.runAtTickTime(5,()->{
            var cab=(CockpitControl)level.getBlockEntity(local);
            cab.stopCockpit();
            cab.tuning().mode(TransportMode.AIRPLANE);
            for(var group:List.of(left,right))for(var pos:group)power(level,pos,128);
        });
        h.runAtTickTime(16,()->{
            impulse(h,sub,left,right,640,1536);
            for(var group:List.of(left,right))power(level,group.getLast(),-64);
        });
        h.runAtTickTime(26,()->{
            impulse(h,sub,left,right,560,12*(8*128+64)/9.0);
            for(var group:List.of(left,right))level.removeBlock(group.getLast().north(),false);
        });
        h.runAtTickTime(36,()->{
            impulse(h,sub,left,right,640,1536);
            finish(h,p);
        });
    }
}
