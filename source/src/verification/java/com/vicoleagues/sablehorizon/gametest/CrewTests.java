package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.crew.Crew;
import com.vicoleagues.sablehorizon.crew.CrewAnimal;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder("sablehorizon_crew")
@PrefixGameTestTemplate(false)
public final class CrewTests {
    private static void deck(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++)
            h.setBlock(x, 0, z, Blocks.SPRUCE_PLANKS);
    }

    // Each species has one slot across the whole server. Run these fixtures in separate batches.
    @GameTest(template = "empty", batch = "crew_meals")
    public static void eggsAndMeals(GameTestHelper h) {
        deck(h);
        var catEgg = Crew.CAPTAIN_EGG.get();
        var dogEgg = Crew.FIRST_OFFICER_EGG.get();
        h.assertTrue(catEgg.getType(catEgg.getDefaultInstance()) == Crew.CAPTAIN.get(), "captain egg");
        h.assertTrue(dogEgg.getType(dogEgg.getDefaultInstance()) == Crew.FIRST_OFFICER.get(), "officer egg");
        var cat = h.spawn(Crew.CAPTAIN.get(), 1, 1, 2);
        var dog = h.spawn(Crew.FIRST_OFFICER.get(), 3, 1, 2);
        h.assertTrue(cat.isAddedToLevel() && dog.isAddedToLevel(), "one slot per species");
        h.assertTrue(cat.isCaptain() && !dog.isCaptain() && cat.isResting() && dog.isResting(), "species and duty");
        h.assertTrue(!cat.canBeLeashed() && !dog.canBeLeashed() && !cat.startRiding(dog, true)
                && !dog.canUsePortal(false), "crew cannot be carried away");
        var guest = h.makeMockPlayer(GameType.SURVIVAL);
        guest.setPos(cat.position().add(1, 0, 1));
        var fish = new ItemStack(Items.SALMON, 3);
        guest.setItemInHand(MAIN_HAND, fish);
        h.assertTrue(!dog.interact(guest, MAIN_HAND).consumesAction() && fish.getCount() == 3, "no wrong meal");
        cat.setHealth(6);
        cat.interact(guest, MAIN_HAND);
        cat.interact(guest, MAIN_HAND);
        h.assertTrue(cat.gesture() == CrewAnimal.TREAT && cat.getHealth() == 11 && fish.getCount() == 2,
                "one serving, cooldown, heal");
        var steak = new ItemStack(Items.COOKED_BEEF);
        guest.getAbilities().instabuild = true;
        guest.setItemInHand(MAIN_HAND, steak);
        dog.interact(guest, MAIN_HAND);
        h.assertTrue(dog.gesture() == CrewAnimal.TREAT && steak.getCount() == 1, "creative meal");
        guest.setPos(guest.position().add(16, 0, 0));
        guest.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        guest.setShiftKeyDown(true);
        h.assertTrue(!dog.interact(guest, MAIN_HAND).consumesAction() && dog.isResting(), "distant order");
        SableHorizon.LOG.info("CREW two eggs, species, diet, heal, cooldown, creative, range");
        cat.discard();
        dog.discard();
        h.succeed();
    }

    @GameTest(template = "empty", batch = "crew_orders", timeoutTicks = 195)
    public static void ordersAndPersistence(GameTestHelper h) {
        deck(h);
        var level = h.getLevel();
        var dog = h.spawn(Crew.FIRST_OFFICER.get(), 0, 1, 2);
        var origin = dog.position();
        var home = dog.blockPosition();
        h.assertTrue(home.equals(dog.dutyHome()), "join assigns a duty post");
        var guide = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CrewGuide"));
        guide.setGameMode(GameType.SURVIVAL);
        guide.setPos(origin.add(1, 0, 0));
        level.addNewPlayer(guide);
        guide.setShiftKeyDown(true);
        dog.interact(guide, MAIN_HAND);
        h.assertTrue(!dog.isResting(), "start following");
        var saved = dog.saveWithoutId(new CompoundTag());
        h.assertTrue(saved.contains("CrewHome") && !saved.contains("CrewLeader"), "only the post persists");
        var clone = Crew.FIRST_OFFICER.get().create(level);
        clone.load(saved);
        h.assertTrue(clone.isResting() && clone.gesture() == CrewAnimal.IDLE && clone.isPersistenceRequired()
                && home.equals(clone.dutyHome()), "post restored without a visitor or stale pose");
        saved.remove("CrewHome");
        saved.putUUID("CrewLeader", guide.getUUID());
        var legacy = Crew.FIRST_OFFICER.get().create(level);
        legacy.load(saved);
        h.assertTrue(legacy.isResting() && legacy.dutyHome() == null
                && !legacy.saveWithoutId(new CompoundTag()).contains("CrewLeader"), "legacy owner ignored");
        guide.setPos(origin.add(4, 0, 0));
        h.runAtTickTime(45, () -> {
            h.assertTrue(dog.getX() - origin.x > 1.0 && dog.distanceTo(guide) < 2.5, "walk to guide");
            var visitor = h.makeMockPlayer(GameType.SURVIVAL);
            visitor.setPos(dog.position().add(0, 0, 1));
            visitor.setShiftKeyDown(true);
            dog.interact(visitor, MAIN_HAND);
            h.assertTrue(!dog.isResting(), "other visitors cannot interrupt the walk");
            dog.interact(guide, MAIN_HAND);
            h.assertTrue(dog.isResting() && !dog.saveWithoutId(new CompoundTag()).contains("CrewLeader"), "stay");
        });
        h.runAtTickTime(65, () -> {
            dog.interact(guide, MAIN_HAND);
            h.assertTrue(!dog.isResting(), "second order");
            level.removePlayerImmediately(guide, Entity.RemovalReason.DISCARDED);
        });
        h.runAtTickTime(175, () -> {
            h.assertTrue(dog.isResting() && dog.getNavigation().isDone()
                    && dog.position().distanceTo(origin) <= 1.6, "return after disconnect");
            // Vertical displacement stays inside the loaded test chunk.
            dog.setPos(origin.add(0, 32, 0));
        });
        h.runAtTickTime(185, () -> {
            h.assertTrue(dog.isResting() && home.equals(dog.blockPosition()) && dog.isAlive(), "safe return to post");
            SableHorizon.LOG.info("CREW temporary walk, stay, legacy NBT, disconnect and safe return");
            dog.discard();
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "crew_idle", timeoutTicks = 235)
    public static void pairedGreetingAndIdle(GameTestHelper h) {
        deck(h);
        var cat = h.spawn(Crew.CAPTAIN.get(), 1, 1, 1);
        var dog = h.spawn(Crew.FIRST_OFFICER.get(), 3, 1, 1);
        var guest = h.makeMockPlayer(GameType.SURVIVAL);
        guest.setPos(cat.position().add(0, 0, 1));
        cat.interact(guest, MAIN_HAND);
        h.assertTrue(cat.gesture() == CrewAnimal.GREET || cat.gesture() == CrewAnimal.PLAY, "pet");
        h.runAtTickTime(18, () -> {
            h.assertTrue(dog.gesture() == CrewAnimal.GREET && dog.gestureProgress(0.5f) > 0
                    && dog.gestureProgress(0.5f) < 1, "one delayed answer");
        });
        h.runAtTickTime(60, () -> h.assertTrue(dog.gesture() == CrewAnimal.IDLE
                && cat.gesture() == CrewAnimal.IDLE, "gestures finish"));
        h.onEachTick(() -> {
            if (h.getTick() > 60 && dog.gesture() != CrewAnimal.IDLE) {
                h.assertTrue(dog.isResting() && dog.gesture() <= CrewAnimal.NAP, "random idle");
                SableHorizon.LOG.info("CREW pet, companion answer, idle={}", dog.gesture());
                cat.discard();
                dog.discard();
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", batch = "crew_roster")
    public static void oneSlotPerSpecies(GameTestHelper h) {
        deck(h);
        var level = h.getLevel();
        var guest = h.makeMockPlayer(GameType.SURVIVAL);
        var egg = Crew.CAPTAIN_EGG.get();
        var stack = new ItemStack(egg, 2);
        guest.setItemInHand(MAIN_HAND, stack);
        var floor = h.absolutePos(new BlockPos(1, 0, 2));
        var point = Vec3.atBottomCenterOf(floor.above());
        guest.setPos(point.add(1, 0, 1));
        var hit = new BlockHitResult(point, Direction.UP, floor, false);
        h.assertTrue(egg.useOn(new UseOnContext(guest, MAIN_HAND, hit)).consumesAction()
                && stack.getCount() == 1, "first egg used");
        h.assertTrue(egg.useOn(new UseOnContext(guest, MAIN_HAND, hit)) == InteractionResult.FAIL
                && stack.getCount() == 1, "duplicate egg refused without consuming it");
        var cats = level.getEntitiesOfClass(CrewAnimal.class, new AABB(floor.above()).inflate(2), CrewAnimal::isCaptain);
        h.assertTrue(cats.size() == 1, "one captain from two attempts");
        var cat = cats.getFirst();
        var extra = Crew.CAPTAIN.get().create(level);
        extra.setPos(point.add(2, 0, 0));
        h.assertTrue(!level.addFreshEntity(extra), "second captain rejected on join");
        var saved = cat.saveWithoutId(new CompoundTag());
        cat.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        var replacement = Crew.CAPTAIN.get().create(level);
        replacement.setPos(point);
        h.assertTrue(!level.addFreshEntity(replacement), "chunk unload keeps the slot reserved");
        var restored = Crew.CAPTAIN.get().create(level);
        restored.load(saved);
        level.addLegacyChunkEntities(Stream.of(restored));
        h.assertTrue(level.getEntity(cat.getUUID()) == restored, "reserved captain can reload from disk");
        restored.discard();
        var successor = Crew.CAPTAIN.get().create(level);
        successor.setPos(point);
        h.assertTrue(level.addFreshEntity(successor), "discard releases slot for another captain");
        successor.discard();
        SableHorizon.LOG.info("CREW one slot, duplicate egg refund, unload, reload and replacement");
        h.succeed();
    }
}
