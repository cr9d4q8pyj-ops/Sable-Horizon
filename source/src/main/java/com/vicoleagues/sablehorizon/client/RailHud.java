package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** Compact cab instruments above the hotbar. Use the driver's bindings, also in other locales. */
final class RailHud {
    private RailHud() {}
    private static String label(String name,Object... args) {
        return Component.translatable("sablehorizon.rail."+name,args).getString();
    }
    static String service(CompoundTag d){
        var stops=d.getList("RailStops",net.minecraft.nbt.Tag.TAG_COMPOUND);
        if(stops.isEmpty())return "";
        var stop=stops.getCompound(d.getInt("RailNext"));
        String mode=label(d.getBoolean("RailRecording")?"teach":d.getBoolean("RailAuto")?"auto":"manual");
        String distance=d.getBoolean("RailArrived")?label("dwell",d.getInt("RailDwell")/20,stop.getInt("Wait")):
                d.contains("RailDistance")?String.format(Locale.ROOT,"%+.2f m",d.getDouble("RailDistance")):"—";
        return mode+"  ·  "+stop.getString("Name")+"  "+label("to_"+stop.getString("Entry"))+"  "+distance;
    }
    static String track(CompoundTag d){
        String limit=d.contains("RailSignal") && d.getInt("RailSignal")>=0
                ?label("aspect"+d.getInt("RailSignal"),d.getInt("RailSignalDistance")):label("no_signal");
        return limit+"    "+label("brake_at",String.format(Locale.ROOT,"%.2f",d.getDouble("RailLead")))
                +(d.getBoolean("RailAuto")?"    "+d.getInt("RailCommand")+" RPM":"");
    }
    static int riskColor(CompoundTag d){
        return d.getInt("RailRisk")>=2?0xffff7663:d.getInt("RailRisk")==1?0xffffc264:0xff90e4cd;
    }
    private static String decimal(double n){return String.format(Locale.ROOT,"%.1f",n);}
    static String limits(CompoundTag d){
        String base=label("speed_cap",decimal(d.getDouble("RailTarget")),d.getInt("RailCommand"));
        if(d.contains("RailLimiter"))base=label("bound_"+d.getString("RailLimiter"))+" · "+base;
        if(!d.contains("RailCritical"))return base+"   ·   "+(d.getBoolean("RailUnlimited")?label("unlimited"):label("cruise_value",decimal(d.getDouble("RailCruise"))));
        return (d.getInt("RailRisk")>=2?label("risk")+"  ":"")
                +label(d.getBoolean("RailCrest")?"crest":"bend",(int)Math.ceil(d.getDouble("RailCurveAt")),
                        decimal(d.getDouble("RailAdvised")),decimal(d.getDouble("RailCritical")))+"   ·   "+base;
    }
    static String warning(CompoundTag d){
        for(String k:new String[]{"RailIssue","RailSignalIssue","RailReason"})
            if(!d.getString(k).isEmpty())return Component.translatable(d.getString(k)).getString();
        return d.getBoolean("RailRecording")?label("recording"):label("protection");
    }
    private static Component key(int code) {
        return InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName();
    }
    static void draw(GuiGraphics g, CompoundTag d, int[] keys) {
        var font = Minecraft.getInstance().font;
        int notch = Math.clamp(d.getInt("RailNotch"), -3, 3);
        double speed = d.getDouble("RailSpeed");
        String issue = d.getBoolean("RailBusy") ? "sablehorizon.rail.busy" : d.getString("RailIssue");
        if (issue.isEmpty()) issue = d.getString("Error");
        var gear = Component.translatable("sablehorizon.rail.notch" + (notch + 3));
        var readout = Component.translatable("sablehorizon.rail.hud", String.format(Locale.ROOT,"%.2f", speed),
                d.getInt("RailSelected"), d.getInt("RailBogeys"), d.getInt("RailAxles"), d.getInt("RailBogeys")*2);
        var hint = issue.isEmpty() ? Component.translatable("sablehorizon.rail.hudkeys",
                key(keys[0]), key(keys[1]), key(keys[4]), key(keys[5]), key(keys[2]), key(keys[3])) : Component.translatable(issue);
        int badge = Math.max(36, font.width(gear) + 12);
        int w = Math.min(g.guiWidth()-14, Math.max(222, Math.max(font.width(readout)+badge+22, font.width(hint)+18)));
        int x = (g.guiWidth()-w)/2, y = g.guiHeight()-97;
        int accent = notch > 0 ? 0xff7ce3c8 : notch < 0 ? 0xffffc482 : 0xffe8ce9a;
        if(d.contains("RailProfile")){
            g.fill(x,y-58,x+w,y-45,0xe016252a);
            g.drawString(font,font.plainSubstrByWidth(limits(d),w-10),x+5,y-55,riskColor(d),false);
        }
        if(d.contains("RailRevision") || d.contains("RailSignal") && d.getInt("RailSignal")>=0) {
            boolean red=d.getInt("RailSignal")==0 && d.contains("RailSignal");
            g.fill(x,y-44,x+w,y-18,0xe016252a);
            g.drawString(font,font.plainSubstrByWidth(d.contains("RailRevision")?service(d):warning(d),w-10),x+5,y-41,0xfff6ddab,false);
            g.drawString(font,font.plainSubstrByWidth(track(d),w-10),x+5,y-30,red?0xffff9680:0xff90e4cd,false);
        }
        if (issue.isEmpty() && (d.getBoolean("RailCrossing") || d.getInt("RailTurn") != 0
                || d.contains("RailFork") && d.getInt("RailFork") >= 0)) {
            boolean lock = d.getBoolean("RailCrossing") && d.getInt("RailFork") < 0;
            int turn = lock ? d.getInt("RailLockedSide") : d.getInt("RailTurn");
            int distance = d.getInt("RailFork");
            var label = Component.translatable("sablehorizon.rail." + (turn < 0 ? "left" : turn > 0 ? "right" : "straight"));
            var banner = Component.translatable("sablehorizon.rail." + (lock ? "crossing" : distance < 0
                    ? "armed" : d.getBoolean("RailSwitch") ? "roadside" : "approach"), label, distance);
            int half = Math.min(w/2, font.width(banner)/2 + 10);
            g.fill(x+w/2-half,y-16,x+w/2+half,y-2,0xe016252a);
            g.drawCenteredString(font, font.plainSubstrByWidth(banner.getString(),2*half-6),x+w/2,y-13,0xffffd591);
        }
        g.fill(x-1,y-1,x+w+1,y+38,0xb90b1013);
        g.fill(x,y,x+w,y+37,0xe016252a);
        g.fill(x,y,x+w,y+1,0xffa37b45);
        g.fill(x+4,y+4,x+badge+4,y+16,accent);
        g.drawString(font,gear,x+4+(badge-font.width(gear))/2,y+6,0xff152329,false);
        g.drawString(font,font.plainSubstrByWidth(readout.getString(),w-badge-15),x+badge+10,y+6,0xfff6f0dd,false);
        int length=w-10;
        g.fill(x+5,y+19,x+w-5,y+22,0xff435458);
        g.fill(x+5,y+19,x+5+(int)(length*Math.clamp(speed/Math.max(1,d.getDouble("RailCruise")),0,1)),y+22,accent);
        for(int i=1;i<16;i++)g.fill(x+5+length*i/16,y+19,x+6+length*i/16,y+22,0xff17262b);
        g.drawCenteredString(font,font.plainSubstrByWidth(hint.getString(),w-10),x+w/2,y+25,
                issue.isEmpty()?0xffd1dfde:0xffffc482);
    }
}
