package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** The item carries a preview only. The server never accepts a list of targets from a client. */
public final class EngineLinker extends Item {
    private static final String KEY = "sablehorizon:linker";
    private static final Map<ServerPlayer, Draft> drafts = new WeakHashMap<>();
    private static final String PREFIX = "sablehorizon.linker.";

    public EngineLinker() { super(new Properties().stacksTo(1)); }

    public enum Mode {
        ONLY("only", ChatFormatting.LIGHT_PURPLE, 0xbc74ff),
        ADD("add", ChatFormatting.AQUA, 0x25ffff),
        REMOVE("remove", ChatFormatting.GOLD, 0xff9128);
        final String key;
        final ChatFormatting style;
        public final int color;
        Mode(String key, ChatFormatting style, int color) {
            this.key = key;
            this.style = style;
            this.color = color;
        }
        public Component label() { return msg(key).copy().withStyle(style); }
        public DustParticleOptions dust() {
            return new DustParticleOptions(new Vector3f(color >> 16 & 255, color >> 8 & 255, color & 255).div(255), .95f);
        }
    }

    private static Component msg(String key, Object... args) { return Component.translatable(PREFIX + key, args); }
    public static CompoundTag preview(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(KEY);
    }
    public static Mode mode(CompoundTag tag) {
        int index = tag.getInt("Mode");
        return index == 1 ? Mode.ADD : index == 2 ? Mode.REMOVE : Mode.ONLY;
    }
    private static void sync(ServerPlayer p, ItemStack stack, Mode mode, Draft draft) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Mode", mode.ordinal());
        if (draft != null && (draft.corner != null || !draft.selected.isEmpty())) {
            drafts.put(p, draft);
            tag.putUUID("Token", draft.token);
            tag.putUUID("Ship", draft.ship);
            tag.putLong("Cab", draft.cab.asLong());
            if (draft.corner != null) tag.putLong("Corner", draft.corner.asLong());
            tag.putLongArray("Marks", draft.selected.stream().mapToLong(BlockPos::asLong).toArray());
        } else drafts.remove(p);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(KEY, tag));
        p.getInventory().setChanged();
        p.inventoryMenu.broadcastChanges();
    }
    private static Draft current(ServerPlayer p, CompoundTag tag) {
        var draft = drafts.get(p);
        return draft != null && tag.hasUUID("Token") && draft.token.equals(tag.getUUID("Token")) ? draft : null;
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer p) {
            var tag = preview(stack);
            var mode = mode(tag);
            boolean clear = p.isShiftKeyDown();
            var draft = clear ? null : current(p, tag);
            if (!clear) mode = Mode.values()[(mode.ordinal() + 1) % 3];
            sync(p, stack, mode, draft);
            p.displayClientMessage(clear ? msg("clear") : msg("status", mode.label(), draft == null ? 0 : draft.selected.size()), true);
            level.playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, .65f, clear ? .65f : 1 + .25f * mode.ordinal());
        }
        player.getCooldowns().addCooldown(this, 6);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
    @Override public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !newStack.is(this);
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flags) {
        var tag = preview(stack);
        lines.add(msg("status", mode(tag).label(), tag.getLongArray("Marks").length));
        for (String key : List.of("pick", "box", "all", "air", "apply", "cancel"))
            lines.add(msg(key).copy().withStyle(ChatFormatting.GRAY));
    }

    private static final class Draft {
        final UUID token = UUID.randomUUID();
        final UUID ship;
        final BlockPos cab;
        final WeakReference<BlockEntity> cockpit;
        final Map<BlockPos, WeakReference<BlockEntity>> layout = new LinkedHashMap<>();
        final Set<BlockPos> selected = new LinkedHashSet<>();
        BlockPos corner;
        Draft(ServerSubLevel sub, BlockEntity cab, Map<BlockPos, BlockEntity> engines) {
            ship = sub.getUniqueId();
            this.cab = cab.getBlockPos();
            cockpit = new WeakReference<>(cab);
            engines.forEach((pos, engine) -> layout.put(pos, new WeakReference<>(engine)));
        }
        void validate(ServerSubLevel sub, BlockEntity cab, Map<BlockPos, BlockEntity> engines) {
            if (!ship.equals(sub.getUniqueId())) throw error("other");
            if (cockpit.get() != cab || !layout.keySet().equals(engines.keySet())) throw error("stale");
            for (var entry : engines.entrySet())
                if (layout.get(entry.getKey()).get() != entry.getValue()) throw error("stale");
        }
    }
    private static IllegalStateException error(String key) { return new IllegalStateException(PREFIX + key); }

    static void click(PlayerInteractEvent.RightClickBlock event) {
        event.setUseBlock(TriState.FALSE);
        event.setUseItem(TriState.FALSE);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer p) || p.isSpectator()) return;
        try {
            interact(p, event.getItemStack(), event.getPos());
        } catch (RuntimeException ex) {
            String key = ex.getMessage();
            if (key == null || !(key.startsWith(PREFIX) || key.startsWith("sablehorizon.engine."))) {
                SableHorizon.LOG.warn("Engine selection failed at {}", event.getPos(), ex);
                key = "sablehorizon.engine.failed";
            }
            p.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.RED), true);
        }
    }
    private static void interact(ServerPlayer p, ItemStack stack, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        var sub = NavigationAccess.subAt(level, pos);
        if (sub == null) throw error("ship");
        if (!p.getAbilities().mayBuild || !NavigationAccess.inReach(p, level, pos)) throw error("reach");
        var binding = NavigationData.get(level).bindings.get(sub.getUniqueId());
        if (binding != null && !binding.owner.equals(p.getUUID()) && !p.hasPermissions(2))
            throw new IllegalStateException("sablehorizon.engine.owner_only");

        // Examine loaded actors once, never iterate a potentially enormous box of blocks.
        var chunks = sub.getPlot().getLoadedChunks();
        if (chunks.size() > 512) throw error("limit");
        var actors = new ArrayList<BlockEntity>();
        BlockEntity cab = null;
        for (var holder : chunks) for (var be : holder.getChunk().getBlockEntities().values()) {
            if (actors.size() >= 4096) throw error("limit");
            if (be.isRemoved()) continue;
            actors.add(be);
            if (be instanceof CockpitControl) {
                if (cab != null) throw error("ship");
                cab = be;
            }
        }
        if (!(cab instanceof CockpitControl control)) throw error("ship");
        var engines = new LinkedHashMap<BlockPos, BlockEntity>();
        for (var be : actors) if (control.isEngine(be)) engines.put(be.getBlockPos(), be);
        if (engines.size() > 128) throw error("limit");
        var tag = preview(stack);
        var mode = mode(tag);
        var draft = current(p, tag);
        if (draft == null) {
            if (tag.hasUUID("Token")) throw error("stale");
            draft = new Draft(sub, cab, engines);
        } else draft.validate(sub, cab, engines);

        boolean atCab = pos.equals(cab.getBlockPos());
        boolean commit = atCab && !p.isShiftKeyDown();
        Component feedback;
        if (commit) {
            if (draft.corner != null) throw error("pending");
            if (draft.selected.isEmpty()) throw error("empty");
            var changes = new LinkedHashMap<BlockEntity, Boolean>();
            int enabled = 0;
            for (var entry : engines.entrySet()) {
                boolean selected = draft.selected.contains(entry.getKey());
                var engine = entry.getValue();
                boolean before = EngineControlState.enabled(engine);
                boolean after = selected ? mode != Mode.REMOVE : mode != Mode.ONLY && before;
                if (after) enabled++;
                if (before != after || (selected && after)) changes.put(engine, after);
            }
            if (!changes.isEmpty()) control.applyEngineGroup(changes);
            feedback = msg("done", mode.label(), draft.selected.size(), enabled, engines.size());
            draft = null;
        } else if (p.isShiftKeyDown()) {
            if (draft.corner == null && atCab) {
                draft.selected.addAll(engines.keySet());
                feedback = msg("status", mode.label(), draft.selected.size());
            } else if (draft.corner == null) {
                draft.corner = pos.immutable();
                feedback = msg("first", mode.label());
            } else {
                var box = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(draft.corner, pos);
                for (var target : engines.keySet()) if (box.isInside(target)) draft.selected.add(target);
                draft.corner = null;
                feedback = msg("status", mode.label(), draft.selected.size());
            }
        } else {
            var engine = control.engineAt(level, pos);
            if (engine == null || engines.get(engine.getBlockPos()) != engine) throw error("target");
            boolean added = draft.selected.add(engine.getBlockPos());
            if (!added) draft.selected.remove(engine.getBlockPos());
            feedback = msg(added ? "marked" : "unmarked", mode.label(), draft.selected.size(),
                    msg(EngineControlState.enabled(engine) ? "on" : "off"));
        }
        sync(p, stack, mode, draft);
        p.displayClientMessage(feedback, true);
        pulse(p, sub, pos, mode, commit);
    }

    private static void pulse(ServerPlayer p, ServerSubLevel sub, BlockPos pos, Mode mode, boolean commit) {
        var target = sub.logicalPose().transformPosition(new Vector3d(pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5));
        var level = p.serverLevel();
        var dust = mode.dust();
        var start = p.getEyePosition().add(p.getLookAngle().scale(.55)).add(0, -.25, 0);
        for (int i = 1; i <= 12; i++) {
            var point = new Vector3d(start.x, start.y, start.z).lerp(target, i / 12.0);
            level.sendParticles(dust, point.x, point.y, point.z, 1, .012, .012, .012, 0);
        }
        level.sendParticles(commit ? ParticleTypes.END_ROD : ParticleTypes.ELECTRIC_SPARK,
                target.x, target.y, target.z, commit ? 24 : 7, .38, .38, .38, .045);
        level.playSound(null, BlockPos.containing(target.x,target.y,target.z),
                commit ? SoundEvents.AMETHYST_BLOCK_CHIME : SoundEvents.COPPER_BULB_TURN_ON,
                SoundSource.PLAYERS, .7f, 1 + mode.ordinal() * .18f);
    }
}
