package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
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
    static final ModelResourceLocation ADVANCED_ROTOR=part("shaft_thruster_advanced_rotor");
    static final ModelResourceLocation COMPLETE_ROTOR=part("shaft_thruster_complete_rotor");
    static final ModelResourceLocation COMPLETE_REAR=part("shaft_thruster_complete_rear");
    static final ModelResourceLocation PILOT=part("blaze_cockpit_pilot");
    static final ModelResourceLocation RODS=part("blaze_cockpit_rods");
    static final ModelResourceLocation FLAG=part("vehicle_station_flag");
    static final ModelResourceLocation SIGNAL=part("vehicle_station_signal");
    private static final ModelResourceLocation CAB_PLANE=part("blaze_cockpit_airplane");
    private static final ModelResourceLocation CAB_RAIL=part("blaze_cockpit_rail");
    private static final ModelResourceLocation STATION_PLANE=part("vehicle_station_airplane");
    private static final ModelResourceLocation STATION_RAIL=part("vehicle_station_rail");
    private static ModelResourceLocation part(String name){
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"block/"+name));
    }
    static void register(ModelEvent.RegisterAdditional event){
        event.register(ROTOR);event.register(PILOT);event.register(RODS);event.register(FLAG);event.register(SIGNAL);
        event.register(ADVANCED_ROTOR);
        event.register(COMPLETE_ROTOR);event.register(COMPLETE_REAR);
        event.register(CAB_PLANE);event.register(CAB_RAIL);
        event.register(STATION_PLANE);event.register(STATION_RAIL);
    }
    static void trim(TransportMode mode,boolean station,BlockState state,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        if(mode==TransportMode.AIRSHIP)return;
        boolean plane=mode==TransportMode.AIRPLANE;
        var part=station?(plane?STATION_PLANE:STATION_RAIL):(plane?CAB_PLANE:CAB_RAIL);
        // Only enamel quads are tinted. Brass fittings and the raised emblem keep their own colour.
        render(part,state,poses,buffers,light,overlay,plane?0x108EAE:0xE93729);
    }
    static void render(ModelResourceLocation part,BlockState state,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        render(part,state,poses,buffers,light,overlay,0xFFFFFF);
    }
    private static void render(ModelResourceLocation part,BlockState state,PoseStack poses,MultiBufferSource buffers,int light,int overlay,int rgb){
        var minecraft=Minecraft.getInstance();
        minecraft.getBlockRenderer().getModelRenderer().renderModel(poses.last(),buffers.getBuffer(RenderType.cutout()),state,
                minecraft.getModelManager().getModel(part),(rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f,light,overlay);
    }
    private HorizonVisualModels(){}
}
