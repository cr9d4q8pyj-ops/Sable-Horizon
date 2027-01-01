package com.vicoleagues.sablehorizon.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.EngineControlState;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_plane")
@PrefixGameTestTemplate(false)
public final class AirplaneDriveTests {
    @GameTest(template="empty")
    public static void localHeading(GameTestHelper h) {
        for(var heading:Direction.Plane.HORIZONTAL){
            var right=heading.getClockWise();
            var arm=new Vector3d(right.getStepX(),18,right.getStepZ());
            var center=new Vector3d(heading.getStepX(),-25,heading.getStepZ()).mul(39);
            h.assertTrue(com.vicoleagues.sablehorizon.aero.AirplaneDrive.rightShare(arm,heading)==1
                    && com.vicoleagues.sablehorizon.aero.AirplaneDrive.rightShare(arm.negate(),heading)==0
                    && com.vicoleagues.sablehorizon.aero.AirplaneDrive.rightShare(center,heading)==.5,
                    "left/right changed with local heading "+heading);
        }
        h.succeed();
    }

    private static final double STEP = .01;
    private static final BlockPos LEFT = new BlockPos(-2,1,1);
    private static final BlockPos RIGHT = new BlockPos(2,0,0);
    private static final BlockPos SINGLE = new BlockPos(0,1,0);

    private record Rig(GameTestHelper h, BlockPos origin, ServerSubLevel sub, List<BlockPos> offsets, UUID pilot) {
        BlockPos local() { return sub.getPlot().getCenterBlock(); }
        CockpitControl cab() { return (CockpitControl)h.getLevel().getBlockEntity(local()); }
        ShaftThruster.Motor jet(BlockPos offset) {
            return (ShaftThruster.Motor)h.getLevel().getBlockEntity(local().offset(offset));
        }
        void input(int keys) { cab().pilot(pilot,keys,Direction.NORTH); }
        void finish() {
            cab().stopCockpit();
            h.getLevel().setChunkForced(origin.getX()>>4,origin.getZ()>>4,false);
            h.succeed();
        }

