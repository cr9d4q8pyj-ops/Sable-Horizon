package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon")
@PrefixGameTestTemplate(false)
public final class CockpitGameTests {
    @GameTest(template="empty", timeoutTicks=400, batch="cockpit")
    public static void cockpitDetectsControlsAndReleases(GameTestHelper helper) {
        if (!CockpitContent.flightAvailable() || Boolean.getBoolean("sablehorizon.disableMixins")) { helper.succeed(); return; }
        FlightCockpitTest.run(helper);
    }
    @GameTest(template="empty", timeoutTicks=200, batch="cockpit")
    public static void cockpitDiscoversAeronauticsAdapter(GameTestHelper helper) {
        if (!CockpitContent.flightAvailable() || !net.neoforged.fml.ModList.get().isLoaded("aeronautics")
                || Boolean.getBoolean("sablehorizon.disableMixins")) { helper.succeed(); return; }
        FlightCockpitTest.aeronautics(helper);
    }
    @GameTest(template="empty", batch="cockpit")
    public static void unassembledOrUnavailableIsInert(GameTestHelper helper) {
        BlockPos pos=helper.absolutePos(new BlockPos(1,2,1));
        helper.getLevel().setBlockAndUpdate(pos,CockpitContent.CAB.get().defaultBlockState());
        var control=(CockpitControl)helper.getLevel().getBlockEntity(pos);
        control.cockpitTick();
        boolean rejected=false;
        try { control.requestWrench(new double[]{0,100,0},new double[3]); }
        catch(IllegalStateException expected) { rejected=true; }
        helper.assertTrue(rejected,"unassembled/unavailable cockpit accepted a live command");
        helper.assertTrue(!control.cockpitStatus().contains("CONTROLLED"),"inert cockpit activated");
        helper.succeed();
    }
}
