package com.vicoleagues.sablehorizon.crew;

import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class Crew {
    private static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, SableHorizon.ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, SableHorizon.ID);

    public static final DeferredHolder<EntityType<?>, EntityType<CrewAnimal>> CAPTAIN =
            member("captain", 0.65f, 0.88f, 0.615f);
    public static final DeferredHolder<EntityType<?>, EntityType<CrewAnimal>> FIRST_OFFICER =
            member("first_officer", 0.80f, 1.09f, 0.78f);

    public static final DeferredHolder<Item, DeferredSpawnEggItem> CAPTAIN_EGG =
            ITEMS.register("captain_spawn_egg", () -> new CrewEgg(
                    CAPTAIN, 0xf29a42, 0x20344c, new Item.Properties()));
    public static final DeferredHolder<Item, DeferredSpawnEggItem> FIRST_OFFICER_EGG =
            ITEMS.register("first_officer_spawn_egg", () -> new CrewEgg(
                    FIRST_OFFICER, 0xfff7e8, 0xc8443f, new Item.Properties()));

    private static DeferredHolder<EntityType<?>, EntityType<CrewAnimal>> member(
            String id, float width, float height, float eyeHeight) {
        return TYPES.register(id, key -> EntityType.Builder.of(CrewAnimal::new, MobCategory.CREATURE)
                .sized(width, height).eyeHeight(eyeHeight).clientTrackingRange(10).build(key.toString()));
    }

    public static void register(IEventBus bus) {
        CrewRoster.register(bus);
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(CAPTAIN.get(), CrewAnimal.attributes(18, 0.30).build());
            event.put(FIRST_OFFICER.get(), CrewAnimal.attributes(26, 0.32).build());
        });
    }

    private Crew() {}
}
