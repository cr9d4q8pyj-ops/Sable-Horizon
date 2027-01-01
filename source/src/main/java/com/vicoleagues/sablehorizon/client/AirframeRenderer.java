package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;

/** All airframe parts share the original marker type. Unassembled blocks are chunk geometry. */
final class AirframeRenderer implements BlockEntityRenderer<Marker> {
    private final WingRenderer wings;
    private final GearRenderer gear;

    AirframeRenderer(BlockEntityRendererProvider.Context context){wings=new WingRenderer(context);gear=new GearRenderer(wings);}
    static void install(ModelEvent.ModifyBakingResult event){GearModel.install(event);}
    @Override public int getViewDistance(){return wings.getViewDistance();}
    @Override public AABB getRenderBoundingBox(Marker marker){
        if(marker.blade() instanceof GearModel.Wheel wheel){
            var p=marker.getBlockPos();
            return new AABB(p.getX(),p.getY()-wheel.size().travel(),p.getZ(),p.getX()+1,p.getY()+1,p.getZ()+1).inflate(.125,0,.125);
        }
        return wings.getRenderBoundingBox(marker);
    }
    @Override public boolean shouldRender(Marker marker,Vec3 camera){
        if(marker.blade()==null)return false;
        return marker.blade() instanceof GearModel.Wheel
                ? BlockEntityRenderer.super.shouldRender(marker,camera)
                : wings.shouldRender(marker,camera);
    }
    @Override public void render(Marker marker,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        if(marker.blade() instanceof GearModel.Wheel wheel)gear.draw(marker,wheel,partial,poses,buffers,light,overlay);
        else wings.render(marker,partial,poses,buffers,light,overlay);
    }
}
