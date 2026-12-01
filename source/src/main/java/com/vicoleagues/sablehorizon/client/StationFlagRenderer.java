package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.cockpit.VehicleStationBlock;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** Custom yellow anchor flag retracts to the pole and pops out with the existing arrival state. */
public final class StationFlagRenderer implements BlockEntityRenderer<MachineInfoBlockEntity> {
    public StationFlagRenderer(BlockEntityRendererProvider.Context context) {}
    @Override public void render(MachineInfoBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var state=entity.getBlockState();if(entity.getLevel()==null||!state.is(CockpitContent.STATION.get()))return;
        double age=entity.flagChanged()==Long.MIN_VALUE?100:Math.max(0,entity.getLevel().getGameTime()-entity.flagChanged()+partial);
        double progress=Math.min(1,age/6);
        double raised=entity.flagRaised()?1-Math.pow(1-progress,3):Math.pow(1-progress,3);
        double bounce=entity.flagRaised()?Math.sin(age*0.9)*Math.exp(-age/5)*0.08:0;
        poses.pushPose();
        poses.translate(0.5,0,0.5);poses.mulPose(Axis.YP.rotationDegrees(-state.getValue(VehicleStationBlock.FACING).toYRot()));poses.translate(-0.5,0,-0.5);
        poses.translate(4.5/16.0,24.2/16.0,8/16.0);
        poses.mulPose(Axis.ZP.rotationDegrees((float)((1-raised)*-10+bounce*20)));
        poses.scale((float)Math.max(.12,raised+bounce),(float)(.2+.8*raised),1);
        poses.translate(-4.5/16.0,-24.2/16.0,-8/16.0);
        HorizonVisualModels.render(HorizonVisualModels.FLAG,state,poses,buffers,light,overlay);
        poses.popPose();
    }
    @Override public boolean shouldRenderOffScreen(MachineInfoBlockEntity entity){return entity.getBlockState().is(CockpitContent.STATION.get());}
}
