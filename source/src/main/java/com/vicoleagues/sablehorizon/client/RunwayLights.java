package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.vicoleagues.sablehorizon.SableHorizon;
import java.io.IOException;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** One screen-space stroke for both lamp and halo. Reuse the surveyed lines,
 * respecting depth without writing a transparent halo into the depth buffer. */
@EventBusSubscriber(modid=SableHorizon.ID,value=Dist.CLIENT)
public final class RunwayLights {
    private static ShaderInstance program;
    private static final RenderType TRACE=RenderType.create("sablehorizon_runway_lights",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,VertexFormat.Mode.LINES,65536,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(()->program))
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    private RunwayLights(){}

    @SubscribeEvent
    public static void reload(RegisterShadersEvent event){
        program=null;
        var id=ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"runway_lights");
        try{
            event.registerShader(new ShaderInstance(event.getResourceProvider(),id,
                    DefaultVertexFormat.POSITION_COLOR_NORMAL),loaded->program=loaded);
        }catch(IOException ex){
            SableHorizon.LOG.warn("Cannot load {}, using standard airport lines",id,ex);
        }
    }

    static RenderType lines(){
        return program==null?RenderType.lines():TRACE;
    }
}
