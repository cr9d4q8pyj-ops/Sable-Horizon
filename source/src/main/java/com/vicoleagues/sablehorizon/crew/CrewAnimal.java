package com.vicoleagues.sablehorizon.crew;

import java.util.Comparator;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Airport crew share their home with all visitors. Only the duty post persists. */
public final class CrewAnimal extends PathfinderMob {
    public static final int IDLE = 0, GREET = 1, PLAY = 2, NAP = 3, TREAT = 4;
    private static final int[] DURATION = {1, 38, 48, 105, 36};
    private static final EntityDataAccessor<Boolean> STAY =
            SynchedEntityData.defineId(CrewAnimal.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> ACTION =
            SynchedEntityData.defineId(CrewAnimal.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> START =
            SynchedEntityData.defineId(CrewAnimal.class, EntityDataSerializers.LONG);

    public static final int DUTY_RADIUS = 20;
    private static final int VISIT_TICKS = 30 * 20;
    private @Nullable BlockPos home;
    private @Nullable UUID visitor;
    private int visitUntil, returnTicks;
    private int nextIdle, nextVoice, replyIn, lastPet, lastOrder;
    private int lastIdle = IDLE;

    public CrewAnimal(EntityType<? extends CrewAnimal> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        nextIdle = 45 + random.nextInt(75);
        nextVoice = 80 + random.nextInt(120);
        lastPet = lastOrder = -100;
    }

    static AttributeSupplier.Builder attributes(double health, double speed) {
        return createMobAttributes().add(Attributes.MAX_HEALTH, health)
                .add(Attributes.MOVEMENT_SPEED, speed).add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STAY, true);
        builder.define(ACTION, IDLE);
        builder.define(START, 0L);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 6, 0.05f));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    public boolean isCaptain() { return getType() == Crew.CAPTAIN.get(); }
    public boolean isResting() { return entityData.get(STAY); }
    public int gesture() { return entityData.get(ACTION); }
    public float gestureProgress(float partialTick) {
        if (gesture() == IDLE) return 0;
        long elapsed = level().getGameTime() - entityData.get(START);
        return Mth.clamp((elapsed + partialTick) / DURATION[gesture()], 0, 1);
    }

