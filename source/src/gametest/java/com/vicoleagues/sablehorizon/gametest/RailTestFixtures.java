package com.vicoleagues.sablehorizon.gametest;

import com.crystaelix.simurail.content.SimurailBlocks;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import net.createmod.catnip.data.Couple;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.OwnedPhysicsBody;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.compat.simurail.SimurailIntegration;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class RailTestFixtures {
    static void straight(GameTestHelper helper) {
        straight(helper, "normal");
    }
    static void straight(GameTestHelper helper, String mode) {
        helper.assertTrue(CompatibilityGate.simurailAvailable, CompatibilityGate.simurailReason);
        var level = helper.getLevel();
        var container = SubLevelContainer.getContainer(level);
        BlockPos rail = switch (mode) {
            case "damage" -> new BlockPos(4096, 100, 12288);
            case "end" -> new BlockPos(4096, 100, 16384);
            case "precision" -> new BlockPos(262144, 100, 262144);
            default -> new BlockPos(4096, 100, 8192);
        };
        var trackState = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        int extent = mode.equals("normal") ? 1024 : 128;
        for (int x = -extent; x <= extent; x++) level.setBlock(rail.offset(x, 0, 0), trackState, Block.UPDATE_CLIENTS);
        // Create caps a single propagation scan; register the entire long fixture
        // before admission rather than pretending unregistered rails are known.
        for (int x = -extent; x <= extent; x += 128) TrackPropagator.onRailAdded(level, rail.offset(x, 0, 0), trackState);
        TrackPropagator.onRailAdded(level, rail, trackState);
        BlockPos bogeyPos = rail.above();
        BlockPos motorPos = bogeyPos.west();
        level.setBlock(motorPos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(bogeyPos, SimurailBlocks.PHYSICS_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), Block.UPDATE_ALL);
        var train = SubLevelAssemblyHelper.assembleBlocks(level, bogeyPos, List.of(bogeyPos, motorPos),
                new BoundingBox3i(motorPos.getX(), motorPos.getY(), motorPos.getZ(), bogeyPos.getX()+1, bogeyPos.getY()+1, bogeyPos.getZ()+1));
        BlockPos local = train.getPlot().getCenterBlock();
        var bogey = (PhysicsBogeyBlockEntity) level.getBlockEntity(local);
        bogey.init();
        try {
            // Run the normal initial track lookup before the first world tick;
            // this remote setup area deliberately has no ticking chunk tickets.
            var update = bogey.getAxle(true).getClass().getDeclaredMethod("updateTrack", dev.ryanhcode.sable.sublevel.ServerSubLevel.class, double.class);
            update.setAccessible(true);
            update.invoke(bogey.getAxle(true), train, 0.1);
            update.invoke(bogey.getAxle(false), train, 0.1);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("fixture initial track lookup failed", exception);
        }
        helper.assertTrue(bogey.getAxle(true).hasTrack() && bogey.getAxle(false).hasTrack(), "fixture bogey failed to find physical tracks");
        NavigationFixtures.bind(helper,train);
        if (mode.equals("normal")) {
            var graph = bogey.getAxle(true).getTrackGraph();
            SableHorizon.LOG.info("RAIL_TEST straight graphEnds={}", graph.getNodes().stream()
                    .filter(n -> graph.getConnectionsFrom(graph.locateNode(n)).size()==1).map(n -> n.getLocation().toString()).toList());
        }
        final double startX = train.logicalPose().position().x;
        helper.runAtTickTime(5, () -> ((CreativeMotorBlockEntity)level.getBlockEntity(local.west())).generatedSpeed.setValue(mode.equals("end") ? 32 : 8));
        if (!mode.equals("normal")) {
            if (mode.equals("damage")) helper.runAtTickTime(120, () -> {
                var graph = bogey.getAxle(true).getTrackGraph();
                var edge = bogey.getAxle(true).getTrackPoint().edge;
                graph.disconnectNodes(edge.node1, edge.node2);
            });
            helper.runAtTickTime(400, () -> {
                var diagnostic = com.vicoleagues.sablehorizon.navigation.NavigationData.get(level).bindings.get(train.getUniqueId());
                String reason = diagnostic.fault;
                String expected = switch (mode) { case "damage" -> "TRACK_EDGE_CHANGED"; case "end" -> "KNOWN_ROUTE_END_AHEAD"; default -> "PHYSICS_MOTION_MISMATCH"; };
                helper.assertTrue(expected.equals(reason), "wrong freeze reason: " + reason + ", expected=" + expected);
                helper.assertTrue(container.getSubLevel(train.getUniqueId()) == null, "frozen structure still ticking");
                helper.assertTrue(container.getHoldingChunkMap().getHoldingSubLevel(train.getUniqueId()) != null, "native holding data missing");
                helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(), "freeze created a loading ticket");
                SableHorizon.LOG.info("RAIL_TEST safety mode={} reason={}", mode, reason);
                RetentionManager.unanchor(level, train.getUniqueId());
                helper.succeed();
            });
            return;
        }
        int duration = Integer.getInteger("sablehorizon.railTestTicks", 600);
        helper.onEachTick(() -> {
            if (helper.getTick() < 20 || !RetentionManager.shouldRetain(train)) return;
            var bounds = train.boundingBox().chunkBoundsFrom();
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                helper.assertTrue(level.getChunkSource().getChunkNow(x, z) == null, "rail region unexpectedly loaded");
            }
        });
        helper.runAtTickTime(duration, () -> {
            var entry = RetentionManager.entries(level).stream().filter(e -> e.id.equals(train.getUniqueId())).findFirst().orElseThrow();
            helper.assertTrue(entry.frozenReason == null, "train froze: " + entry.frozenReason);
            helper.assertTrue(entry.unloadedTicks >= duration-5, "track region did not unload: " + entry.unloadedTicks);
            helper.assertTrue(bogey.getAxle(true).hasTrack() && bogey.getAxle(false).hasTrack(), "axles lost their track");
            long auxiliary = 0;
            for (var object : container.physicsSystem().getArbitraryObjects()) {
                if (object instanceof OwnedPhysicsBody owned && owned.horizon$getParent() == train) auxiliary++;
            }
            helper.assertTrue(auxiliary >= 1, "bogey auxiliary body was removed");
            double travel = train.logicalPose().position().x - startX;
            long queries = ((SimurailIntegration) RailIntegration.hooks).fallbackQueries(level, train.getUniqueId());
            helper.assertTrue(Math.abs(travel) > 8, "train failed to move along route: " + travel + "; rpm=" + bogey.getSpeed());
            helper.assertTrue(queries > 0, "offline track finder was not exercised");
            helper.assertTrue(Math.abs(train.logicalPose().position().z - (rail.getZ()+0.5)) < 1, "train left the straight rail");
            helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(), "native force-load tickets appeared");
            SableHorizon.LOG.info("RAIL_TEST straight unloadedTicks={} travel={} auxiliary={} fallbackQueries={} rpm={}",
                    entry.unloadedTicks, travel, auxiliary, queries, bogey.getSpeed());
            RetentionManager.unanchor(level, train.getUniqueId());
            helper.succeed();
        });
    }

    static void loop(GameTestHelper helper, boolean sloped) {
        helper.assertTrue(CompatibilityGate.simurailAvailable, CompatibilityGate.simurailReason);
        var level = helper.getLevel();
        int x0 = sloped ? 12288 : 8192;
        int z0 = 12288;
        BlockPos[] points = {new BlockPos(x0,100,z0),new BlockPos(x0+16,sloped?104:100,z0+16),
                new BlockPos(x0,100,z0+32),new BlockPos(x0-16,100,z0+16)};
        Direction[] tangents = {Direction.EAST,Direction.SOUTH,Direction.WEST,Direction.NORTH};
        for (int i=0;i<4;i++) level.setBlock(points[i], AllBlocks.TRACK.getDefaultState()
                .setValue(TrackBlock.SHAPE, tangents[i].getAxis()==Direction.Axis.X?TrackShape.XO:TrackShape.ZO)
                .setValue(TrackBlock.HAS_BE,true), Block.UPDATE_CLIENTS);
        for (int i=0;i<4;i++) {
            int next=(i+1)%4;
            var stateA=level.getBlockState(points[i]); var stateB=level.getBlockState(points[next]);
            Vec3 dirA=Vec3.atLowerCornerOf(tangents[i].getNormal());
            Vec3 dirB=Vec3.atLowerCornerOf(tangents[next].getOpposite().getNormal());
            var track=(TrackBlock)stateA.getBlock();
            var trackB=(TrackBlock)stateB.getBlock();
            var curve=new BezierConnection(Couple.create(points[i],points[next]),
                    Couple.create(track.getCurveStart(level,points[i],stateA,dirA),trackB.getCurveStart(level,points[next],stateB,dirB)),
                    Couple.create(dirA,dirB),Couple.create(new Vec3(0,1,0),new Vec3(0,1,0)),true,false,track.getMaterial());
            ((TrackBlockEntity)level.getBlockEntity(points[i])).addConnection(curve);
            ((TrackBlockEntity)level.getBlockEntity(points[next])).addConnection(curve.secondary());
        }
        TrackPropagator.onRailAdded(level,points[0],level.getBlockState(points[0]));
        BlockPos bogeyPos=points[0].above();BlockPos motorPos=bogeyPos.west();
        level.setBlock(motorPos,AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING,Direction.EAST),Block.UPDATE_ALL);
        level.setBlock(bogeyPos,SimurailBlocks.PHYSICS_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST),Block.UPDATE_ALL);
        var train=SubLevelAssemblyHelper.assembleBlocks(level,bogeyPos,List.of(bogeyPos,motorPos),
                new BoundingBox3i(motorPos.getX(),motorPos.getY(),motorPos.getZ(),bogeyPos.getX()+1,bogeyPos.getY()+1,bogeyPos.getZ()+1));
        BlockPos local=train.getPlot().getCenterBlock();var bogey=(PhysicsBogeyBlockEntity)level.getBlockEntity(local);
        bogey.init();
        try {
            var update=bogey.getAxle(true).getClass().getDeclaredMethod("updateTrack",dev.ryanhcode.sable.sublevel.ServerSubLevel.class,double.class);
            update.setAccessible(true);update.invoke(bogey.getAxle(true),train,0.1);update.invoke(bogey.getAxle(false),train,0.1);
        } catch(ReflectiveOperationException exception){throw new IllegalStateException(exception);}
        helper.assertTrue(bogey.hasTrack(),"loop fixture failed to find curved track");
        NavigationFixtures.bind(helper,train);
        helper.runAtTickTime(5,()->((CreativeMotorBlockEntity)level.getBlockEntity(local.west())).generatedSpeed.setValue(8));
        helper.runAtTickTime(120,()->{
            var frame=bogey.getAxle(true).getTrackFrame();
            var segment=com.crystaelix.simurail.content.track.TrackSegmentHelper.findTrackSegment(level,train,
                    frame.position(),frame.direction(),frame.vertical(),false,bogey.getOptions().type.trackTypes());
            helper.assertTrue(segment!=null,"explicit unloaded curve lookup failed");
        });
        double[] stats={train.logicalPose().position().y,train.logicalPose().position().y,0};
        Vector3d last=new Vector3d(train.logicalPose().position());
        helper.onEachTick(()->{
            if(!RetentionManager.shouldRetain(train))return;
            var p=train.logicalPose().position();stats[0]=Math.min(stats[0],p.y);stats[1]=Math.max(stats[1],p.y);stats[2]+=last.distance(p);last.set(p);
            if(helper.getTick()>20){
                helper.assertTrue(level.getChunkSource().getChunkNow((int)Math.floor(p.x/16),(int)Math.floor(p.z/16))==null,"loop region unexpectedly loaded");
                helper.assertTrue(bogey.hasTrack(),"loop bogey lost rail constraints");
            }
        });
        int duration=Integer.getInteger("sablehorizon.railTestTicks",600);
        helper.runAtTickTime(duration,()->{
            var entry=RetentionManager.entries(level).stream().filter(e->e.id.equals(train.getUniqueId())).findFirst().orElseThrow();
            helper.assertTrue(entry.frozenReason==null,"loop froze: "+entry.frozenReason);
            helper.assertTrue(entry.unloadedTicks>=duration-5,"loop did not remain unloaded");
            helper.assertTrue(stats[2]>15,"loop train did not travel: "+stats[2]);
            if(sloped)helper.assertTrue(stats[1]-stats[0]>1.5,"train did not follow vertical rail geometry: "+(stats[1]-stats[0]));
            long queries=((SimurailIntegration)RailIntegration.hooks).fallbackQueries(level,train.getUniqueId());
            helper.assertTrue(queries>0,"loop fallback lookup not used");
            SableHorizon.LOG.info("RAIL_TEST loop sloped={} unloadedTicks={} pathLength={} heightRange={} fallbackQueries={}",sloped,entry.unloadedTicks,stats[2],stats[1]-stats[0],queries);
            RetentionManager.unanchor(level,train.getUniqueId());helper.succeed();
        });
    }

    private record Car(ServerSubLevel sub, PhysicsBogeyBlockEntity bogey, AutomaticCouplerBlockEntity coupler, BlockPos motor) {}
    private static Car car(GameTestHelper helper, BlockPos bogeyPos, boolean front) {
        var level=helper.getLevel();BlockPos motor=bogeyPos.west();BlockPos coupler=front?bogeyPos.east():bogeyPos.west(2);
        level.setBlock(motor,AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING,Direction.EAST),Block.UPDATE_ALL);
        level.setBlock(bogeyPos,SimurailBlocks.PHYSICS_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST),Block.UPDATE_ALL);
        level.setBlock(coupler,SimurailBlocks.AUTOMATIC_COUPLER.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING,front?Direction.EAST:Direction.WEST),Block.UPDATE_ALL);
        int min=Math.min(motor.getX(),coupler.getX());int max=Math.max(bogeyPos.getX(),coupler.getX());
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,bogeyPos,List.of(bogeyPos,motor,coupler),new BoundingBox3i(min,bogeyPos.getY(),bogeyPos.getZ(),max+1,bogeyPos.getY()+1,bogeyPos.getZ()+1));
        var local=sub.getPlot().getCenterBlock();var bogey=(PhysicsBogeyBlockEntity)level.getBlockEntity(local);
        var coupling=(AutomaticCouplerBlockEntity)level.getBlockEntity(front?local.east():local.west(2));
        bogey.init();coupling.init();
        try{
            var update=bogey.getAxle(true).getClass().getDeclaredMethod("updateTrack",ServerSubLevel.class,double.class);
            update.setAccessible(true);update.invoke(bogey.getAxle(true),sub,0.1);update.invoke(bogey.getAxle(false),sub,0.1);
        }catch(ReflectiveOperationException exception){throw new IllegalStateException(exception);}
        return new Car(sub,bogey,coupling,local.west());
    }

    static void coupled(GameTestHelper helper) {
        coupled(helper, false);
    }

    static void coupled(GameTestHelper helper, boolean changeConnection) {
        var level=helper.getLevel();var container=SubLevelContainer.getContainer(level);
        BlockPos rail=new BlockPos(4096,100,changeConnection?28672:24576);var track=AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE,TrackShape.XO);
        for(int x=-1024;x<=1024;x++)level.setBlock(rail.offset(x,0,0),track,Block.UPDATE_CLIENTS);
        for(int x=-1024;x<=1024;x+=128)TrackPropagator.onRailAdded(level,rail.offset(x,0,0),track);
        TrackPropagator.onRailAdded(level,rail,track);
        Car a=car(helper,rail.above(),true);Car b=car(helper,rail.above().east(5),false);
        a.coupler.setCouplerPartner(b.coupler.getBlockPos());
        a.bogey.connect(true,b.bogey,false);
        int members=NavigationFixtures.bind(helper,a.sub);
        helper.assertTrue(members==2,"coupled cars were not admitted together: "+members);
        double start=a.sub.logicalPose().position().x;
        helper.runAtTickTime(5,()->{
            ((CreativeMotorBlockEntity)level.getBlockEntity(a.motor)).generatedSpeed.setValue(8);
            ((CreativeMotorBlockEntity)level.getBlockEntity(b.motor)).generatedSpeed.setValue(8);
        });
        if(changeConnection){
            helper.runAtTickTime(120,()->a.coupler.removeCouplerPartner());
            helper.runAtTickTime(400,()->{
                for(Car c:List.of(a,b)){
                    var reason=com.vicoleagues.sablehorizon.navigation.NavigationData.get(level).bindings.get(a.sub.getUniqueId()).fault;
                    helper.assertTrue("TRAIN_CONNECTION_CHANGED".equals(reason),"changed group did not freeze together: "+reason);
                    helper.assertTrue(container.getSubLevel(c.sub.getUniqueId())==null,"changed car still active");
                    helper.assertTrue(container.getHoldingChunkMap().getHoldingSubLevel(c.sub.getUniqueId())!=null,"changed car holding data missing");
                }
                SableHorizon.LOG.info("RAIL_TEST couplingChange members={} reason=TRAIN_CONNECTION_CHANGED",members);
                RetentionManager.unanchor(level,a.sub.getUniqueId());helper.succeed();
            });
            return;
        }
        int duration=Integer.getInteger("sablehorizon.railTestTicks",600);
        helper.onEachTick(()->{
            if(helper.getTick()<20||!RetentionManager.shouldRetain(a.sub))return;
            for(Car c:List.of(a,b)){
                var pos=c.sub.logicalPose().position();
                helper.assertTrue(level.getChunkSource().getChunkNow((int)Math.floor(pos.x/16),(int)Math.floor(pos.z/16))==null,"coupled car world chunk loaded");
                helper.assertTrue(c.bogey.hasTrack(),"coupled bogey left rails");
            }
            helper.assertTrue(a.coupler.hasCouplerPartner()&&b.coupler.hasCouplerPartner(),"native coupler disconnected");
            helper.assertTrue(a.coupler.hasCouplerJoint()||b.coupler.hasCouplerJoint(),"native coupler joint missing");
        });
        helper.runAtTickTime(duration,()->{
            var entries=RetentionManager.entries(level);
            for(Car c:List.of(a,b)){
                var entry=entries.stream().filter(e->e.id.equals(c.sub.getUniqueId())).findFirst().orElseThrow();
                helper.assertTrue(entry.frozenReason==null,"coupled group froze: "+entry.frozenReason);
                helper.assertTrue(entry.unloadedTicks>=duration-5,"coupled car did not remain unloaded");
            }
            double travel=a.sub.logicalPose().position().x-start;
            helper.assertTrue(Math.abs(travel)>8,"coupled cars did not move: "+travel);
            helper.assertTrue(Math.abs(a.sub.logicalPose().position().x-b.sub.logicalPose().position().x)<8,"coupled cars separated");
            helper.assertTrue(container.collectForceLoadedSubLevels().isEmpty(),"coupled cars force loaded chunks");
            SableHorizon.LOG.info("RAIL_TEST coupled members={} travel={} nativeJoint={}",members,travel,a.coupler.hasCouplerJoint()||b.coupler.hasCouplerJoint());
            helper.assertTrue(RetentionManager.unanchor(level,a.sub.getUniqueId())==2,"coupled release did not release both cars");helper.succeed();
        });
    }
}
