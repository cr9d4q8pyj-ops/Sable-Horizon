package com.vicoleagues.sablehorizon.compat;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.Properties;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Version-checked retention, rail and optional flight effect hooks. */
public final class SableMixinPlugin implements IMixinConfigPlugin {
    private boolean smallPropellers;
    private boolean flightAirflowCompatible;
    private boolean planePropellers;
    private boolean trackedRespawnCompatible;
    @Override public void onLoad(String mixinPackage) {
        try {
            if (Boolean.getBoolean("sablehorizon.disableMixins")) {
                throw new IllegalStateException("disabled by sablehorizon.disableMixins");
            }
            verify("dev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager.class",
                    "34002fd5150458fb9620312a1e3f00f0a77d51213ebe80ddf2f5dc870271c4a1");
            verify("dev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunkMap.class",
                    "9afae78cad84cefba6c3d45bb0c4a4a10d5ac3bf90bfd289f31a58adc9b9c6da");
            CompatibilityGate.available = true;
            CompatibilityGate.reason = "verified Sable retention hooks";
            try {
                verify("dev/ryanhcode/sable/mixin/respawn_point/ServerPlayerMixin.class",
                        "d861c77ef16269c8bdabc9df6481e9e3eb5b35945a7b631660ed326a9c6366fc");
                trackedRespawnCompatible = true;
            } catch (Exception incompatible) {
                MixinService.getService().getLogger("sablehorizon").warn("Ship respawn guard disabled: {}", incompatible.getMessage());
            }
            checkSimurail();
            checkFlightAirflow();
            if (flightAirflowCompatible) checkPlanePropellers();
            try (var fc=MixinService.getService().getResourceAsStream("ace/flight/api/IFCCThruster.class")){
                String base="dev/eriksonn/aeronautics/content/blocks/propeller/small/";
                if(fc==null){
                    verify(base+"BasePropellerBlockEntity.class","462f2efc71a31c42c19242e702b4ab2102c92f459ae7d2a4446861df6e6f4220");
                    verify(base+"andesite/AndesitePropellerBlockEntity.class","cc30d5246e71790e49773cb0da38dd6a10fc5389483ae9ef9952a3e29fe06793");
                    verify(base+"wooden/WoodenPropellerBlockEntity.class","4bbba09dd281b0da2858f901022598ba00dd050d801d33c4a54a6d8a9cd3e973");
                    smallPropellers=true;
                }
            } catch(Exception unavailable){
                MixinService.getService().getLogger("sablehorizon").debug("Small propeller adapter disabled: {}",unavailable.getMessage());
            }
        } catch (Exception exception) {
            CompatibilityGate.available = false;
            CompatibilityGate.reason = exception.getMessage();
            MixinService.getService().getLogger("sablehorizon").warn(
                    "Sable Horizon retention disabled: {}", CompatibilityGate.reason);
        }
    }

    private void checkFlightAirflow() {
        try (InputStream probe = MixinService.getService().getResourceAsStream("ace/flight/api/IFCCThruster.class")) {
            if (probe == null) return;
            verify("ace/flight/api/IFCCThruster.class",
                    "5bc29c4859bf60c3674dbf8e8f80b7c2cc8b5d3dc46fc365c4303b218f578973");
            verify("dev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour.class",
                    "6808b059a95a6be499e97db3ef78ffc4ec151e333db0c4f86956d48c777e2f6d");
            verify("ace/flight/neoforge/mixin/compat/GyroscopicPropellerBearingBEMixin.class",
                    "3afa1952406e08bc842754246d71fa68afa12a8887af834e1cdd4afa39790c82");
            flightAirflowCompatible = true;
        } catch (Exception exception) {
            MixinService.getService().getLogger("sablehorizon").warn(
                    "Cockpit propeller airflow patch disabled: {}", exception.getMessage());
        }
    }

