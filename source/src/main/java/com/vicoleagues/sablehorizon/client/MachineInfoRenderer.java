package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** Radar and station share a BE type, so register one renderer that dispatches by block. */
public final class MachineInfoRenderer implements BlockEntityRenderer<MachineInfoBlockEntity> {
    private final StationFlagRenderer station;
    private final RadarRenderer radar;
    public MachineInfoRenderer(BlockEntityRendererProvider.Context context){station=new StationFlagRenderer(context);radar=new RadarRenderer(context);}
    @Override public void render(MachineInfoBlockEntity entity,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        if(entity.getBlockState().is(CockpitContent.RADAR.get()))radar.render(entity,partial,poses,buffers,light,overlay);
        else station.render(entity,partial,poses,buffers,light,overlay);
    }
    @Override public boolean shouldRenderOffScreen(MachineInfoBlockEntity entity){return entity.getBlockState().is(CockpitContent.STATION.get());}
}
