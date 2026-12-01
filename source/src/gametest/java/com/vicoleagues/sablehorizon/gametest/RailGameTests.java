package com.vicoleagues.sablehorizon.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon")
@PrefixGameTestTemplate(false)
public final class RailGameTests {
    @GameTest(template = "empty", timeoutTicks = 6600, batch = "rails")
    public static void straightOfflineRail(GameTestHelper helper) {
        if (skip(helper)) return;
        RailTestFixtures.straight(helper);
    }
    @GameTest(template = "empty", timeoutTicks = 600, batch = "rails")
    public static void graphChangeFreezesTrain(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.straight(helper, "damage");
    }
    @GameTest(template = "empty", timeoutTicks = 600, batch = "rails")
    public static void routeEndFreezesTrain(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.straight(helper, "end");
    }
    @GameTest(template = "empty", timeoutTicks = 600, batch = "rails")
    public static void precisionFailureFreezesTrain(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.straight(helper, "precision");
    }
    @GameTest(template = "empty", timeoutTicks = 6600, batch = "rails")
    public static void curvedOfflineRail(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.loop(helper, false);
    }
    @GameTest(template = "empty", timeoutTicks = 6600, batch = "rails")
    public static void slopedOfflineRail(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.loop(helper, true);
    }
    @GameTest(template = "empty", timeoutTicks = 6600, batch = "rails")
    public static void coupledCarsOffline(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.coupled(helper);
    }
    @GameTest(template = "empty", timeoutTicks = 600, batch = "rails")
    public static void changedCouplingFreezesGroup(GameTestHelper helper) {
        if (!skip(helper)) RailTestFixtures.coupled(helper, true);
    }
    private static boolean skip(GameTestHelper helper) {
        boolean skip = !Boolean.getBoolean("sablehorizon.railTests") || !ModList.get().isLoaded("simurail")
                || Boolean.getBoolean("sablehorizon.disableMixins");
        if (skip) helper.succeed();
        return skip;
    }
}
