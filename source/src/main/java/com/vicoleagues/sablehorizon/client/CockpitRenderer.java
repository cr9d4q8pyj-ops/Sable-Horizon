package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Small pilot motion and glowing rods using our own baked artwork, with no server animation tick. */
public final class CockpitRenderer implements BlockEntityRenderer<BlockEntity> {
    public CockpitRenderer(BlockEntityRendererProvider.Context context) {}
    @Override public void render(BlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        if(entity.getLevel()==null)return;
        boolean working=entity instanceof CockpitControl control&&control.animationWorking();
        float time=AnimationTickHolder.getRenderTime(entity.getLevel());
        float headTurn=(float)Math.sin((time+entity.getBlockPos().asLong()%31)/60)*0.18f;
        double bob=Math.sin(time/11)*(working?0.025:0.012);
        poses.pushPose();
        poses.translate(.5,0,.5);
        poses.mulPose(Axis.YP.rotationDegrees(180-entity.getBlockState().getValue(CockpitBlock.FACING).toYRot()));
        poses.translate(-.5,0,-.5);
        poses.pushPose();
        poses.translate(.5,10.5/16.0+bob,.625);poses.mulPose(Axis.YP.rotation(headTurn));poses.translate(-.5,-10.5/16.0,-.625);
        HorizonVisualModels.render(HorizonVisualModels.PILOT,entity.getBlockState(),poses,buffers,LightTexture.FULL_BRIGHT,overlay);
        poses.popPose();
        poses.pushPose();
        poses.translate(.5,Math.sin(time/8+0.7)*(working?0.025:0.01),.625);
        poses.mulPose(Axis.YP.rotation((float)Math.sin(time/20)*0.15f));poses.translate(-.5,0,-.625);
        HorizonVisualModels.render(HorizonVisualModels.RODS,entity.getBlockState(),poses,buffers,LightTexture.FULL_BRIGHT,overlay);
        poses.popPose();
        poses.popPose();
    }
}
