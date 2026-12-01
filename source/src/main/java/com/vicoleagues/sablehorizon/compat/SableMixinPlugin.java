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

/** All hooks are enabled together only for the inspected 2.0.6 class bytes. */
public final class SableMixinPlugin implements IMixinConfigPlugin {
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
            CompatibilityGate.reason = "verified Sable 2.0.6 hooks";
            checkSimurail();
        } catch (Exception exception) {
            CompatibilityGate.available = false;
            CompatibilityGate.reason = exception.getMessage();
            MixinService.getService().getLogger("sablehorizon").warn(
                    "Sable Horizon retention disabled: {}", CompatibilityGate.reason);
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
            if (!expected.equals(actual)) throw new IllegalStateException("unsupported Sable bytecode: " + resource);
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        boolean optional = mixin.endsWith("AttachableBoxMixin") || mixin.endsWith("BogeyConnectionMixin");
        return CompatibilityGate.available && (!optional || CompatibilityGate.simurailAvailable);
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
