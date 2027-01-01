package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import com.vicoleagues.sablehorizon.navigation.RailProfile;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Authority, individual traction choices and train-wide driving policy. */
final class RailSetup extends RailPanel {
    private final List<AbstractWidget> consist=new ArrayList<>(),speeds=new ArrayList<>();
    private Button carsTab,speedTab,claim,toggle,save,reset,acceleration,brake,assist,prev,next,rename;
    private EditBox name,cruise,ratio;
    private String revision="";
    private int selected,confirm,up,down,mode;
    private boolean speed;
    RailSetup(NavigationMenu m,Font f,RailDispatchDesk.Send s,Runnable back){super(m,f,s,back);}
    private void page(boolean choice){
        confirm=0;speed=choice;
        menu.display.remove("Notice");
        name.setFocused(false);cruise.setFocused(false);ratio.setFocused(false);
        tick();
    }
    private void send(int op,int arg){
        if((op==1||op==3||op==4) && confirm!=op){confirm=op;tick();return;}
        send.action(NavigationMenu.RAIL_CONFIG,revision,op,arg);
        confirm=0;
    }
    private static String factor(double n){
        return java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }
    private int left(){return Math.max(114,(w-16)/2);}
    private int pitch(){return Math.min(32,(h-105)/5);}
    private int line(int i){return 60+pitch()*i;}
    private int nameY(){return 59;}
    private int strip(){return h<257?105:117;}
    private int carY(){return strip()+49;}
    private int step(){return Math.min(76,(w-44)/Math.max(1,menu.display.getInt("RailCars")));}
    private void choose(int increment){
        selected=Math.floorMod(selected+increment,Math.max(1,menu.display.getInt("RailCars")));
        confirm=0;tick();
    }
    private void load(){
        var d=menu.display;
        revision=d.getString("LayoutId");confirm=0;
        var profile=d.contains("RailProfile")?RailProfile.unpack(d.getInt("RailProfile")):RailProfile.LEGACY;
        up=profile.acceleration();down=profile.brake();mode=profile.assistance();
        cruise.setValue(profile.unlimited()?"MAX":one(profile.cruiseSpeed()));
        ratio.setValue(Integer.toString(profile.margin()));
        name.setValue(d.getString("Name"));
    }
    @Override void build(){
        consist.clear();speeds.clear();
        button("return_cab",w-99,5,86,back);
        int half=(w-28)/2;
        carsTab=button("fleet",12,32,half,()->page(false));
        speedTab=button("drive_settings",16+half,32,half,()->page(true));
        name=new EditBox(font,x+15,y+nameY()+1,w-119,16,Component.translatable("sablehorizon.ui.vehicle_name"));
        name.setMaxLength(48);add.accept(name);
        rename=button("rename",w-97,nameY(),82,()->send.action(NavigationMenu.RENAME,name.getValue(),0,0));
        prev=literal("‹",14,carY(),20,()->choose(-1));next=literal("›",w-34,carY(),20,()->choose(1));
        toggle=tip(button("cut_in",(w-Math.min(w-82,178))/2,carY(),Math.min(w-82,178),()->send(4,selected)),"power_help");
        claim=button("change_cab",12,h-39,w-24,()->send(1,0));
        consist.addAll(List.of(name,rename,prev,next,toggle,claim));
        int u=left(),span=w-u-15;
        int full=Math.clamp(span-91,36,57);
        cruise=field(u,line(0),span-52-full,"cruise_tip","",true);
        var max=button("unlimited",w-63-full,line(0),full,()->{
            cruise.setValue("MAX");confirm=0;tick();
        });
        max.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("free_tip",one(menu.display.getDouble("RailTop")))));
        var minus=literal("−",w-60,line(0),21,()->adjust(-1));
        var plus=literal("+",w-37,line(0),22,()->adjust(1));
        acceleration=tip(button("acceleration",u,line(1),span,()->{up=(up+1)%4;confirm=0;tick();}),"accel_tip");
        brake=tip(button("braking_style",u,line(2),span,()->{down=(down+1)%4;confirm=0;tick();}),"brake_tip");
        assist=tip(button("assistance",u,line(3),span,()->{mode=(mode+1)%3;confirm=0;tick();}),"assist_tip");
        ratio=field(u,line(4),span-32,"ratio_tip","",false);
        reset=tip(button("reset_profile",12,h-39,half,()->send(3,0)),"reset_tip");
        save=button("save_profile",16+half,h-39,half,()->{
            if(valid())send(2,new RailProfile(read(cruise,true),up,down,mode,read(ratio,false)).pack());
        });
        speeds.addAll(List.of(cruise,max,minus,plus,acceleration,brake,assist,ratio,reset,save));
        load();
    }
    private void adjust(int d) {
        int value=read(cruise,true);
        if(value==RailProfile.UNLIMITED)value=(int)Math.round(menu.display.getDouble("RailTop")*10)-d;
        int v=Math.clamp(value+d,RailProfile.MIN,RailProfile.MAX);
        cruise.setValue(one(v/10.0));confirm=0;tick();
    }
    private boolean valid(){
        int set=read(cruise,true),percentage=read(ratio,false);
        return RailProfile.valid(set) && percentage>=50 && percentage<=95;
    }
    @Override void tick() {
        var d=menu.display;
        if(!revision.equals(d.getString("LayoutId")))load();
        boolean master=d.getBoolean("RailMaster"),own=d.getBoolean("Editable");
        boolean stopped=own && master && d.getBoolean("RailStopped");
        boolean repair=d.getString("RailIssue").endsWith("changed") || d.getString("RailIssue").endsWith("choose_cab");
        var all=list(d,"RailMembers");
        selected=Math.clamp(selected,0,Math.max(0,all.size()-1));
        var car=all.getCompound(selected);
        carsTab.active=speed;speedTab.active=!speed && master;
        for(var widget:consist)widget.visible=!speed;
        for(var widget:speeds){widget.visible=speed;widget.active=stopped;}
        rename.active=own && d.getBoolean("Assembled");name.setEditable(rename.active);
        prev.visible=next.visible=!speed && all.size()>1;
        toggle.visible=!speed && !all.isEmpty();
        boolean allSelected=car.getInt("Selected")==car.getInt("Bogeys");
        toggle.active=stopped && (!allSelected || car.getInt("Selected")<d.getInt("RailSelected"));
        toggle.setMessage(tr(confirm==4?"confirm":allSelected?"cut_out":"cut_in"));
        claim.active=d.getBoolean("RailCanClaim") && (!master || repair);
        String key=confirm==1?"cab_confirm":master&&!repair?"cab_active":d.getInt("RailCabs")<=1?"cab_assign":"change_cab";
        claim.setMessage(tr(key));
        tip(claim,d.getInt("RailCabs")<=1?"cab_hint":d.getBoolean("RailOwnService")?"cab_choice":"cab_transfer");
        acceleration.setMessage(tr("rate_"+up));brake.setMessage(tr("rate_"+down));
        assist.setMessage(tr("assist_"+mode));tip(assist,"assist_hint_"+mode);
        save.active=stopped && valid();
        reset.active=stopped && d.getBoolean("RailCustom");reset.setMessage(tr(confirm==3?"confirm":"reset_profile"));
    }
    @Override boolean click(double px,double py,int key) {
        int u=(int)px-x,v=(int)py-y;
        if(!speed && key==0 && u>=22 && v>=strip()-5 && v<=strip()+20) {
            int index=(u-22)/Math.max(1,step());
            if(index<list(menu.display,"RailMembers").size()){
                selected=index;confirm=0;tick();return true;
            }
        }
        return false;
    }
    @Override void draw(GuiGraphics g,int mx,int my){
        var d=menu.display;
        frame(g,label("cab_overview")+"   /   "+d.getString("Name"),w-103);
        if(speed) {
            fill(g,11,55,w-22,line(4)-33,INK);
            String[] headings={"cruise","acceleration","braking_style","assistance","ratio"};
            for(int i=0;i<5;i++)text(g,label(headings[i]),18,line(i)+5,left()-23,i==0?GOLD:TEXT);
            text(g,"%",w-39,line(4)+5,22,MUTED);
            String limits=read(cruise,true)==RailProfile.UNLIMITED?
                    label("full_power",one(d.getDouble("RailTop"))):RailHud.limits(d);
            if(line(4)+39<h-40)text(g,limits,15,line(4)+28,w-30,TEAL);
            String physics=label("physics_tip");
            if(d.contains("RailLateral"))physics=label("native_factors",factor(d.getDouble("RailLateral")),
                    factor(d.getDouble("RailVertical")),one(Math.sqrt(40*d.getDouble("RailLateral"))));
            if(line(4)+55<h-40)text(g,physics,15,line(4)+44,w-30,MUTED);
            ratio.setTooltip(net.minecraft.client.gui.components.Tooltip.create(net.minecraft.network.chat.Component.literal(physics)));
            message(g,!valid()?label("bad_speed"):!save.active?label("pause_first"):label("assist_hint_"+mode),
                    !valid() || mode==2?STOP:GOLD);
            return;
        }
        fill(g,11,81,w-22,carY()-86,INK);
        text(g,label("fleet_count",d.getInt("RailCars"),d.getInt("RailCabs")),18,86,w-104,GOLD);
        right(g,label(d.getBoolean("RailMaster")?"cab_master":d.getInt("RailCabs")>1?"cab_sleep":"cab_choose"),
                w-18,86,76,TEAL);
        cars(g,x+22,y+strip(),w-44,d.getIntArray("CarFlags"),selected);
        var all=list(d,"RailMembers");
        if(!all.isEmpty()){
            var car=all.getCompound(selected);
            String metrics=label("car_power",car.getInt("Selected"),car.getInt("Bogeys"),car.getInt("Powered"),car.getInt("Axles"));
            text(g,(selected+1)+"  "+car.getString("Name"),18,strip()+28,w-44-font.width(metrics),TEAL);
            right(g,metrics,w-18,strip()+28,w-44,TEXT);
        } else {
            text(g,label(d.getBoolean("RailOwnService")?"cab_choice":"cab_transfer"),18,strip()+20,w-36,TEAL);
        }
        if(carY()+39<h-39)text(g,label("power_help"),15,carY()+28,w-30,MUTED);
        if(carY()+56<h-39)text(g,label("cab_power_tip"),15,carY()+44,w-30,GOLD);
        String hint=d.getBoolean("RailSavedDraft")?"dormant":confirm==1 && d.getInt("RailCabs")>1?
                d.getBoolean("RailOwnService")?"cab_choice":"cab_transfer":d.getBoolean("RailMaster")?"power_legend":"cab_hint";
        message(g,label(hint),confirm!=0?GOLD:MUTED);
    }
}
