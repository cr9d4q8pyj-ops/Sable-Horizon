package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.EngineLinker;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;
import org.joml.Vector3d;

@EventBusSubscriber(modid = SableHorizon.ID, value = Dist.CLIENT)
public final class LinkerDisplay {
    static void register() {
        ItemProperties.register(CockpitContent.LINKER.get(), ResourceLocation.fromNamespaceAndPath(SableHorizon.ID, "pulse"),
                (stack, world, entity, seed) -> {
                    int mode = EngineLinker.mode(EngineLinker.preview(stack)).ordinal();
                    boolean recoil = entity != null && entity.swinging && entity.swingTime < 4
                            && entity.swingingArm != null && entity.getItemInHand(entity.swingingArm).is(stack.getItem());
                    return (mode * 2 + (recoil ? 1 : 0)) / 5f;
                });
    }

    @SubscribeEvent
    public static void hud(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        var stack = mc.player.getMainHandItem();
        if (!stack.is(CockpitContent.LINKER.get())) stack = mc.player.getOffhandItem();
        if (!stack.is(CockpitContent.LINKER.get())) return;
        var tag = EngineLinker.preview(stack);
        var mode = EngineLinker.mode(tag);
        var text = net.minecraft.network.chat.Component.translatable(
                tag.contains("Corner") ? "sablehorizon.linker.first" : "sablehorizon.linker.status",
                mode.label(), tag.getLongArray("Marks").length);
        var gui = event.getGuiGraphics();
        int center = gui.guiWidth() / 2, y = gui.guiHeight() / 2 + 19, half = mc.font.width(text) / 2 + 5;
        gui.fill(center-half, y-3, center+half, y+11, 0x9c09161c);
        gui.fill(center-half, y+11, center+half, y+12, 0xff000000 | mode.color);
        gui.drawCenteredString(mc.font, text, center, y, 0xfff2f4ee);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        var stack = mc.player.getMainHandItem();
        if (!stack.is(CockpitContent.LINKER.get())) stack = mc.player.getOffhandItem();
        if (!stack.is(CockpitContent.LINKER.get())) return;
        var tag = EngineLinker.preview(stack);
        if (!tag.hasUUID("Ship")) return;
        var origin = BlockPos.of(tag.getLong("Cab"));
        var container = SubLevelContainer.getContainer(mc.level);
        if (!container.inBounds(origin)) return;
        var plot = container.getPlot(new ChunkPos(origin));
        if (plot == null || !(plot.getSubLevel() instanceof ClientSubLevel ship)
                || !ship.getUniqueId().equals(tag.getUUID("Ship"))) return;

        // Translate in doubles first. Plot coordinates can be far outside float precision.
        var pose = ship.renderPose();
        var anchor = pose.transformPosition(new Vector3d(origin.getX(), origin.getY(), origin.getZ()));
        var camera = event.getCamera().getPosition();
        var matrices = event.getPoseStack();
        matrices.pushPose();
        try {
            matrices.translate(anchor.x - camera.x, anchor.y - camera.y, anchor.z - camera.z);
            matrices.mulPose(new Quaternionf(pose.orientation()));
            matrices.scale((float)pose.scale().x(), (float)pose.scale().y(), (float)pose.scale().z());
            var buffers = mc.renderBuffers().bufferSource();
            var lines = buffers.getBuffer(RenderType.lines());
            int color = EngineLinker.mode(tag).color;
            float r = (color >> 16 & 255) / 255f, g = (color >> 8 & 255) / 255f, b = (color & 255) / 255f;
            long[] positions = tag.getLongArray("Marks");
            for (int i = 0; i < Math.min(128, positions.length); i++) {
                var bounds = new AABB(BlockPos.of(positions[i]).subtract(origin)).inflate(.035);
                LevelRenderer.renderLineBox(matrices, lines, bounds, r, g, b, 1);
            }
            if (tag.contains("Corner")) {
                var box = new AABB(BlockPos.of(tag.getLong("Corner")).subtract(origin));
                if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        && container.inBounds(hit.getBlockPos()) && container.getPlot(new ChunkPos(hit.getBlockPos())) == plot)
                    box = box.minmax(new AABB(hit.getBlockPos().subtract(origin)));
                LevelRenderer.renderLineBox(matrices, lines, box.inflate(.055), 1, 1, .8f, .95f);
            }
            buffers.endBatch(RenderType.lines());
        } finally {
            matrices.popPose();
        }
    }
}
