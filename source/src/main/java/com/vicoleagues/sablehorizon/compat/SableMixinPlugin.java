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

    private static void verify(String resource, String expected) throws Exception {
        try (InputStream input = MixinService.getService().getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("missing " + resource);
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
            if (!expected.equals(actual)) throw new IllegalStateException("unsupported bytecode: " + resource);
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith("SmallPropellerMixin")) return smallPropellers;
        if (mixin.endsWith("ShipRespawnMixin")) return trackedRespawnCompatible;
        if (mixin.endsWith("PropellerAirflowMixin")) return flightAirflowCompatible;
        boolean optional = mixin.endsWith("AttachableBoxMixin") || mixin.endsWith("BogeyConnectionMixin");
        return CompatibilityGate.available && (!optional || CompatibilityGate.simurailAvailable);
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
