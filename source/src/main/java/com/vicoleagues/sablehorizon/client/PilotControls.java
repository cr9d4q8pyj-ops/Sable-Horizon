package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.navigation.NavigationNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** In-world controls. A server-validated menu remains the bounded control lease, with no visible screen. */
@EventBusSubscriber(modid = SableHorizon.ID, value = Dist.CLIENT)
public final class PilotControls {
    private static PilotMenu active;
    private static int[] keys;
    private static int ticks, lastMask;
    private static boolean pending;

    static void activate(PilotMenu menu, int[] bindings) {
        active = menu;
        keys = bindings.clone();
        pending = true;
        ticks = 0;
        lastMask = -1;
    }
    private static void stop() {
        var minecraft = Minecraft.getInstance();
        var menu = active;
        active = null;
        pending = false;
        restoreMappings();
        if (minecraft.player != null && minecraft.player.containerMenu == menu) {
            var nextScreen = minecraft.screen;
            minecraft.player.closeContainer();
            if (nextScreen != null && !(nextScreen instanceof PilotScreen)) minecraft.setScreen(nextScreen);
        }
    }
    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        if (active == null) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.player.containerMenu != active) {
            restoreMappings();
            active = null; pending = false; return;
        }
        if (pending) {
            if (minecraft.screen instanceof PilotScreen) minecraft.setScreen(null);
            pending = false;
        }
        if (!minecraft.isWindowActive() || minecraft.screen != null
                || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_ESCAPE)) {
            stop();
            return;
        }
        int mask = 0;
        long window = minecraft.getWindow().getWindow();
        for (int i = 0; i < keys.length; i++)
            if (InputConstants.isKeyDown(window, keys[i])) mask |= 1 << i;
        releaseMappings();
        ticks++;
        if (mask != lastMask || ticks % 4 == 0) {
            PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId, PilotMenu.INPUT, "", mask, 0));
            lastMask = mask;
        }
        if (ticks == 1 || ticks % 20 == 0) {
            String error = active.display.getString("Error");
            minecraft.player.displayClientMessage(Component.translatable(error.isEmpty()
                    ? "sablehorizon.controller.free_view_hint" : error), true);
        }
    }
    private static void releaseMappings() {
        var minecraft = Minecraft.getInstance();
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            for (int key : keys) {
                if (mapping.matches(key, 0)) {
                    mapping.setDown(false);
                    while (mapping.consumeClick()) { /* Consume the vanilla action for a pilot key. */ }
                    break;
                }
            }
        }
    }
    private static void restoreMappings() {
        if (keys == null) return;
        var minecraft = Minecraft.getInstance();
        long window = minecraft.getWindow().getWindow();
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            for (int key : keys) {
                if (mapping.matches(key, 0)) {
                    mapping.setDown(minecraft.player != null && InputConstants.isKeyDown(window, key));
                    break;
                }
            }
        }
    }
    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (active != null && !pending) releaseMappings();
    }
    @SubscribeEvent
    public static void movement(MovementInputUpdateEvent event) {
        if (active == null) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
    }
    @SubscribeEvent
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (active == null || pending) return;
        var player = Minecraft.getInstance().player;
        // Sneak-right-click can open configuration directly on the controller.
        if (event.isUseItem() && player != null && player.isShiftKeyDown()) return;
        if (event.isUseItem()) stop();
        event.setCanceled(true);
        event.setSwingHand(false);
    }
    private PilotControls() {}
}
