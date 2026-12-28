package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Client-only baked parts. Geometry is baked on reload, never rebuilt per frame. */
final class HorizonVisualModels {
    static final ModelResourceLocation ROTOR=part("shaft_thruster_rotor");
    static final ModelResourceLocation PILOT=part("blaze_cockpit_pilot");
    static final ModelResourceLocation RODS=part("blaze_cockpit_rods");
    static final ModelResourceLocation FLAG=part("vehicle_station_flag");
    private static ModelResourceLocation part(String name){
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"block/"+name));
    }
    static void register(ModelEvent.RegisterAdditional event){event.register(ROTOR);event.register(PILOT);event.register(RODS);event.register(FLAG);}
    static void render(ModelResourceLocation part,BlockState state,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var minecraft=Minecraft.getInstance();
        minecraft.getBlockRenderer().getModelRenderer().renderModel(poses.last(),buffers.getBuffer(RenderType.cutout()),state,
                minecraft.getModelManager().getModel(part),1,1,1,light,overlay);
    }
    private HorizonVisualModels(){}
}
