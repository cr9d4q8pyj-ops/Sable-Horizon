package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

abstract class RailPanel {
    static final int INK=0xff102126, PANEL=0xff192f33, GRID=0xff32494c, TEXT=0xffe4ede7,
            MUTED=0xffa0bdbe, TEAL=0xff81e9cc, GOLD=0xffffcc7f, STOP=0xffff9680, BLUE=0xff92c3ef;
    final NavigationMenu menu;
    final Font font;
    final RailDispatchDesk.Send send;
    final Runnable back;
    int x,y,w,h;
    Consumer<AbstractWidget> add;
    RailPanel(NavigationMenu menu,Font font,RailDispatchDesk.Send send,Runnable back) {
        this.menu=menu;this.font=font;this.send=send;this.back=back;
    }
    static Component tr(String s,Object... args){return Component.translatable("sablehorizon.rail."+s,args);}
    static String label(String s,Object... args){return tr(s,args).getString();}
    static String one(double n){return String.format(Locale.ROOT,"%.1f",n);}
    static ListTag list(CompoundTag n,String key){return n.getList(key,Tag.TAG_COMPOUND);}
    void init(int u,int v,int width,int height,Consumer<AbstractWidget> accept){
        x=u;y=v;w=width;h=height;add=accept;build();tick();
    }
    abstract void build();
    abstract void tick();
    abstract void draw(GuiGraphics g,int mx,int my);
    boolean click(double x,double y,int key){return false;}
    boolean scroll(double x,double y,double delta){return false;}
    boolean drag(double x,double y,int key,double dx,double dy){return false;}
    boolean release(double x,double y,int key){return false;}
    void tooltip(GuiGraphics g,int mx,int my){}
    Button button(Component name,int u,int v,int width,Runnable click) {
        var b=Button.builder(name,ignored->click.run()).bounds(x+u,y+v,width,18).build();
        add.accept(b);return b;
    }
    Button button(String key,int u,int v,int width,Runnable click){
        return button(tr(key),u,v,width,click);
    }
    Button literal(String value,int u,int v,int width,Runnable click) {
        return button(Component.literal(value),u,v,width,click);
    }
    Button tip(Button widget,String key) {
        widget.setTooltip(Tooltip.create(tr(key)));return widget;
    }
    EditBox field(int u,int v,int width,String key,String value,boolean decimal){
        var f=new EditBox(font,x+u,y+v+1,width,16,tr(key));
        f.setMaxLength(decimal?5:3);
        f.setFilter(s->s.matches(decimal?"[0-9]{0,3}([.][0-9]?)?":"[0-9]{0,3}")
                || decimal && "MAX".startsWith(s.toUpperCase(Locale.ROOT)));
        f.setValue(value);
        f.setTooltip(Tooltip.create(tr(key)));
        add.accept(f);return f;
    }
    static int read(EditBox f,boolean decimal) {
        if(decimal && "MAX".equalsIgnoreCase(f.getValue()))return com.vicoleagues.sablehorizon.navigation.RailProfile.UNLIMITED;
        try{return decimal?(int)Math.round(Double.parseDouble(f.getValue())*10):Integer.parseInt(f.getValue());}
        catch(NumberFormatException ex){return -1;}
    }
    void text(GuiGraphics g,String s,int u,int v,int width,int color) {
        if(width>0)g.drawString(font,font.plainSubstrByWidth(s,width),x+u,y+v,color,false);
    }
    void right(GuiGraphics g,String s,int u,int v,int width,int color) {
        var shown=font.plainSubstrByWidth(s,Math.max(0,width));
        text(g,shown,u-font.width(shown),v,width,color);
    }
    void fill(GuiGraphics g,int u,int v,int width,int height,int color) {
        if(width>0 && height>0)g.fill(x+u,y+v,x+u+width,y+v+height,color);
    }
    void frame(GuiGraphics g,String title,int room){
        fill(g,2,2,w-4,h-4,0xff213438);
        fill(g,3,3,w-6,24,0xff785831);
        fill(g,4,26,w-8,1,0xffad8950);
        for(int u:new int[]{6,w-9}){fill(g,u,6,3,3,0xff513c2b);fill(g,u,6,2,2,0xffc7a16a);}
        text(g,title,14,11,room-18,GOLD);
    }
    void message(GuiGraphics g,String fallback,int color){
        String failure=menu.display.getString("Error"),ok=menu.display.getString("Notice");
        text(g,failure.isEmpty()?ok.isEmpty()?fallback:Component.translatable(ok).getString()
                :Component.translatable(failure).getString(),12,h-14,w-24,failure.isEmpty()?ok.isEmpty()?color:TEAL:STOP);
    }
    static void cars(GuiGraphics g,int x,int y,int width,int[] flags,int focus){
        int step=Math.min(76,width/Math.max(1,flags.length));
        for(int i=0;i<flags.length;i++) {
            int f=flags[i],u=x+i*step,body=Math.max(3,step-5);
            int paint=(f&16)!=0?STOP:(f&1)!=0?GOLD:(f&4)!=0?0xff55b2a1:0xff68818a;
            if(i>0)g.fill(u-5,y+6,u,y+9,0xffc9a575);
            if(i==focus)g.fill(u-1,y+17,u+body+1,y+19,TEAL);
            g.fill(u,y+1,u+body,y+12,paint);
            if(body>10){
                g.fill(u+1,y-1,u+body-1,y+1,0xffb7c4af);
                if((f&2)!=0){g.fill(u+2,y-4,u+body/2,y+2,paint);g.fill(u+4,y-3,u+body/2-1,y+2,INK);}
                for(int off=4;off<body-5;off+=8)g.fill(u+off,y+3,u+off+5,y+8,0xff162f35);
                g.fill(u+1,y+11,u+body-1,y+13,0xffa5b8ac);
                for(int j:new int[]{u+2,u+body-6})g.fill(j,y+12,j+4,y+16,(f&8)!=0?GOLD:0xff698589);
            }
        }
    }
}
