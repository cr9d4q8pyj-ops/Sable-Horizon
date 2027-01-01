package com.vicoleagues.sablehorizon.mixin;

import com.vicoleagues.sablehorizon.client.PilotControls;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's InputEvent.Key runs after vanilla has handled Escape. */
@Mixin(KeyboardHandler.class)
public abstract class PilotEscapeMixin {
    @Unique private boolean horizon$pilotEscape;

    @Inject(method = "keyPress(JIIII)V", at = @At("HEAD"), cancellable = true)
    private void horizon$exitPilot(long window, int key, int scan, int action, int modifiers, CallbackInfo ci) {
        if (key != GLFW.GLFW_KEY_ESCAPE) return;
        var minecraft = Minecraft.getInstance();
        if (window != minecraft.getWindow().getWindow()) return;
        // A repeat arrives after the menu has already closed. A new press always starts
        // fresh, even if focus changed and the preceding release never reached GLFW.
        if (action == GLFW.GLFW_PRESS) horizon$pilotEscape = PilotControls.exitWithEscape(minecraft);
        if (horizon$pilotEscape) ci.cancel();
        if (action == GLFW.GLFW_RELEASE) horizon$pilotEscape = false;
    }
}
