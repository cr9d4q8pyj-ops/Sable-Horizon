package com.vicoleagues.sablehorizon.control;

import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

public final class PilotMenu extends AbstractContainerMenu {
    public static final int INPUT = 20, SAVE_KEYS = 21, RESUME = 22;
    private final Player viewer;
    private final net.minecraft.world.level.Level openedLevel;
    public final BlockPos pos;
    public final boolean config;
    private final UUID session = UUID.randomUUID();
    private final UUID vehicle;
    private final BlockPos cabPos;
    private final PilotBlockEntity controller;
    private CockpitControl activeCab;
    private boolean engaged;
    private long lastInput = Long.MIN_VALUE, lastAction = Long.MIN_VALUE, lastSnapshot = Long.MIN_VALUE;
    private String error = "", notice = "";
    public boolean controls(UUID id){return id.equals(vehicle);}
    public CompoundTag display = new CompoundTag();

    public PilotMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, buffer.readBlockPos(), buffer.readBoolean(), null, null, null);
        var initial = buffer.readNbt(NbtAccounter.create(65536));
        if (initial instanceof CompoundTag tag) display = tag;
    }
    private PilotMenu(int id, Inventory inventory, BlockPos pos, boolean config,
                      UUID vehicle, BlockPos cab, PilotBlockEntity controller) {
        super(NavigationMenus.PILOT.get(), id);
        this.viewer = inventory.player;
        this.openedLevel = viewer.level();
        this.pos = pos.immutable();
        this.config = config;
        this.vehicle = vehicle;
        this.cabPos = cab;
        this.controller = controller;
    }
    private record Connection(ServerSubLevel sub, BlockPos cab, CockpitControl control, PilotBlockEntity block) {}
    private static Connection connect(ServerPlayer player, BlockPos pos) {
        if (!NavigationAccess.inReach(player, player.serverLevel(), pos) || !player.getAbilities().mayBuild)
            throw new IllegalStateException("sablehorizon.controller.out_of_reach");
        if (!(NavigationAccess.entity(player.serverLevel(), pos) instanceof PilotBlockEntity block))
            throw new IllegalStateException("sablehorizon.controller.removed");
        var sub = NavigationAccess.subAt(player.serverLevel(), pos);
        if (sub == null) throw new IllegalStateException("sablehorizon.controller.assemble");
        var cab = NavigationService.cockpit(sub);
        if (cab == null || NavigationAccess.subAt(player.serverLevel(), cab.getBlockPos()) != sub
                || pos.distManhattan(cab.getBlockPos()) != 1)
            throw new IllegalStateException("sablehorizon.controller.adjacent");
        var control = (CockpitControl) cab;
        if (!control.supportsNavigation()) throw new IllegalStateException("sablehorizon.controller.unavailable");
        var binding = NavigationData.get(player.serverLevel()).bindings.get(sub.getUniqueId());
        if (binding != null && !binding.owner.equals(player.getUUID()) && !player.hasPermissions(2))
            throw new IllegalStateException("sablehorizon.controller.owner");
        return new Connection(sub, cab.getBlockPos().immutable(), control, block);
    }
    public static void open(ServerPlayer player, BlockPos pos, boolean config) {
        try {
            var link = connect(player, pos);
            if (!config && player.containerMenu instanceof PilotMenu current && !current.config && current.pos.equals(pos)) {
                player.closeContainer();
                return;
            }
            player.openMenu(new SimpleMenuProvider((id, inventory, who) ->
                    new PilotMenu(id, inventory, pos, config, link.sub.getUniqueId(), link.cab, link.block),
                    Component.translatable("block.sablehorizon.vehicle_controller")), buffer -> {
                buffer.writeBlockPos(pos);
                buffer.writeBoolean(config);
                buffer.writeNbt(snapshot(player, link));
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            player.displayClientMessage(Component.translatable(failure.getMessage()), true);
        }
    }
    @Override public boolean stillValid(Player player) {
        if (!(player instanceof ServerPlayer server)) return true;
        if (player != viewer || player.level() != openedLevel || !player.isAlive()) return false;
        try {
            var link = connect(server, pos);
            return link.sub.getUniqueId().equals(vehicle) && link.cab.equals(cabPos) && link.block == controller;
        } catch (IllegalArgumentException | IllegalStateException invalid) { return false; }
    }
    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    @Override public void removed(Player player) {
        if (activeCab != null) activeCab.stopPilot(session);
        super.removed(player);
    }
    public void action(ServerPlayer player, int action, String text, int value, int row) {
        if (player != viewer || !stillValid(player)) return;
        long now = player.level().getGameTime();
        if (lastAction == now) return;
        lastAction = now;
        try {
            error = ""; notice = "";
            var link = connect(player, pos);
            if (action == INPUT && !config) {
                PilotInput.validateMask(value);
                if (value == 0 && !engaged) return;
                if (lastInput != Long.MIN_VALUE && now - lastInput > 10 && engaged) {
                    if (activeCab != null) activeCab.stopPilot(session);
                    engaged = false;
                    if (value == 0) return;
                }
                if (!link.control.canPilot(session)) throw new IllegalStateException("sablehorizon.controller.occupied");
                var currentBinding = NavigationData.get(player.serverLevel()).bindings.get(vehicle);
                if (currentBinding != null && !currentBinding.paused)
                    NavigationService.pause(player.serverLevel(), vehicle, true);
                var markers = HeadingGuidance.scan(link.sub);
                if (markers.conflict()) throw new IllegalStateException("sablehorizon.controller.direction_conflict");
                Direction forward = markers.forward() == null
                        ? NavigationAccess.entity(player.serverLevel(), link.cab).getBlockState().getValue(CockpitBlock.FACING) : markers.forward();
                var binding = NavigationData.get(player.serverLevel()).bindings.get(vehicle);
                if (binding != null) {
                    link.control.configureNavigation(binding.route.maxSpeed(), binding.route.maxAcceleration());
                    link.control.configureNavigationPid(link.control.tuning().effective(binding.route.pid()));
                }
                link.control.pilot(session, value, forward);
                activeCab = link.control;
                engaged = true;
                lastInput = now;
            } else if (action == SAVE_KEYS && config) {
                String[] values = text.split(",", -1);
                if (values.length != 8) throw new IllegalArgumentException("sablehorizon.controller.invalid_keys");
                int[] keys = Arrays.stream(values).mapToInt(Integer::parseInt).toArray();
                link.block.keys(keys);
                notice = "sablehorizon.controller.saved";
            } else if (action == RESUME && config) {
                if (!link.control.canPilot(session)) throw new IllegalStateException("sablehorizon.controller.occupied");
                NavigationService.resumeFrom(player.serverLevel(), vehicle, value);
                player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.8f, 1.4f);
                notice = "sablehorizon.controller.resumed";
            } else throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        } catch (IllegalArgumentException | IllegalStateException failure) {
            if (activeCab != null) activeCab.stopPilot(session);
            engaged = false;
            error = failure.getMessage() == null ? "sablehorizon.controller.failed" : failure.getMessage();
        }
        refresh(player);
    }
    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (!(viewer instanceof ServerPlayer player)) return;
        if (!stillValid(player)) {
            if (activeCab != null) activeCab.stopPilot(session);
            return;
        }
        long now = player.level().getGameTime();
        if (engaged && now - lastInput > 10) {
            if (activeCab != null) activeCab.stopPilot(session);
            engaged = false;
        }
        if (lastSnapshot == Long.MIN_VALUE || now - lastSnapshot >= 10) refresh(player);
    }
    private void refresh(ServerPlayer player) {
        try {
            var next = snapshot(player, connect(player, pos));
            next.putString("Error", error);
            next.putString("Notice", notice);
            next.putBoolean("Engaged", engaged);
            if (!next.equals(display)) {
                display = next;
                PacketDistributor.sendToPlayer(player, new NavigationNetwork.Snapshot(containerId, next));
            }
            lastSnapshot = player.level().getGameTime();
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            if (activeCab != null) activeCab.stopPilot(session);
        }
    }
    private static CompoundTag snapshot(ServerPlayer player, Connection link) {
        var out = new CompoundTag();
        out.putIntArray("Keys", link.block.keys());
        out.putString("Vehicle", NavigationService.vehicleName(link.sub));
        var data = NavigationData.get(player.serverLevel());
        var binding = data.bindings.get(link.sub.getUniqueId());
        var rows = new ListTag();
        if (binding != null) {
            out.putInt("Next", binding.next);
            out.putBoolean("Paused", binding.paused);
            out.putString("State", binding.status);
            for (var stop : binding.route.stops()) {
                var row = new CompoundTag();
                var station = data.stations.get(stop.station());
                row.putString("Name", station == null ? "?" : station.name());
                rows.add(row);
            }
        }
        out.put("Stops", rows);
        return out;
    }
}