    // Walkers can brush past the duo without slowly nudging them off the porch.
    @Override public boolean isPushable() { return !isResting() && super.isPushable(); }
    @Override public boolean canBeLeashed() { return false; }
    @Override public boolean startRiding(Entity vehicle, boolean force) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level from, Level to) { return false; }
    @Override public SoundSource getSoundSource() { return SoundSource.NEUTRAL; }
    @Override protected SoundEvent getHurtSound(DamageSource source) {
        return isCaptain() ? SoundEvents.CAT_HURT : SoundEvents.WOLF_HURT;
    }
    @Override protected SoundEvent getDeathSound() {
        return isCaptain() ? SoundEvents.CAT_DEATH : SoundEvents.WOLF_DEATH;
    }

    public @Nullable BlockPos dutyHome() { return home; }

    /** Feet position in the current dimension. Reaffirming it must not cancel a visit. */
    public void assignHome(BlockPos post) {
        if (level().isClientSide || post.equals(home)) return;
        home = post.immutable();
        restrictTo(home, DUTY_RADIUS);
        order(null);
    }

    private void order(@Nullable UUID player) {
        visitor = player;
        visitUntil = tickCount + VISIT_TICKS;
        returnTicks = 0;
        entityData.set(STAY, player == null);
        getNavigation().stop();
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home != null) tag.putLong("CrewHome", home.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Old CrewLeader orders expire on load, including orders from absent players.
        order(null);
        if (tag.contains("CrewHome", Tag.TAG_LONG)) assignHome(BlockPos.of(tag.getLong("CrewHome")));
        setPersistenceRequired();
    }

    private void begin(int action) {
        replyIn = 0;
        entityData.set(START, level().getGameTime());
        entityData.set(ACTION, action);
        nextIdle = 65 + random.nextInt(90);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (home != null) dutyStep(home);
        if (gesture() != IDLE && gestureProgress(0) >= 1) entityData.set(ACTION, IDLE);
        if (replyIn > 0 && --replyIn == 0 && gesture() == IDLE) {
            begin(GREET);
            playSound(isCaptain() ? SoundEvents.CAT_PURREOW : SoundEvents.WOLF_PANT, 0.40f, 1.14f);
        }
        if (gesture() == IDLE && replyIn == 0 && onGround() && getNavigation().isDone() && --nextIdle <= 0) {
            // Sample without an immediate repeat. Never lie down while on a walking order.
            int choices = isResting() ? 3 : 2;
            int action = 1 + random.nextInt(choices);
            if (action == lastIdle) action = action % choices + 1;
            lastIdle = action;
            begin(action);
            idleVoice(action);
        }
    }

    // The server alone chooses the cue. Leave a quiet gap after either member speaks.
    private void idleVoice(int action) {
        if (!isResting() || tickCount < nextVoice || !level().hasNearbyAlivePlayer(getX(), getY(), getZ(), 16)) return;
        SoundEvent cue = switch (action) {
            case NAP -> isCaptain() ? SoundEvents.CAT_PURR : SoundEvents.WOLF_PANT;
            case PLAY -> isCaptain() ? SoundEvents.CAT_PURREOW : SoundEvents.WOLF_AMBIENT;
            default -> isCaptain() ? SoundEvents.CAT_AMBIENT : SoundEvents.WOLF_PANT;
        };
        playSound(cue, action == NAP ? .22f : .38f, 1.02f + random.nextFloat() * .12f);
        nextVoice = tickCount + 320 + random.nextInt(221);
        for (var mate : level().getEntitiesOfClass(CrewAnimal.class, getBoundingBox().inflate(12), other -> other != this))
            mate.nextVoice = Math.max(mate.nextVoice, mate.tickCount + 60);
    }

    private void dutyStep(BlockPos post) {
        double distance = position().distanceToSqr(Vec3.atBottomCenterOf(post));
        if (visitor == null && returnTicks == 0 && distance <= DUTY_RADIUS * DUTY_RADIUS) return;
        if (visitor != null) {
            Player player = level().getPlayerByUUID(visitor);
            if (tickCount >= visitUntil || player == null || !player.isAlive() || player.isSpectator()
                    || player.isPassenger() || player.getAbilities().flying || !isWithinRestriction(player.blockPosition())
                    || distance > DUTY_RADIUS * DUTY_RADIUS || distanceToSqr(player) > 24 * 24) {
                order(null);
            } else {
                double gap = distanceToSqr(player);
                if (gap < 1.6 * 1.6) getNavigation().stop();
                else if (gap > 2.4 * 2.4 && tickCount % 10 == 0) getNavigation().moveTo(player, 1.12);
                return;
            }
        }
        if (distance <= 1.5 * 1.5) {
            order(null);
            return;
        }
        entityData.set(STAY, false);
        if (returnTicks++ % 10 != 0) return;
        if (!level().isLoaded(post)) {
            getNavigation().stop();
            return;
        }
        if (distance <= 28 * 28 && returnTicks < 120) {
            getNavigation().moveTo(post.getX() + .5, post.getY(), post.getZ() + .5, 1.15);
        } else {
            getNavigation().stop();
            if (safeReturn(post)) order(null);
        }
    }

    /** Only recover to a loaded, dry surface with room for this species. Never teleport to a player. */
    private boolean safeReturn(BlockPos post) {
        for (var at : BlockPos.withinManhattan(post, 2, 1, 2)) {
            if (!level().isAreaLoaded(at, 1)
                    || !level().getWorldBorder().isWithinBounds(at) || !level().isInWorldBounds(at.above())
                    || !level().isInWorldBounds(at.below())) continue;
            var floor = at.below();
            if (!level().getBlockState(floor).isFaceSturdy(level(), floor, Direction.UP)
                    || WalkNodeEvaluator.getPathTypeStatic(this, at) != PathType.WALKABLE) continue;
            var target = Vec3.atBottomCenterOf(at);
            AABB bounds = getBoundingBox().move(target.subtract(position()));
            if (!level().noCollision(this, bounds) || level().containsAnyLiquid(bounds)
                    || !level().getEntities(this, bounds, Entity::isAlive).isEmpty()) continue;
            setDeltaMovement(Vec3.ZERO);
            fallDistance = 0;
            teleportTo(target.x, target.y, target.z);
            return true;
        }
        return false;
    }

    private boolean likes(ItemStack stack) {
        return isCaptain()
                ? stack.is(Items.COD) || stack.is(Items.SALMON) || stack.is(Items.COOKED_COD) || stack.is(Items.COOKED_SALMON)
                : stack.is(Items.COOKED_CHICKEN) || stack.is(Items.COOKED_BEEF);
    }

    @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        boolean feed = likes(stack);
        if (!feed && (hand != InteractionHand.MAIN_HAND || !stack.isEmpty())) return InteractionResult.PASS;
        if (player.isSpectator() || player.level() != level() || !player.canInteractWithEntity(this, 1.0))
            return InteractionResult.PASS;
        if (!(level() instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        if (!feed && player.isShiftKeyDown()) {
            if (home == null) assignHome(blockPosition());
            if (!isWithinRestriction(player.blockPosition()) || !isWithinRestriction()) {
                player.displayClientMessage(Component.translatable("sablehorizon.crew.boundary", getDisplayName()), true);
            } else if (visitor != null && !visitor.equals(player.getUUID())) {
                player.displayClientMessage(Component.translatable("sablehorizon.crew.busy", getDisplayName()), true);
            } else if (tickCount - lastOrder >= 10) {
                lastOrder = tickCount;
                order(visitor == null ? player.getUUID() : null);
                begin(GREET);
                player.displayClientMessage(Component.translatable(
                        isResting() ? "sablehorizon.crew.stay" : "sablehorizon.crew.follow", getDisplayName()), true);
                playSound(isCaptain() ? SoundEvents.CAT_PURREOW : SoundEvents.WOLF_AMBIENT, 0.5f, 1.12f);
            }
        } else if (feed && gesture() != TREAT) {
            stack.consume(1, player);
            heal(5);
            begin(TREAT);
            playSound(isCaptain() ? SoundEvents.CAT_EAT : SoundEvents.GENERIC_EAT, 0.55f, 1.2f);
            hearts(server);
        } else if (!feed && gesture() != TREAT && tickCount - lastPet >= 15) {
            lastPet = tickCount;
            begin(random.nextBoolean() ? GREET : PLAY);
            playSound(isCaptain() ? SoundEvents.CAT_PURR : SoundEvents.WOLF_PANT, 0.6f, 1.08f);
            hearts(server);
            player.displayClientMessage(Component.translatable(
                    isCaptain() ? "sablehorizon.crew.cat" : "sablehorizon.crew.dog"), true);
            // Only the nearest, visible partner replies. A reply never triggers another.
            server.getEntitiesOfClass(CrewAnimal.class, getBoundingBox().inflate(6),
                    mate -> mate.isCaptain() != isCaptain() && mate.isAlive() && mate.gesture() == IDLE && mate.replyIn == 0
                            && distanceToSqr(mate) <= 36 && hasLineOfSight(mate)).stream()
                    .min(Comparator.comparingDouble(this::distanceToSqr)).ifPresent(mate -> mate.replyIn = 9);
        }
        getLookControl().setLookAt(player, 30, 30);
        return InteractionResult.CONSUME;
    }

    private void hearts(ServerLevel server) {
        server.sendParticles(ParticleTypes.HEART, getX(), getY() + getBbHeight() + 0.15, getZ(),
                3, 0.16, 0.10, 0.16, 0.01);
    }
}