        // One synchronous substep excludes gravity and drag. Tick all actors to catch duplicate jet impulses.
        void check(String stage,double yaw,double left,double right) {
            var handle=RigidBodyHandle.of(sub);
            var q=new Quaterniond().rotateY(yaw);
            handle.teleport(new Vector3d(origin.getX(),180,origin.getZ()),q);
            SubLevelContainer.getContainer(h.getLevel()).physicsSystem().updatePose(sub);
            sub.updateLastPose();
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate(),
                    handle.getAngularVelocity(new Vector3d()).negate());
            var before=handle.getLinearVelocity(new Vector3d());
            var spin=handle.getAngularVelocity(new Vector3d());
            var control=cab();
            ((BlockEntitySubLevelActor)control).sable$physicsTick(sub,handle,STEP);
            for(var offset:offsets)jet(offset).sable$physicsTick(sub,handle,STEP);
            var force=q.transformInverse(handle.getLinearVelocity(new Vector3d()).sub(before))
                    .mul(sub.getMassTracker().getMass()/STEP);
            var deltaOmega=handle.getAngularVelocity(new Vector3d()).sub(spin);
            var drive=control.airplane();
            SableHorizon.LOG.info("PLANE {} yaw={} left={} right={} force={} deltaOmega={}",
                    stage,yaw,drive.left(),drive.right(),force,deltaOmega);
            h.assertTrue(Math.abs(drive.left()-left)<1e-5 && Math.abs(drive.right()-right)<1e-5,
                    stage+" incorrect side split");
            h.assertTrue(force.distance(new Vector3d(0,0,-left-right))<.01,
                    stage+" wrong direction, missing or duplicate thrust "+force);
            h.assertTrue(deltaOmega.length()<1e-6,stage+" engine location caused torque "+deltaOmega);
        }
    }

    private static Rig assemble(GameTestHelper h,int x,boolean twin) {
        var level=h.getLevel();
        var p=new BlockPos(x,180,9416);
        level.setChunkForced(x>>4,p.getZ()>>4,true);
        level.getChunkAt(p);
        var parts=new ArrayList<BlockPos>();
        level.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.NORTH));
        parts.add(p);
        if(twin)for(var bridge:List.of(p.above(),p.above().west(),p.east())) {
            level.setBlockAndUpdate(bridge,Blocks.OAK_PLANKS.defaultBlockState());
            parts.add(bridge);
        }
        var offsets=twin?List.of(LEFT,RIGHT):List.of(SINGLE);
        for(var offset:offsets) {
            var jet=p.offset(offset);
            level.setBlockAndUpdate(jet,CockpitContent.THRUSTER.get().defaultBlockState()
                    .setValue(ShaftThruster.FACING,Direction.SOUTH));
            level.setBlockAndUpdate(jet.north(),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(DirectionalBlock.FACING,Direction.SOUTH));
            parts.add(jet);
            parts.add(jet.north());
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,p,parts,new BoundingBox3i(
                x-2,180,p.getZ()-1,x+3,182,p.getZ()+2));
        var rig=new Rig(h,p,sub,offsets,UUID.randomUUID());
        h.runAtTickTime(5,()->{
            rig.cab().stopCockpit();
            rig.cab().tuning().mode(TransportMode.AIRPLANE);
            for(var offset:offsets) {
                var source=(CreativeMotorBlockEntity)level.getBlockEntity(rig.local().offset(offset).north());
                source.generatedSpeed.setValue(!twin?128:offset.equals(LEFT)?64:160);
            }
        });
        return rig;
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void asymmetricPair(GameTestHelper h) {
        var rig=assemble(h,9544,true);
        h.runAtTickTime(16,()->{
            h.assertTrue(rig.jet(LEFT).thrust()==64 && rig.jet(RIGHT).thrust()==160,"asymmetric shafts not at speed");
            rig.check("unpiloted",0,0,0);
            rig.input(32);
            rig.check("no hover key",0,0,0);
            h.assertTrue(!rig.cab().canPilot(UUID.randomUUID()),"second pilot took over");
            rig.cab().pilot(rig.pilot(),1,Direction.SOUTH);
            rig.check("reverse nozzles",0,0,0);
            rig.input(1);
            for(double yaw:new double[]{0,Math.PI/2,Math.PI,-Math.PI/2})
                rig.check("pair",yaw,64,160);
        });
        h.runAtTickTime(17,()->{
            EngineControlState.enabled(rig.jet(LEFT),false);
            rig.input(1);
            rig.check("right only",Math.PI/2,0,160);
        });
        h.runAtTickTime(18,()->{
            EngineControlState.enabled(rig.jet(LEFT),true);
            rig.input(0);
            rig.check("released",0,0,0);
            rig.input(1);
            rig.check("restored",0,64,160);
            rig.cab().stopPilot(rig.pilot());
            rig.check("exited",0,0,0);
            h.getLevel().removeBlock(rig.local().offset(RIGHT).north(),false);
        });
        h.runAtTickTime(24,()->{
            h.assertTrue(rig.jet(RIGHT).thrust()==0,"removed motor still drives shaft");
            rig.input(1);
            rig.check("left only",-Math.PI/2,64,0);
            rig.finish();
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void centerlineAndTimeout(GameTestHelper h) {
        var rig=assemble(h,9576,false);
        h.runAtTickTime(16,()->{
            h.assertTrue(rig.jet(SINGLE).thrust()==128,"centerline shaft not at speed");
            rig.input(1);
            rig.check("centerline",0,64,64);
        });
        // Sample on both sides of the 11-tick deadman boundary, while the rig is still in the forced chunk.
        h.runAtTickTime(26,()->rig.check("last valid input",0,64,64));
        h.runAtTickTime(27,()->{
            h.assertTrue(rig.jet(SINGLE).thrust()==128,"timeout test lost power");
            rig.check("timeout",0,0,0);
            h.assertTrue(!rig.cab().piloted(),"stale input retained pilot");
            rig.finish();
        });
    }
}
