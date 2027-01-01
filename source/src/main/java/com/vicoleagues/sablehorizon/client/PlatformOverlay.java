package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** A local survey stencil. Its centre line represents the leading axle and
 * its two ends are the +/- 0.5 block arrival window. */
@EventBusSubscriber(modid=SableHorizon.ID, value=Dist.CLIENT)
public final class PlatformOverlay {
    private record Draft(WeakReference<ClientLevel> world, BlockPos station, RailPlatform mark, boolean saved, long until) {}
    private static Draft draft;
    private PlatformOverlay() {}

    public static void survey(CompoundTag tag) {
        var world = Minecraft.getInstance().level;
        draft = null;
        if (world == null || !tag.getBoolean("PlatformSurvey") || !tag.contains("Station")) return;
        boolean saved = tag.getBoolean("Saved");
        draft = new Draft(new WeakReference<>(world), BlockPos.of(tag.getLong("Station")),
                tag.contains(RailPlatform.KEY) ? RailPlatform.load(tag.getCompound(RailPlatform.KEY)) : null,
                saved, world.getGameTime() + (saved ? 400 : 12000));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (draft == null || event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != draft.world.get() || mc.level.getGameTime() > draft.until) {
            draft = null;
            return;
        }
        if (mc.options.hideGui || mc.player == null || mc.screen != null
                || !(mc.player.getMainHandItem().is(CockpitContent.SCHEDULE.get())
                || mc.player.getOffhandItem().is(CockpitContent.SCHEDULE.get()))) return;
        var pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        var type = RunwayLights.lines();
        var lines = buffers.getBuffer(type);
        LevelRenderer.renderLineBox(pose, lines, new AABB(draft.station).inflate(.055).move(camera.scale(-1)), 1f,.73f,.35f,1f);
        if (draft.mark != null) {
            var mark = draft.mark;
            int accent = draft.saved ? 0xff71eac2 : 0xffffbd60;
            pose.pushPose();
            pose.translate(mark.track().getX()+.5-camera.x, mark.track().getY()+.4-camera.y, mark.track().getZ()+.5-camera.z);
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-mark.direction().toYRot()));
            var p = pose.last();
            stroke(p, lines, -1, 0, 1, 0, 0xfffdf8dc);
            for (int sign : new int[]{-1, 1}) {
                stroke(p, lines, -1, sign*.5f, 1, sign*.5f, accent);
                stroke(p, lines, sign, -.5f, sign, .5f, accent);
                stroke(p, lines, sign*.62f, -1.8f, 0, -.85f, accent);
            }
            stroke(p, lines, 0, -3.2f, 0, -.85f, accent);
            pose.popPose();
        }
        buffers.endBatch(type);
    }

    private static void stroke(PoseStack.Pose p, VertexConsumer lines, float x, float z, float u, float v, int color) {
        float scale = 1f / (float)Math.hypot(u-x, v-z);
        float dx = (u-x)*scale, dz = (v-z)*scale;
        lines.addVertex(p,x,0,z).setColor(color).setNormal(p,dx,0,dz);
        lines.addVertex(p,u,0,v).setColor(color).setNormal(p,dx,0,dz);
    }
}
