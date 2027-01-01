package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.control.PilotInput;
import com.vicoleagues.sablehorizon.aero.AirplaneDrive;
import java.util.StringJoiner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** Flight instruments use the same snapshot as the controller, with no world lookups or extra packets. */
final class FlightHud {
    private static final int BRASS=0xfff2c275, WHITE=0xfffffbec, GREEN=0xff76e4cd, RED=0xffff937c;
    private static final int BG=0xe815282f, DIM=0xffadc7ca, DARK=0xee091d25, RAIL=0xff47646c, BLUE=0xff8ddaff;
    private static final String[] PARTS={"airfoil","aileron","elevator","rudder","landing_gear","shaft_thruster"};
    private static final String[] BEARINGS={"N","NE","E","SE","S","SW","W","NW"};
    private final String[] labels=new String[4], values=new String[4], small=new String[4];
    private CompoundTag previous;
    private int lastPower,lastMask,statusColor,modeColor,alphaColor,powerColor;
    private String status,mode,instructions,damage,height,pitchText;
    private int bank,pitch,angle,heading;
    private double leftFraction,rightFraction;
    private boolean backing;
    private double reverseSpeed;
    void reset(){previous=null;}
    private static String tr(String key,Object... args){
        return Component.translatable("sablehorizon.flight."+key,args).getString();
    }
    private static String key(int k){return InputConstants.Type.KEYSYM.getOrCreate(k).getDisplayName().getString();}
    private static String decimal(int tenths){
        return (tenths<0?"-":"")+(Math.abs(tenths)/10)+"."+Math.abs(tenths%10);
    }
    private static String signed(int tenths){return (tenths>0?"+":"")+decimal(tenths);}
    private static String degrees(int bearing){return (bearing<10?"00":bearing<100?"0":"")+bearing+"°";}
    private static String damageReport(int mask){
        if(mask==0)return "";
        var parts=new StringJoiner(" / ");
        for(int i=0;i<PARTS.length;i++)
            if((mask&(1<<i))!=0)parts.add(Component.translatable("block.sablehorizon."+PARTS[i]).getString());
        return tr("damage",parts.toString());
    }
    // Rebuild instrument text on telemetry updates and local key/wheel changes only.
    private void read(CompoundTag d,int[] keys,FlightShortcuts shortcuts,int power,int mask){
        previous=d;lastPower=power;lastMask=mask;
        int air=d.getInt("Airspeed"),rotate=d.getInt("Rotate");
        bank=d.getInt("Bank");pitch=d.getInt("Pitch");
        angle=d.getInt("Angle");heading=d.getInt("Heading");
        boolean ground=d.getInt("Contact")>0;
        labels[0]=tr("speed");labels[1]=tr("height");labels[2]=tr("heading");labels[3]=tr("power");
        values[0]=decimal(air)+" m/s";
        values[1]=d.contains("Clearance")?decimal(d.getInt("Clearance"))+" m":"—";
        values[2]=degrees(heading)+" "+BEARINGS[((heading+22)/45)&7];
        values[3]=d.getInt("Power")+" / "+(d.getBoolean("Scheduled")?100:power)+"%";
        backing=ground && (d.getBoolean("Reverse") || d.getDouble("Longitudinal")<-.1);
        reverseSpeed=Math.clamp(-d.getDouble("Longitudinal")/AirplaneDrive.REVERSE_SPEED,0,1);
        small[0]=backing?tr("longitudinal",signed((int)Math.round(10*d.getDouble("Longitudinal")))):tr("aoa",signed(angle));
        small[1]=tr("vertical",signed(d.getInt("Climb")));
        small[2]=tr("bank",signed(bank));
        double left=d.getDouble("LeftThrust"),right=d.getDouble("RightThrust");
        small[3]=tr("thrust",Math.round(left),Math.round(right));
        double peak=Math.max(1,Math.max(left,right));
        leftFraction=Math.max(0,left)/peak;
        rightFraction=Math.max(0,right)/peak;
        height="Y "+decimal(d.getInt("WorldY"));
        pitchText=signed(pitch)+"°";
        alphaColor=d.getBoolean("Stalled")?RED:d.getBoolean("HighAlpha")?BRASS:GREEN;
        powerColor=d.getBoolean("LowPower") || d.getBoolean("NoThrust")?RED:BRASS;
        damage=damageReport(d.getInt("Damage"));

        int flightMode=d.getInt("FlightMode");
        String cycle=shortcuts.label(FlightShortcuts.MODE),manual=shortcuts.label(FlightShortcuts.MANUAL);
        mode=tr(flightMode==2?"cruise":flightMode==1?"assist":"hand");
        modeColor=flightMode==2?BLUE:flightMode==1?GREEN:BRASS;
        if(flightMode==2){
            instructions=tr("tracking",shortcuts.pair(FlightShortcuts.SPEED),
                    d.getBoolean("CruiseMax")?"MAX":decimal(d.getInt("TargetSpeed")),shortcuts.label(FlightShortcuts.MAX),
                    shortcuts.pair(FlightShortcuts.ALTITUDE),decimal(d.getInt("TargetY")),
                    shortcuts.pair(FlightShortcuts.HEADING),degrees(d.getInt("TargetHeading")),manual);
        }else instructions=flightMode==1?tr("assist_keys",cycle,manual):tr("hand_keys",cycle);

        boolean scheduled=d.getBoolean("Scheduled");
        if(ground && !scheduled && flightMode!=2)
            instructions=tr("reverse_key",shortcuts.label(FlightShortcuts.REVERSE))+"   "+instructions;
        if(scheduled){
            mode=tr("scheduled");
            modeColor=GREEN;
            instructions=tr("service",d.getString("Airfield"),d.getString("RunwayNumber"),d.getInt("Legs"),manual);
        }
        if(d.getBoolean("Airline") && d.getBoolean("Paused"))
            instructions=tr("rejoin",shortcuts.label(FlightShortcuts.RESUME))+"   "+instructions;
        String error=d.getString("Error");
        statusColor=RED;
        if(scheduled && d.getString("State").equals("PLANE_EMERGENCY"))
            status=AirlineText.state(d);
        else if(d.getBoolean("WingImbalance"))status=tr("wing_balance");
        else if(d.getBoolean("Stalled"))
            status=d.getBoolean("Protect")?tr("recover"):angle<0?tr("stall_negative",key(keys[5])):tr("stall",key(keys[4]));
        else if(d.getBoolean("HardSink"))status=tr("sink");
        else if(!error.isEmpty())status=Component.translatable(error).getString();
        else if(d.getBoolean("Protect"))status=tr("protect");
        else if(!scheduled && (mask&3)==0 && ((mask&PilotInput.REVERSE)!=0 || d.getBoolean("Reverse"))){
            if(!d.getBoolean("Reverse"))status=tr("reverse_lock");
            else if(d.getBoolean("NoThrust"))status=tr("no_reverse");
            else {status=tr("reverse",key(keys[1]));statusColor=BRASS;}
        }
        else if(d.getBoolean("NoThrust"))status=tr("no_engine");
        else if(d.getBoolean("LowPower"))status=tr("low_power");
        else if(d.getInt("WrongWay")>0)status=tr("wrong",d.getInt("WrongWay"));
        else if(rotate==0)status=tr("no_wing",key(keys[0]));
        else if(d.getBoolean("HighAlpha"))status=tr("high_alpha");
        else if(d.getBoolean("LowSpeed"))status=tr("low_speed",key(keys[0]));
        else if(ground && (mask&2)!=0){status=tr("brake");statusColor=BRASS;}
        else if(d.getInt("Elevators")==0||d.getInt("Ailerons")==0||d.getInt("Rudders")==0)
            status=tr("missing_surfaces");
        else if(scheduled){
            status=AirlineText.state(d);
            statusColor=d.getString("FlightReason").isEmpty()?GREEN:BRASS;
            if(d.contains("ScheduleSpeed") && d.contains("TargetSpeed") && d.getString("FlightReason").isEmpty())
                status+=" · "+tr("service_speed",d.getInt("ScheduleSpeed")<0?"MAX":decimal(d.getInt("ScheduleSpeed")),decimal(d.getInt("TargetSpeed")));
        }
        else if(ground){
            statusColor=GREEN;
            status=air>=rotate?tr("pull",key(keys[5])):tr("roll",key(keys[0]),decimal(rotate),key(keys[5]),key(keys[1]));
        }else{
            statusColor=GREEN;
            if(d.contains("Clearance") && d.getInt("Clearance")<35 && d.getInt("Climb")<-5)
                status=tr("flare",key(keys[5]),key(keys[1]));
            else if(flightMode==2)status=tr("cruise_keys",key(keys[0]),key(keys[1]));
            else status=tr("air",key(keys[2]),key(keys[3]),key(keys[6]),key(keys[7]));
        }
        if(d.getBoolean("Override")){
            mode=tr("override",mode);
            modeColor=BRASS;
        }
    }
    void draw(GuiGraphics g,CompoundTag data,int[] keys,FlightShortcuts shortcuts,int power,int mask){
        if(data!=previous || lastPower!=power || lastMask!=mask)read(data,keys,shortcuts,power,mask);
        Font f=Minecraft.getInstance().font;
        int cx=g.guiWidth()/2,w=Math.min(92,(g.guiWidth()-60)/4);
        int left=cx-23-2*w,right=cx+23+2*w,top=6;
        g.fill(left,top,right,top+46,BG);
        g.fill(left,top,right,top+1,modeColor);
        for(int i=0;i<4;i++){
            int x=left+w*i+(i>=2?46:0);
            if(i==1||i==3)g.fill(x,top+5,x+1,top+42,RAIL);
            int mid=x+w/2;
            line(g,f,labels[i],mid,top+4,w-5,DIM);
            line(g,f,values[i],mid,top+15,w-5,i==3?powerColor:WHITE);
            line(g,f,small[i],mid,top+26,w-5,i==0?alphaColor:GREEN);
            switch(i){
                case 0 -> alphaTape(g,mid,top+40,w/2-9);
                case 1 -> line(g,f,height,mid,top+36,w-4,DIM);
                case 2 -> compass(g,mid,top+40,w/2-7);
                case 3 -> engines(g,mid,top+40,w/2-9);
            }
        }
        horizon(g,f,cx,top);
        int badge=Math.min(82,Math.max(53,f.width(mode)+12));
        g.fill(left,top+46,right,top+61,DARK);
        g.fill(left,top+46,left+badge,top+61,modeColor);
        line(g,f,mode,left+badge/2,top+50,badge-5,0xff10262e);
        line(g,f,instructions,cx+badge/2,top+50,right-left-badge-7,WHITE);
        if(g.guiHeight()>=165 || statusColor==RED)
            banner(g,f,status,cx,top+63,right-cx,statusColor);
        if(!damage.isEmpty())banner(g,f,damage,cx,top+79,right-cx,RED);
    }
    private void alphaTape(GuiGraphics g,int x,int y,int half){
        if(backing){
            g.fill(x-half,y-1,x+half,y+1,RAIL);
            g.fill(x+half-(int)Math.round(2*half*reverseSpeed),y-1,x+half,y+1,BRASS);
            return;
        }
        int amber=half*5/6;
        g.fill(x-half,y-1,x+half,y+1,RED);
        g.fill(x-amber,y-1,x+amber,y+1,RAIL);
        g.fill(x,y-2,x+1,y+2,DIM);
        int marker=x+Math.clamp(angle,-150,150)*half/150;
        g.fill(marker-1,y-3,marker+1,y+3,WHITE);
    }
    private void compass(GuiGraphics g,int x,int y,int half){
        // Minor ticks every ten degrees, long ticks at cardinal bearings.
        for(int delta=-(heading%10)-30;delta<=40;delta+=10){
            int dx=delta*half/40;
            if(Math.abs(dx)>half)continue;
            int h=(heading+delta)%90==0?3:1;
            g.fill(x+dx,y-h,x+dx+1,y+h,DIM);
        }
        g.fill(x-1,y-3,x+1,y+3,BRASS);
    }
    private void engines(GuiGraphics g,int x,int y,int length){
        g.fill(x-length-2,y-1,x+length+2,y+1,RAIL);
        g.fill(x-2,y-1,x+2,y+1,DARK);
        if(leftFraction>0)g.fill(x-2-(int)Math.round(length*leftFraction),y-1,x-2,y+1,powerColor);
        if(rightFraction>0)g.fill(x+2,y-1,x+2+(int)Math.round(length*rightFraction),y+1,powerColor);
    }
    private void horizon(GuiGraphics g,Font f,int cx,int top){
        int cy=top+18;
        g.fill(cx-20,top+3,cx+20,top+34,DARK);
        int y=Math.clamp(pitch/23,-9,9);
        var poses=g.pose();
        poses.pushPose();
        poses.translate(cx,cy,0);
        poses.mulPose(Axis.ZP.rotationDegrees(-bank*.1f));
        g.fill(-12,y,12,y+1,GREEN);
        g.fill(-8,y+2,8,y+3,0xff487b78);
        poses.popPose();
        g.fill(cx-13,cy-1,cx-4,cy+1,BRASS);
        g.fill(cx+4,cy-1,cx+13,cy+1,BRASS);
        g.fill(cx-1,cy-1,cx+1,cy+2,WHITE);
        line(g,f,pitchText,cx,top+36,44,WHITE);
    }
    private static void banner(GuiGraphics g,Font f,String text,int x,int y,int limit,int color){
        int half=Math.min(limit,Math.max(50,f.width(text)/2+9));
        g.fill(x-half,y,x+half,y+14,BG);
        g.fill(x-half,y,x-half+2,y+14,color);
        line(g,f,text,x,y+3,half*2-9,color);
    }
    static void line(GuiGraphics g,Font f,String text,int x,int y,int width,int color){
        int length=f.width(text);
        if(length<=width){g.drawString(f,text,x-length/2,y,color,false);return;}
        var poses=g.pose();poses.pushPose();
        poses.translate(x,y+4,0);
        float scale=(float)width/length;
        poses.scale(scale,scale,1);
        g.drawString(f,text,-length/2,-4,color,false);
        poses.popPose();
    }
}
