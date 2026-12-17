package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.InformationalBlock;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import net.createmod.catnip.animation.AnimationTickHolder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** Client-only decorative sweep; no scan of world chunks or extra network packets. */
public final class RadarRenderer implements BlockEntityRenderer<MachineInfoBlockEntity> {
    public RadarRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(MachineInfoBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var state=entity.getBlockState();
        if(entity.getLevel()==null||!state.is(CockpitContent.RADAR.get()))return;
        float angle = 360f * (AnimationTickHolder.getRenderTime(entity.getLevel()) % PERIOD) / PERIOD;
        poses.pushPose();
        poses.translate(.5,0,.5);poses.mulPose(Axis.YP.rotationDegrees(180-state.getValue(InformationalBlock.FACING).toYRot()));poses.translate(-.5,0,-.5);
        // Same inclined plane and pivot as the static console JSON.
        poses.translate(.5,11/16.0,.5);poses.mulPose(Axis.XP.rotationDegrees(-22.5f));poses.translate(-.5,-11/16.0,-.5);
        poses.translate(.5,12.28/16.0,.5);
        poses.mulPose(Axis.YP.rotationDegrees(angle));
        drawSweep(poses.last().pose(), buffers.getBuffer(RenderType.debugQuads()));
        poses.popPose();
    }

    private static final int PERIOD = 120;
    private static final float RADIUS = 4.25f / 16;
    private static final float HALF_WIDTH = .09f / 16;
    private static final int SEGMENTS = 12;
    private static final float[] X = new float[SEGMENTS + 1];
    private static final float[] Z = new float[SEGMENTS + 1];
    private static final int[] ALPHA = new int[SEGMENTS + 1];

    static {
        // In local coordinates the counterclockwise sweep moves toward -X at twelve o'clock.
        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float)i / SEGMENTS;
            double a = Math.toRadians(42 * t);
            X[i] = RADIUS * (float)Math.sin(a);
            Z[i] = -RADIUS * (float)Math.cos(a);
            ALPHA[i] = Math.round(146 * (1-t) * (1-t));
        }
    }

    private static void drawSweep(Matrix4f pose, VertexConsumer out) {
        // Each strip follows the arc. Leave the center dot and the dial visible.
        for (int i = 0; i < SEGMENTS; i++) {
            point(out, pose, i, .08f);
            point(out, pose, i, 1);
            point(out, pose, i+1, 1);
            point(out, pose, i+1, .08f);
        }
        // Slight depth separation keeps the leading edge crisp over the translucent fan.
        out.addVertex(pose, -HALF_WIDTH, .001f, 0).setColor(145,255,213,255);
        out.addVertex(pose, -HALF_WIDTH, .001f, -RADIUS).setColor(145,255,213,255);
        out.addVertex(pose, HALF_WIDTH, .001f, -RADIUS).setColor(145,255,213,255);
        out.addVertex(pose, HALF_WIDTH, .001f, 0).setColor(145,255,213,255);
    }

    private static void point(VertexConsumer out, Matrix4f pose, int i, float scale) {
        out.addVertex(pose, X[i]*scale, 0, Z[i]*scale).setColor(46,247,156,ALPHA[i]);
    }
}
