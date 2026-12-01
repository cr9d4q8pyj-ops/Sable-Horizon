package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.InformationalBlock;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** Client-only decorative sweep; no scan of world chunks or extra network packets. */
public final class RadarRenderer implements BlockEntityRenderer<MachineInfoBlockEntity> {
    public RadarRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(MachineInfoBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var state=entity.getBlockState();
        if(entity.getLevel()==null||!state.is(CockpitContent.RADAR.get()))return;
        // Reverse rc.2: the bright ray now leads the dim sector instead of following it.
        float angle=(AnimationTickHolder.getRenderTime(entity.getLevel())%120)*3;
        poses.pushPose();
        poses.translate(.5,0,.5);poses.mulPose(Axis.YP.rotationDegrees(180-state.getValue(InformationalBlock.FACING).toYRot()));poses.translate(-.5,0,-.5);
        // Same inclined plane and pivot as the static console JSON.
        poses.translate(.5,11/16.0,.5);poses.mulPose(Axis.XP.rotationDegrees(-22.5f));poses.translate(-.5,-11/16.0,-.5);
        poses.translate(.5,12.3/16.0,.5);poses.mulPose(Axis.YP.rotationDegrees(angle));poses.translate(-.5,0,-.5);
        HorizonVisualModels.render(HorizonVisualModels.SWEEP,state,poses,buffers,LightTexture.FULL_BRIGHT,overlay);
        poses.popPose();
    }
}
