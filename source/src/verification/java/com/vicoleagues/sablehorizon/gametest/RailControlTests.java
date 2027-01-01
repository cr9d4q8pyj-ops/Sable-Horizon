package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.RailControl;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The holder also has to load in the two profiles that omit Simurail. */
@GameTestHolder("sablehorizon_rail")
@PrefixGameTestTemplate(false)
public final class RailControlTests {
    @GameTest(template="empty")
    public static void optionalRailData(GameTestHelper h) {
        var nbt = new CompoundTag();
        var saved = new CompoundTag();
        saved.putUUID("Link", java.util.UUID.randomUUID());
        nbt.put("HorizonRail", saved);
        var control = new RailControl();
        control.load(nbt);
        var restored = new CompoundTag();
        control.save(restored);
        h.assertTrue(nbt.equals(restored), "dropped dormant rail data");
        h.assertTrue(CompatibilityGate.simurailAvailable == ModList.get().isLoaded("simurail"),
                "unexpected rail compatibility gate " + CompatibilityGate.simurailReason);
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=120,batch="physical_linker")
    public static void gunOnParallelTracks(GameTestHelper h) {
        if (!ModList.get().isLoaded("simurail")) { h.succeed(); return; }
        RailControlFixtures.linker(h);
    }

    @GameTest(template="empty",timeoutTicks=120,batch="physical_handover")
    public static void twoCabsOneService(GameTestHelper h) {
        if (!ModList.get().isLoaded("simurail")) { h.succeed(); return; }
        RailControlFixtures.handover(h);
    }

    @GameTest(template="empty",timeoutTicks=120,batch="physical_driver")
    public static void stoppedAndInterlocked(GameTestHelper h) {
        if (!ModList.get().isLoaded("simurail")) { h.succeed(); return; }
        RailControlFixtures.interlocks(h);
    }
}
