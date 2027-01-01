package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Arrays;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

/** Local shortcuts share no keys with the controller's eight saved flight axes. */
final class FlightShortcuts {
    static final int MODE=0, MANUAL=1, SPEED=2, ALTITUDE=4, HEADING=6, RESUME=8, REVERSE=9, MAX=10;
    private static final int[] DEFAULTS={GLFW.GLFW_KEY_G,GLFW.GLFW_KEY_HOME,
            GLFW.GLFW_KEY_PAGE_UP,GLFW.GLFW_KEY_PAGE_DOWN,GLFW.GLFW_KEY_UP,GLFW.GLFW_KEY_DOWN,
            GLFW.GLFW_KEY_RIGHT,GLFW.GLFW_KEY_LEFT,GLFW.GLFW_KEY_END,GLFW.GLFW_KEY_R,GLFW.GLFW_KEY_V};
    // Never replace a player's saved binding. Eight axes can conflict with at
    // most eight of these shortcuts and spare keys combined.
    private static final int[] SPARES={GLFW.GLFW_KEY_J,GLFW.GLFW_KEY_K,GLFW.GLFW_KEY_U,GLFW.GLFW_KEY_I,
            GLFW.GLFW_KEY_H,GLFW.GLFW_KEY_Y,GLFW.GLFW_KEY_N,GLFW.GLFW_KEY_M};
    private final int[] codes=DEFAULTS.clone(), held=new int[DEFAULTS.length];
    private final String[] labels=new String[DEFAULTS.length];
    private int taps;

    FlightShortcuts(int[] axes){
        int spare=0;
        for(int i=0;i<codes.length;i++){
            while(used(axes,codes[i]))codes[i]=SPARES[spare++];
            labels[i]=name(codes[i]);
        }
    }
    private static boolean used(int[] axes,int code){
        for(int axis:axes)if(code==axis)return true;
        return false;
    }
    private static String name(int code){
        return switch(code){
            case GLFW.GLFW_KEY_PAGE_UP -> "PgUp";
            case GLFW.GLFW_KEY_PAGE_DOWN -> "PgDn";
            case GLFW.GLFW_KEY_UP -> "↑";
            case GLFW.GLFW_KEY_DOWN -> "↓";
            case GLFW.GLFW_KEY_LEFT -> "←";
            case GLFW.GLFW_KEY_RIGHT -> "→";
            default -> InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName().getString();
        };
    }
    int count(){return codes.length;}
    int code(int i){return codes[i];}
    String label(int action){return labels[action];}
    String pair(int action){
        if(codes[action]==DEFAULTS[action] && codes[action+1]==DEFAULTS[action+1]){
            if(action==HEADING)return "←→";
            if(action==ALTITUDE)return "↑↓";
            if(action==SPEED)return "PgUp/Dn";
        }
        return labels[action]+"/"+labels[action+1];
    }
    boolean matches(KeyMapping mapping){
        for(int code:codes)if(mapping.matches(code,0))return true;
        return false;
    }
    // Preserve press/release pairs that occur entirely between client ticks.
    void tap(int key){
        for(int i=0;i<codes.length;i++)if(codes[i]==key)taps|=1<<i;
    }
    int poll(int down,boolean block){
        if(block){
            taps=0;
            Arrays.fill(held,-1);
            return 0;
        }
        int fire=taps;
        taps=0;
        for(int i=0;i<codes.length;i++){
            int bit=1<<i;
            if((down&bit)==0)held[i]=0;
            else if(held[i]>=0){
                int time=held[i]++;
                if(time==0 || i>=SPEED && i<RESUME && time>=8 && (time-8)%3==0)fire|=bit;
            }
        }
        return fire;
    }
    static boolean pressed(int fire,int action){return (fire&(1<<action))!=0;}
    static int direction(int fire,int axis){
        return (pressed(fire,axis)?1:0)-(pressed(fire,axis+1)?1:0);
    }
}