    private static void checkSimurail() {
        try (InputStream probe = MixinService.getService().getResourceAsStream("com/crystaelix/simurail/api/physics/AttachableBoxPhysicsObject.class")) {
            if (probe == null) return;
            Properties abi = new Properties();
            try (InputStream input = MixinService.getService().getResourceAsStream("sablehorizon-simurail-abi.properties")) {
                if (input == null) throw new IllegalStateException("missing Simurail ABI manifest");
                abi.load(input);
            }
            for (String resource : abi.stringPropertyNames()) {
                try (InputStream input = MixinService.getService().getResourceAsStream(resource)) {
                    if (input == null) throw new IllegalStateException("missing " + resource);
                    String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
                    if (!List.of(abi.getProperty(resource).split(",")).contains(actual)) {
                        throw new IllegalStateException("unsupported rail bytecode: " + resource);
                    }
                }
            }
            CompatibilityGate.simurailAvailable = true;
            CompatibilityGate.simurailReason = "verified Simurail 0.1.4 / Create 6.0.10";
        } catch (Exception exception) {
            CompatibilityGate.simurailReason = exception.getMessage();
            MixinService.getService().getLogger("sablehorizon").warn("Rail support disabled: {}", exception.getMessage());
        }
    }

    // Only use the FC rotation solver when the physical point-force path is known.
    // Keep the existing neutral, cockpit-only allocation on unverified versions.
    private void checkPlanePropellers() {
        try {
            verify("dev/ryanhcode/sable/api/block/propeller/BlockEntitySubLevelPropellerActor.class",
                    "a0176196f71cdc106c085ef5eaab9bfe69d0487530a0359750b0bf8f4c438c52");
            String root="dev/eriksonn/aeronautics/content/blocks/propeller/";
            verify(root+"small/BasePropellerBlockEntity.class",
                    "462f2efc71a31c42c19242e702b4ab2102c92f459ae7d2a4446861df6e6f4220");
            verify(root+"small/smart_propeller/SmartPropellerBlockEntity.class",
                    "391305a1b4c387bd05423f4858429a230c7df0885bc2de107283ba868fc2f3fd");
            verify(root+"bearing/propeller_bearing/PropellerBearingBlockEntity.class",
                    "136d8891da5d0ef01f279f5e6737719200fc5f44163ea13b83df2121a61837ab");
            verify("ace/flight/neoforge/compat/AeronauticsPropellerFCCSupport.class",
                    "58d7e4c95e93afb727905d139bb641e702f6fdecf573edeecb49f98f6f6311e4");
            verify("ace/flight/neoforge/mixin/compat/AeronauticsSmallPropellerBEMixin.class",
                    "8867334d6ffff81ebaff80803c233a7d404e52320d9f676a75379d7eb0891e39");
            verify("ace/flight/neoforge/mixin/compat/AeronauticsPropellerBearingBEMixin.class",
                    "88788a68332c5c6a1f5b2ab3a5869d314930d4b74171755ad4cb9a0845fc365b");
            planePropellers=true;
        } catch (Exception incompatible) {
            MixinService.getService().getLogger("sablehorizon").warn(
                    "Airplane propeller rotation adapter disabled: {}", incompatible.getMessage());
        }
    }

    private static void verify(String resource, String expected) throws Exception {
        try (InputStream input = MixinService.getService().getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("missing " + resource);
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
            if (!expected.equals(actual)) throw new IllegalStateException("unsupported bytecode: " + resource);
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        // Vanilla keyboard behavior does not depend on Sable's optional physics adapters.
        if (mixin.endsWith("PilotEscapeMixin")) return !Boolean.getBoolean("sablehorizon.disableMixins");
        if (mixin.endsWith("SmallPropellerMixin")) return smallPropellers;
        if (mixin.endsWith("ShipRespawnMixin")) return trackedRespawnCompatible;
        if (mixin.endsWith("PropellerAirflowMixin")) return flightAirflowCompatible;
        if (mixin.endsWith("PlanePropellerMixin")) return planePropellers;
        boolean optional = mixin.endsWith("AttachableBoxMixin") || mixin.endsWith("BogeyConnectionMixin")
                || mixin.endsWith("RailAxleMixin");
        return CompatibilityGate.available && (!optional || CompatibilityGate.simurailAvailable);
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
