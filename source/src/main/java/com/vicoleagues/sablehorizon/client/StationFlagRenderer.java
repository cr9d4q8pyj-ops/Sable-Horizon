package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.cockpit.VehicleStationBlock;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** The station's existing docking signal drives the anchor flag or the airport
 * arrival arm. Neither signal is an instruction to enter a runway. */
public final class StationFlagRenderer implements BlockEntityRenderer<MachineInfoBlockEntity> {
    public StationFlagRenderer(BlockEntityRendererProvider.Context context) {}

    @Override public void render(MachineInfoBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var state=entity.getBlockState();
        if(entity.getLevel()==null || !state.is(CockpitContent.STATION.get()))return;
        var mode=entity.transportMode();
        long tick=entity.getLevel().getGameTime();
        double age=entity.flagChanged()==Long.MIN_VALUE?100:Math.max(0,tick-entity.flagChanged()+partial);
        poses.pushPose();
        poses.translate(.5,0,.5);
        poses.mulPose(Axis.YP.rotationDegrees(-state.getValue(VehicleStationBlock.FACING).toYRot()));
        poses.translate(-.5,0,-.5);
        if(mode==TransportMode.AIRSHIP){
            double progress=Math.min(1,age/6);
            double raised=entity.flagRaised()?1-Math.pow(1-progress,3):Math.pow(1-progress,3);
            double bounce=entity.flagRaised() && age<40?Math.sin(age*.9)*Math.exp(-age/5)*.08:0;
            poses.translate(4.5/16.0,24.2/16.0,8/16.0);
            poses.mulPose(Axis.ZP.rotationDegrees((float)((1-raised)*-10+bounce*20)));
            poses.scale((float)Math.max(.12,raised+bounce),(float)(.2+.8*raised),1);
            poses.translate(-4.5/16.0,-24.2/16.0,-8/16.0);
            HorizonVisualModels.render(HorizonVisualModels.FLAG,state,poses,buffers,light,overlay);
        }else{
            HorizonVisualModels.trim(mode,true,state,poses,buffers,light,overlay);
            if(mode==TransportMode.AIRPLANE){
                // Swing clear of the fixed sign, settle against the stop, then stay put.
                float p=(float)Math.min(1,age/10);
                float raised=p*p*(3-2*p);
                if(!entity.flagRaised())raised=1-raised;
                float settle=entity.flagRaised() && age>10 && age<20
                        ?(float)(2*Math.sin((age-10)*Math.PI/5)*(20-age)/10):0;
                var base=poses.last();
                poses.pushPose();
                poses.translate(4/16f,25.6f/16,0);
                poses.mulPose(Axis.ZP.rotationDegrees(27*raised+settle));
                poses.translate(-4/16f,-25.6f/16,0);
                HorizonVisualModels.render(HorizonVisualModels.SIGNAL,state,poses,buffers,light,overlay);
                AirfieldLamps.station(base,poses.last(),buffers,raised,tick,partial);
                poses.popPose();
            }
        }
        poses.popPose();
    }

    @Override public boolean shouldRenderOffScreen(MachineInfoBlockEntity entity){
        return entity.getBlockState().is(CockpitContent.STATION.get());
    }
}
