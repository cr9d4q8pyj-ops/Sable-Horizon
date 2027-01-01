package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Pilot motion and glowing rods use baked parts and the existing control signal. */
public final class CockpitRenderer implements BlockEntityRenderer<BlockEntity> {
    public CockpitRenderer(BlockEntityRendererProvider.Context context) {}
    @Override public void render(BlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var world=entity.getLevel();
        if(world==null)return;
        var state=entity.getBlockState();
        var face=state.getValue(CockpitBlock.FACING);
        var pos=entity.getBlockPos();
        var cab=entity instanceof CockpitControl control?control:null;
        boolean working=cab!=null && cab.animationWorking();
        boolean airplane=cab!=null && cab.tuning().airplane();
        float time=AnimationTickHolder.getRenderTime(world);
        float headTurn=(float)Math.sin((time+pos.asLong()%31)/60)*.18f;
        float tilt=0;
        if(airplane){
            // Same interpolation as the rudder and elevator, without looking up a wing.
            // Leave room between the goggles, the roof and the back of the seat.
            var controls=cab.airplane().surfaces();
            double now=world.getGameTime()+(double)partial;
            float rudder=controls.degrees(Kind.RUDDER,face,pos,pos,now);
            float elevator=controls.degrees(Kind.ELEVATOR,face,pos,pos,now);
            headTurn=headTurn*.22f-(float)Math.toRadians(rudder*.47f);
            tilt=elevator*.42f;
        }
        double bob=Math.sin(time/11)*(working?.025:.012);
        poses.pushPose();
        poses.translate(.5,0,.5);
        poses.mulPose(Axis.YP.rotationDegrees(180-face.toYRot()));
        poses.translate(-.5,0,-.5);
        if(cab!=null)HorizonVisualModels.trim(cab.tuning().mode(),false,state,poses,buffers,light,overlay);
        poses.pushPose();
        poses.translate(.5,10.5/16.0+bob,.625);
        poses.mulPose(Axis.YP.rotation(headTurn));
        if(tilt!=0)poses.mulPose(Axis.XP.rotationDegrees(tilt));
        poses.translate(-.5,-10.5/16.0,-.625);
        HorizonVisualModels.render(HorizonVisualModels.PILOT,state,poses,buffers,LightTexture.FULL_BRIGHT,overlay);
        poses.popPose();
        poses.pushPose();
        poses.translate(.5,Math.sin(time/8+.7)*(working?.025:.01),.625);
        poses.mulPose(Axis.YP.rotation((float)Math.sin(time/20)*.15f));
        poses.translate(-.5,0,-.625);
        HorizonVisualModels.render(HorizonVisualModels.RODS,state,poses,buffers,LightTexture.FULL_BRIGHT,overlay);
        poses.popPose();
        if(airplane && working)AirfieldLamps.cockpit(poses,buffers,world.getGameTime(),partial);
        poses.popPose();
    }
}
