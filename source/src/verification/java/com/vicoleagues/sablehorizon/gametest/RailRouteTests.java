package com.vicoleagues.sablehorizon.gametest;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackEdgeIntersection;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.compat.simurail.RailBlocks;
import com.vicoleagues.sablehorizon.compat.simurail.RailPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon_rail")
@PrefixGameTestTemplate(false)
public final class RailRouteTests {
    @GameTest(template="empty", batch="directed_rail")
    public static void directedTurnout(GameTestHelper h) {
        if (ModList.get().isLoaded("simurail")) Fixture.paths(h);
        h.succeed();
    }

    @GameTest(template="empty", batch="rail_blocks")
    public static void signalProtection(GameTestHelper h) {
        if (ModList.get().isLoaded("simurail")) Fixture.signals(h);
        h.succeed();
    }

    // Optional Simurail references are resolved only after the namespace/loader check.
    private static final class Fixture {
        private static TrackNode node(TrackGraph graph, BlockPos pos, int id) {
            var node = new TrackNode(new TrackNodeLocation(Vec3.atBottomCenterOf(pos)).in(Level.OVERWORLD),
                    id, new Vec3(0, 1, 0));
            graph.addNode(node);
            return node;
        }
        private static TrackEdge connect(TrackGraph graph, TrackNode a, TrackNode b) {
            var forward = new TrackEdge(a,b,null,TrackMaterial.ANDESITE);
            graph.putConnection(a,b,forward);
            graph.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));
            return forward;
        }
        private static void reject(GameTestHelper h, Runnable action, String reason) {
            try { action.run(); }
            catch (IllegalStateException expected) {
                h.assertTrue(("sablehorizon.rail."+reason).equals(expected.getMessage()), "Unexpected fault "+expected);
                return;
            }
            h.fail("Should have refused "+reason);
        }
        static void paths(GameTestHelper h) {
            var g = new TrackGraph();
            var rail = new BlockPos(100, 100, 100);
            var a = node(g, rail, 1);
            var b = node(g, rail.east(20), 2);
            var c = node(g, rail.east(40).south(4), 3);
            var d = node(g, rail.east(60), 4);
            var e = node(g, rail.east(80), 5);
            var first = connect(g, a, b);
            var direct = connect(g, b, d);
            var branch = connect(g, b, c);
            connect(g, c, d);
            connect(g, d, e);
            var start = new RailPath.Start(g,first,3.25);
            var target = rail.east(68);
            var best = RailPath.find(start, target, Direction.EAST, Map.of(), null, 0);
            h.assertTrue(best.edges().get(1) == direct && Math.abs(best.distance()-64.75)<1e-5,
                    "did not choose shortest forward route");
            var tape = new CompoundTag();
            tape.putInt("Version",1);
            tape.put("Moves",new ListTag());
            RailPath.record(tape,first,branch);
            var taught = RailPath.find(start, target, Direction.EAST, Map.of(), tape.copy(), 0);
            h.assertTrue(taught.edges().get(1) == branch && taught.distance()>best.distance(), "lost recorded exit");
            var resumed = RailPath.find(new RailPath.Start(g,branch,2),target,Direction.EAST, Map.of(), tape,1);
            h.assertTrue(resumed.edges().size()==3,"recorded route did not resume");
            reject(h, () -> RailPath.find(start,target,Direction.WEST,Map.of(),null,0),"path");
            reject(h, () -> RailPath.find(start,target.south(1),Direction.EAST,Map.of(),null,0),"path");
            reject(h, () -> RailPath.find(start,target,Direction.EAST,Map.of(b,d),tape,0),"tape");
            g.getConnectionsFrom(b).remove(c);
            reject(h, () -> RailPath.find(start,target,Direction.EAST,Map.of(),tape,0),"tape");
            g.getConnectionsFrom(b).remove(d);
            reject(h, () -> RailPath.find(start,target,Direction.EAST,Map.of(),null,0),"path");
            SableHorizon.LOG.info("RAIL_ROUTE_TEST shortest={} taught={} resume, broken tape, locked conflict, reverse, parallel, cut passed",
                    best.distance(),taught.distance());
        }
        static void signals(GameTestHelper h) {
            var level = h.getLevel();
            var rail = new BlockPos(6408,100,6968);
            var vehicle = RailControlFixtures.rig(h,rail);
            var blocker = RailControlFixtures.rig(h,rail.east(60));
            // These two rigs have just been assembled on the same tick: populate Sable's
            // bounds as the normal physics tick would before asking its spatial query.
            for (var car : List.of(vehicle.car(),blocker.car())) {
                car.getPlot().updateBoundingBox();
                car.updateBoundingBox();
            }
            var own = RailIntegration.hooks.train(vehicle.car());
            var other = RailIntegration.hooks.train(blocker.car());
            h.assertTrue(!RailBlocks.occupied(level,rail,Direction.EAST,3,own),"self occupied");
            var bounds = blocker.car().boundingBox();
            h.assertTrue(RailBlocks.occupied(level,rail.east(60),Direction.EAST,3,own),
                    "free-running train not detected "+bounds.minX()+" "+bounds.minY()+" "+bounds.minZ());
            var g = new TrackGraph();
            var a = node(g,rail,1);
            var b = node(g,rail.east(60),2);
            var edge = connect(g,a,b);
            var start = new RailPath.Start(g,edge,0);
            long now = level.getGameTime();
            var red = new SignalBoundary();
            red.setLocation(Couple.create(a.getLocation(),b.getLocation()), 15);
            red.setId(UUID.randomUUID());
            red.blockEntities.get(red.isPrimary(b)).put(rail.east(15).above(),true);
            edge.getEdgeData().getPoints().add(red);
            var stop = RailBlocks.examine(own,start,List.of(edge),60,true,now);
            h.assertTrue(stop.reason().equals("signal_red") && Math.abs(stop.limit()-15)<1e-6,
                    "ignored forced red "+stop);
            red.blockEntities.get(red.isPrimary(b)).replaceAll((pos,v) -> false);
            var unknown = RailBlocks.examine(own,start,List.of(edge),60,true,now);
            h.assertTrue(unknown.reason().equals("signal_unknown"),"cleared unavailable signal "+unknown);
            edge.getEdgeData().getPoints().clear();
            var x = new TrackEdgeIntersection();
            x.id = UUID.randomUUID();
            x.location = 30;
            edge.getEdgeData().getIntersections().add(x);
            var occupied = RailBlocks.examine(own,start,List.of(edge),60,true,now);
            h.assertTrue(occupied.reason().equals("signal_occupied") && occupied.limit()<60,
                    "unbound head-on train missing "+occupied);
            var back = g.getConnectionsFrom(b).get(a);
            var conflict = RailBlocks.examine(other,new RailPath.Start(g,back,0),List.of(back),60,true,now);
            h.assertTrue(conflict.reason().equals("signal_reserved"),"overlapping movement authorities "+conflict);
            var perpendicular = connect(g, node(g,rail.east(30).north(5),3),node(g,rail.east(30).south(5),4));
            var y = new TrackEdgeIntersection();
            y.id = x.id;
            y.location = 5;
            perpendicular.getEdgeData().getIntersections().add(y);
            var crossing = RailBlocks.examine(other,new RailPath.Start(g,perpendicular,0),List.of(perpendicular),10,true,now);
            h.assertTrue(crossing.reason().equals("signal_reserved") && crossing.limit()==5,"crossing open "+crossing);
            SableHorizon.LOG.info("RAIL_BLOCK_TEST Create forced red={}, missing signal={}, obstruction={}, opposite={}, crossing={} passed",
                    stop.limit(),unknown.reason(),occupied.limit(),conflict.limit(),crossing.limit());
        }
    }
}
