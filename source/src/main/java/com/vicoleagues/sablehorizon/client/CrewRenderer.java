package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.crew.Crew;
import com.vicoleagues.sablehorizon.crew.CrewAnimal;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Keep both renderer providers and both mesh suppliers on the physical client. */
@EventBusSubscriber(modid = SableHorizon.ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CrewRenderer extends MobRenderer<CrewAnimal, CrewModel> {
    private static final ModelLayerLocation CAT = layer("captain");
    private static final ModelLayerLocation DOG = layer("first_officer");
    private final ResourceLocation skin;

    private static ModelLayerLocation layer(String id) {
        return new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(SableHorizon.ID, id), "main");
    }

    private CrewRenderer(EntityRendererProvider.Context context, ModelLayerLocation layer) {
        super(context, new CrewModel(context.bakeLayer(layer)), layer == CAT ? 0.31F : 0.39F);
        skin = layer.getModel().withPath(path -> "textures/entity/" + path + ".png");
    }

    @Override public ResourceLocation getTextureLocation(CrewAnimal animal) { return skin; }

    @SubscribeEvent public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(CAT, () -> CrewModel.mesh(true));
        event.registerLayerDefinition(DOG, () -> CrewModel.mesh(false));
    }

    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Crew.CAPTAIN.get(), context -> new CrewRenderer(context, CAT));
        event.registerEntityRenderer(Crew.FIRST_OFFICER.get(), context -> new CrewRenderer(context, DOG));
    }
}
