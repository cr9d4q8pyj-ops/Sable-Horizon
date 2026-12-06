package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vicoleagues.sablehorizon.control.*;
import com.vicoleagues.sablehorizon.navigation.NavigationNetwork;
import java.util.Arrays;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class PilotScreen extends AbstractContainerScreen<PilotMenu> {
    private int[] keys = PilotInput.defaults();
    private final Button[] bindings = new Button[8];
    private Button station;
    private int capturing = -1, selected;
    private boolean initialized;
    public PilotScreen(PilotMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 310;
        imageHeight = menu.config ? 232 : 206;
    }
    private net.minecraft.network.chat.MutableComponent label(String key) { return Component.translatable("sablehorizon.controller." + key); }
    private void send(int action, String text, int value) {
        PacketDistributor.sendToServer(new NavigationNetwork.Action(menu.containerId, action, text, value, 0));
    }
    @Override protected void init() {
        super.init();
        if (!initialized) {
            int[] initial = menu.display.getIntArray("Keys");
            if (initial.length == 8) keys = initial;
            selected = menu.display.getInt("Next");
            initialized = true;
        }
        if (menu.config) {
            for (int i = 0; i < 8; i++) {
                final int index = i;
                bindings[i] = addRenderableWidget(Button.builder(Component.empty(), button -> {
                    capturing = index;
                    updateBindings();
                }).bounds(leftPos + 12 + (i % 2) * 145, topPos + 40 + (i / 2) * 21, 141, 20).build());
            }
            addRenderableWidget(Button.builder(label("save_keys"), button -> {
                String text = Arrays.stream(keys).mapToObj(Integer::toString).collect(Collectors.joining(","));
                send(PilotMenu.SAVE_KEYS, text, 0);
            }).bounds(leftPos + 12, topPos + 127, 141, 20).build());
            addRenderableWidget(Button.builder(label("defaults"), button -> {
                keys = PilotInput.defaults(); capturing = -1; updateBindings();
            }).bounds(leftPos + 157, topPos + 127, 141, 20).build());
            addRenderableWidget(Button.builder(Component.literal("<"), button -> select(-1))
                    .bounds(leftPos + 12, topPos + 163, 22, 20).build());
            station = addRenderableWidget(Button.builder(Component.empty(), button -> select(1))
                    .bounds(leftPos + 38, topPos + 163, 234, 20).build());
            addRenderableWidget(Button.builder(Component.literal(">"), button -> select(1))
                    .bounds(leftPos + 276, topPos + 163, 22, 20).build());
            addRenderableWidget(Button.builder(label("resume"), button -> {
                capturing = -1;
                send(PilotMenu.RESUME, "", selected);
            }).bounds(leftPos + 12, topPos + 187, 286, 20).build());
            updateBindings();
            updateStation();
        } else {
            PilotControls.activate(menu, keys);
        }
    }
    private void select(int offset) {
        int count = menu.display.getList("Stops", Tag.TAG_COMPOUND).size();
        if (count > 0) selected = Math.floorMod(selected + offset, count);
        updateStation();
    }
    private void updateStation() {
        var rows = menu.display.getList("Stops", Tag.TAG_COMPOUND);
        if (rows.isEmpty()) station.setMessage(label("no_route"));
        else {
            selected = Math.clamp(selected, 0, rows.size() - 1);
            String name = (selected + 1) + ". " + rows.getCompound(selected).getString("Name");
            station.setMessage(Component.literal(font.plainSubstrByWidth(name, 220)));
            station.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(name)));
        }
    }
    private void updateBindings() {
        for (int i = 0; i < keys.length; i++) {
            Component key = capturing == i ? label("press_key") : InputConstants.Type.KEYSYM.getOrCreate(keys[i]).getDisplayName();
            bindings[i].setMessage(label(PilotInput.ACTIONS[i]).append("  ").append(key));
        }
    }
    @Override protected void containerTick() {
        super.containerTick();
        if (menu.config) { updateStation(); return; }
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (menu.config && capturing >= 0) {
            if (key != GLFW.GLFW_KEY_ESCAPE) {
                int[] next = keys.clone();
                next[capturing] = key;
                try { keys = PilotInput.validateKeys(next); }
                catch (IllegalArgumentException invalid) {
                    menu.display.putString("Error", "sablehorizon.controller.invalid_keys");
                    return true;
                }
            }
            capturing = -1;
            updateBindings();
            return true;
        }
        if (!menu.config) {
            if (key == GLFW.GLFW_KEY_ESCAPE) onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override protected void renderBg(GuiGraphics graphics, float partial, int x, int y) {
        if (!menu.config) return;
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xef15252c);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + 3, 0xffc39a4a);
    }
    @Override protected void renderLabels(GuiGraphics graphics, int x, int y) {}
    @Override public void render(GuiGraphics graphics, int x, int y, float partial) {
        if (!menu.config) return;
        super.render(graphics, x, y, partial);
        graphics.drawString(font, title, leftPos + 12, topPos + 12, 0xffe4c383, false);
        graphics.drawString(font, font.plainSubstrByWidth(menu.display.getString("Vehicle"), imageWidth - 24),
                leftPos + 12, topPos + 26, 0xffb6c5cc, false);
        if (menu.config) {
            graphics.drawString(font, label("start_from"), leftPos + 12, topPos + 151, 0xffe4c383, false);
        }
        String error = menu.display.getString("Error"), notice = menu.display.getString("Notice");
        if (!error.isEmpty() || !notice.isEmpty()) {
            var text = Component.translatable(error.isEmpty() ? notice : error).getString();
            graphics.drawString(font, font.plainSubstrByWidth(text, imageWidth - 24),
                    leftPos + 12, topPos + imageHeight - 15, error.isEmpty() ? 0xff8fdfb3 : 0xffff9b8a, false);
        }
    }
}
