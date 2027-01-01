package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.compat.simurail.RailBlocks;
import com.vicoleagues.sablehorizon.compat.simurail.RailPath;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_rail")
@PrefixGameTestTemplate(false)
public final class RailSectionTests {
    @GameTest(template="empty", batch="rail_dispatch_section")
    public static void dispatchRestrictions(GameTestHelper h) {
        if (ModList.get().isLoaded("simurail")) Fixture.rules(h);
        h.succeed();
    }

    private static final class Fixture {
        static void rejected(GameTestHelper h, Runnable action) {
            try { action.run(); }
            catch (IllegalStateException expected) {
                h.assertTrue("sablehorizon.rail.section_busy".equals(expected.getMessage()), "Unexpected fault "+expected);
                return;
            }
            h.fail("Occupied or reserved section should not accept a closure");
        }

        static void rules(GameTestHelper h) {
            var level = h.getLevel();
            long now = level.getGameTime();
            var origin = new BlockPos(6856,100,7208);
            var vehicle = RailControlFixtures.rig(h,origin);
            vehicle.car().getPlot().updateBoundingBox();
            vehicle.car().updateBoundingBox();
            var train = RailIntegration.hooks.train(vehicle.car());
            var start = RailPath.start(vehicle.b().getAxle(true),new Vector3d(1,0,0));
            var before = new RailPlatform(origin.west(17),Direction.EAST,6);
            var from = new RailPlatform(origin.east(8),Direction.EAST,6);
            var shared = new RailPlatform(origin.east(10),Direction.EAST,6);
            var to = new RailPlatform(origin.east(17),Direction.EAST,6);
            var route = RailPath.find(start,to.track(),to.direction(),Map.of(),null,0);
            h.assertTrue(Math.abs(RailBlocks.sectionDistance(level,from,to)-9) < 1e-5
                    && Double.isNaN(RailBlocks.sectionDistance(level,to,from)), "directed mileage mismatch");
            rejected(h, () -> RailBlocks.rule(level,before,to,0,now));
            h.assertTrue(RailBlocks.ruleSpeed(level,before,to)==-1,"rejected order persisted");
            try{RailBlocks.rule(level,from,to,1000,now);h.fail("invalid section speed");}
            catch(IllegalStateException expected){h.assertTrue(expected.getMessage().endsWith(".input"),"wrong input error");}
            RailBlocks.rule(level,from,to,62,now);
            h.assertTrue(RailBlocks.preview(train,start,route.edges(),route.distance(),now).speedLimit()==62,
                    "fast section clipped by a hidden default");
            RailBlocks.rule(level,from,to,3,now);
            RailBlocks.rule(level,shared,to,1,now);
            var limited = RailBlocks.preview(train,start,route.edges(),route.distance(),now);
            h.assertTrue(limited.speedLimit()==1,"overlap failed "+limited);
            RailBlocks.rule(level,shared,to,-1,now);
            h.assertTrue(RailBlocks.preview(train,start,route.edges(),route.distance(),now).speedLimit()==3,
                    "releasing one limit removed another");
            // Neither a probe nor a train waiting on a zero-distance authority may reserve the line.
            RailBlocks.examine(train,start,route.edges(),route.distance(),true,now,0);
            RailBlocks.rule(level,from,to,0,now);
            var closed = RailBlocks.preview(train,start,route.edges(),route.distance(),now);
            h.assertTrue(closed.reason().equals("section_closed") && closed.limit()>0 && closed.limit()<route.distance(),
                    "closure did not protect the track "+closed);
            var arrival = RailPath.find(start,from.track(),from.direction(),Map.of(),null,0);
            h.assertTrue(RailBlocks.preview(train,start,arrival.edges(),arrival.distance(),now).reason().isEmpty(),
                    "closure prevented arrival at departure platform");
            RailBlocks.rule(level,from,to,-1,now);
            var open = RailBlocks.examine(train,start,route.edges(),route.distance(),true,now);
            h.assertTrue(open.reason().isEmpty() && open.speedLimit()==Integer.MAX_VALUE,"restriction still active "+open);
            rejected(h, () -> RailBlocks.rule(level,from,to,0,now));
            SableHorizon.LOG.info("RAIL_SECTION_TEST physical occupation, empty authority, preview, overlap, closure={}, release and locked refusal passed",closed.limit());
        }
    }
}
