package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.control.PilotInput;
import com.vicoleagues.sablehorizon.navigation.NavigationNetwork;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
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
    private static int ticks, lastMask, powerLimit, sentLimit;
    private static double wheel;
    private static FlightShortcuts shortcuts;
    private record Binding(KeyMapping mapping,int code){}
    private static Binding[] captured;
    private static final FlightHud hud=new FlightHud();
    private static boolean pending, levelView;

    static void activate(PilotMenu menu, int[] bindings) {
        active = menu;
        keys = bindings.clone();
        shortcuts = TransportMode.load(menu.display)==TransportMode.AIRPLANE ? new FlightShortcuts(keys) : null;
        captureMappings();
        pending = true;
        levelView = true;
        ticks = 0;
        lastMask = -1;
        powerLimit=100;
        sentLimit=0;
        wheel=0;
        hud.reset();
    }
    /** Called before the vanilla keyboard handler opens the pause menu and pauses audio. */
    public static boolean exitWithEscape(Minecraft minecraft) {
        if (active == null || active.config || minecraft.player == null || minecraft.level == null
                || minecraft.player.containerMenu != active) return false;
        if (minecraft.screen != null && !(minecraft.screen instanceof PilotScreen screen
                && screen.getMenu() == active)) return false;
        stop();
        return true;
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
        if (!minecraft.isWindowActive() || minecraft.screen != null) {
            stop();
            return;
        }
        int mask = 0;
        long window = minecraft.getWindow().getWindow();
        boolean airplane = TransportMode.load(active.display) == TransportMode.AIRPLANE;
        // The seat tracking packet may arrive a few ticks after the controller opens.
        if (levelView && (airplane || TransportMode.load(active.display)==TransportMode.RAIL) && (minecraft.player.isPassenger() || ticks>=8)) {
            levelView=false;
            if (minecraft.player.isPassenger() && minecraft.player.getXRot()>28) {
                minecraft.player.setXRot(4);
                minecraft.player.xRotO=4;
            }
        }
        for (int i = 0; i < keys.length; i++)
            if (InputConstants.isKeyDown(window, keys[i])) mask |= 1 << i;
        if(airplane && shortcuts!=null && !InputConstants.isKeyDown(window,GLFW.GLFW_KEY_F3)
                && InputConstants.isKeyDown(window,shortcuts.code(FlightShortcuts.REVERSE)))mask|=PilotInput.REVERSE;
        releaseMappings();
        ticks++;
        if (mask != lastMask || airplane && sentLimit!=powerLimit || ticks % 4 == 0) {
            PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId, PilotMenu.INPUT, "", mask, airplane?powerLimit:0));
            sentLimit=powerLimit;
            lastMask = mask;
        }
        if(airplane){
            if(shortcuts!=null){
                int down=0;
                for(int i=0;i<shortcuts.count();i++)
                    if(InputConstants.isKeyDown(window, shortcuts.code(i)))down|=1<<i;
                int fire=shortcuts.poll(down,InputConstants.isKeyDown(window, GLFW.GLFW_KEY_F3));
                if(fire!=0)flightCommands(fire,mask);
            }
            return;
        }
        if (TransportMode.load(active.display)==TransportMode.RAIL) return;
        if (ticks == 1 || ticks % 20 == 0) {
            String error = active.display.getString("Error");
            Component hint;
            if (!error.isEmpty()) hint = Component.translatable(error);
            else hint = Component.translatable("sablehorizon.controller.free_view_hint");
            minecraft.player.displayClientMessage(hint, true);
        }
    }
    private static void flightCommands(int fire,int mask){
        int mode=active.display.getInt("FlightMode");
        boolean manual=FlightShortcuts.pressed(fire,FlightShortcuts.MANUAL);
        if(manual || FlightShortcuts.pressed(fire,FlightShortcuts.MODE)){
            int next=manual?0:(mode+1)%3;
            // A simultaneous brake/cut must not initiate cruise.
            if(next==2 && (mask&2)!=0)return;
            PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId,PilotMenu.FLIGHT_MODE,"",next,0));
            return;
        }
        if(mask==0 && active.display.getBoolean("Airline") && active.display.getBoolean("Paused")
                && FlightShortcuts.pressed(fire,FlightShortcuts.RESUME)){
            PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId,PilotMenu.REJOIN,"",0,0));
            return;
        }
        if(mode!=2 || (mask&2)!=0)return;
        boolean maximum=FlightShortcuts.pressed(fire,FlightShortcuts.MAX);
        if(maximum)PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId,
                PilotMenu.ADJUST,"",3,active.display.getBoolean("CruiseMax")?-1:1));
        for(int axis=maximum?1:0;axis<3;axis++){
            int dir=FlightShortcuts.direction(fire,FlightShortcuts.SPEED+2*axis);
            if(dir!=0)PacketDistributor.sendToServer(new NavigationNetwork.Action(active.containerId,PilotMenu.ADJUST,"",axis,dir));
        }
    }
    private static boolean flying(){
        return active!=null && !pending && TransportMode.AIRPLANE.id.equals(active.display.getString(TransportMode.KEY));
    }
    @SubscribeEvent public static void scroll(InputEvent.MouseScrollingEvent event){
        if(!flying() || event.getScrollDeltaY()==0)return;
        // Preserve Sable camera zoom in the two vehicle views with Alt / Option.
        if (net.minecraft.client.gui.screens.Screen.hasAltDown()) {
            var camera=Minecraft.getInstance().options.getCameraType();
            // Keep older Sable versions without these extended enum members loadable.
            if (camera.name().startsWith("SUB_LEVEL_VIEW")) return;
        }
        wheel+=event.getScrollDeltaY();
        int steps=(int)wheel;
        wheel-=steps;
        powerLimit=Math.clamp(powerLimit+Math.clamp(steps,-20,20)*5,5,100);
        event.setCanceled(true);
    }
    @SubscribeEvent public static void instruments(RenderGuiEvent.Post event){
        if(active==null || pending || Minecraft.getInstance().options.hideGui)return;
        if(TransportMode.load(active.display)==TransportMode.RAIL) {
            RailHud.draw(event.getGuiGraphics(),active.display,keys);
            return;
        }
        if(!flying())return;
        if(shortcuts!=null)hud.draw(event.getGuiGraphics(),active.display,keys,shortcuts,powerLimit,lastMask);
    }
    // Bindings cannot be changed with an active lease. Find conflicts once
    // instead of scanning the entire modpack's keyboard mappings every tick.
    private static void captureMappings(){
        var list=new ArrayList<Binding>();
        for(var mapping:Minecraft.getInstance().options.keyMappings){
            if(shortcuts!=null && shortcuts.matches(mapping)){
                list.add(new Binding(mapping,-1));
                continue;
            }
            for(int key:keys)if(mapping.matches(key,0)){
                list.add(new Binding(mapping,key));
                break;
            }
        }
        captured=list.toArray(Binding[]::new);
    }
    private static void releaseMappings() {
        if(captured==null)return;
        for(var binding:captured){
            var mapping=binding.mapping();
            mapping.setDown(false);
            while(mapping.consumeClick()){ /* Consume the vanilla action for a pilot key. */ }
        }
    }
    private static void restoreMappings() {
        if(captured==null)return;
        var minecraft=Minecraft.getInstance();
        long window=minecraft.getWindow().getWindow();
        for(var binding:captured)binding.mapping().setDown(binding.code()>=0 && minecraft.player!=null
                && InputConstants.isKeyDown(window,binding.code()));
        captured=null;
        shortcuts=null;
    }
    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if(active==null || pending)return;
        if(shortcuts!=null && event.getAction()==GLFW.GLFW_PRESS && Minecraft.getInstance().screen==null
                && !InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(),GLFW.GLFW_KEY_F3))
            shortcuts.tap(event.getKey());
        releaseMappings();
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
