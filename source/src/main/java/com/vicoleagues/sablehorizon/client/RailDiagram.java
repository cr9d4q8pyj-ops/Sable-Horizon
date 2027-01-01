package com.vicoleagues.sablehorizon.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import static com.vicoleagues.sablehorizon.client.RailPanel.*;

/** Project the sampled track, not straight links between labels. North is turned
 * to the right for long north-south lines; the compass rotates with the drawing. */
final class RailDiagram {
    record Hit(int station,int leg,int fork,String hint) {}
    private record Label(int x,int y,int w){}
    private final Font font;
    private final List<Label> names=new ArrayList<>();
    int x,y,w,h;
    private double zoom=1,panX,panY,left,top,scale;
    private boolean horizontal,focus;
    private int highlight=-1;
    private ListTag legs,marks,alternatives;
    private CompoundTag skipped=new CompoundTag();
    private int[] forks=new int[0];
    private final List<int[]> lines=new ArrayList<>();
    private final List<int[]> options=new ArrayList<>();
    private double trainX,trainZ;
    RailDiagram(Font font){this.font=font;}
    void bounds(int x,int y,int w,int h) {
        this.x=x;this.y=y;this.w=w;this.h=h;
        if(legs!=null)fit(focus);
    }
    boolean inside(double a,double b){return a>=x && b>=y && a<x+w && b<y+h;}
    void data(CompoundTag d){
        int selected=d.getInt("Selected");
        boolean reset=legs==null || legs.size()!=list(d,"Legs").size() || focus && selected!=highlight;
        highlight=selected;
        trainX=d.getDouble("X");trainZ=d.getDouble("Z");
        legs=list(d,"Legs");marks=list(d,"Marks");
        lines.clear();options.clear();
        for(var leg:legs)lines.add(((CompoundTag)leg).getIntArray("XZ"));
        var row=legs.getCompound(highlight);
        skipped=row.getCompound("PassMark");
        forks=row.getIntArray("Forks");
        alternatives=list(row,"Options");
        for(var other:alternatives)options.add(((CompoundTag)other).getIntArray("XZ"));
        if(reset)fit(focus);
    }
    void fit(boolean segment) {
        if(legs==null)return;
        double a=Double.POSITIVE_INFINITY,b=a,c=-a,d=-a;
        focus=segment && !legs.isEmpty();
        for(int i=0;i<lines.size();i++){
            if(focus && i!=highlight)continue;
            var p=lines.get(i);
            for(int j=0;j+1<p.length;j+=2){
                a=Math.min(a,p[j]/4.0);b=Math.min(b,p[j+1]/4.0);
                c=Math.max(c,p[j]/4.0);d=Math.max(d,p[j+1]/4.0);
            }
        }
        if(!focus || !Double.isFinite(a)){
            for(var raw:marks){
                var m=(CompoundTag)raw;
                double px=m.getInt("X")+.5,pz=m.getInt("Z")+.5;
                a=Math.min(a,px);b=Math.min(b,pz);
                c=Math.max(c,px);d=Math.max(d,pz);
            }
            a=Math.min(a,trainX);b=Math.min(b,trainZ);
            c=Math.max(c,trainX);d=Math.max(d,trainZ);
        }
        horizontal=(d-b)>(c-a) && w>h;
        double dx=Math.max(20,c-a),dz=Math.max(20,d-b);
        scale=Math.min((w-35)/(horizontal?dz:dx),(h-34)/(horizontal?dx:dz));
        left=(horizontal?-b-d:a+c)/2;
        top=(horizontal?a+c:b+d)/2;
        panX=panY=0;zoom=1;
    }
    // Keep the exit centred when a different route changes the leg's bounds.
    void junction(int index) {
        int i=3*index;
        if(i<0 || i+2>=forks.length)return;
        fit(true);
        zoom=Math.clamp(Math.min(w/100.,h/38.)/scale,1,32);
        panX=x+w/2-u(forks,i);panY=y+h/2-v(forks,i);
    }
    void zoom(double a,double b,double steps){
        double next=Math.clamp(zoom*Math.pow(1.32,steps),.6,32);
        double mx=a-x-w/2.,my=b-y-h/2.;
        panX=mx-(mx-panX)*next/zoom;
        panY=my-(my-panY)*next/zoom;
        zoom=next;
    }
    void move(double dx,double dy){
        panX=Math.clamp(panX+dx,-w*zoom,w*zoom);panY=Math.clamp(panY+dy,-h*zoom,h*zoom);
    }
    private int u(double px,double pz){return x+w/2+(int)Math.round(((horizontal?-pz:px)-left)*scale*zoom+panX);}
    private int v(double px,double pz){return y+h/2+(int)Math.round(((horizontal?px:pz)-top)*scale*zoom+panY);}
    private int u(CompoundTag n){return u(n.getInt("X")+.5,n.getInt("Z")+.5);}
    private int v(CompoundTag n){return v(n.getInt("X")+.5,n.getInt("Z")+.5);}
    private int u(int[] xy,int i){return u(xy[i]/4.,xy[i+1]/4.);}
    private int v(int[] xy,int i){return v(xy[i]/4.,xy[i+1]/4.);}
    private static double sq(double a,double b){return a*a+b*b;}
    Hit hit(double mx,double my) {
        if(!inside(mx,my) || legs==null)return null;
        if(!skipped.isEmpty() && sq(u(skipped)-mx,v(skipped)-my)<26)
            return new Hit(-1,-1,-2,label("reinstate_mark",skipped.getString("Name")));
        Hit best=null;
        double distance=54;
        for(int i=0;i+2<forks.length;i+=3){
            double d=sq(u(forks,i)-mx,v(forks,i)-my);
            if(d<distance){
                best=new Hit(-1,-1,i/3,label("fork_tip",i/3+1,label(forks[i+2]<0?"left":forks[i+2]>0?"right":"straight")));
                distance=d;
            }
        }
        for(int i=0;i<marks.size();i++){
            var m=marks.getCompound(i);
            double d=sq(u(m)-mx,v(m)-my);
            if(d<distance){
                best=new Hit(i,m.getInt("Visit")-1,-1,m.getString("Name")+"  ·  "+label("to_"+m.getString("Entry"))+
                        "  ·  "+m.getInt("Limit")+" m/s");
                distance=d;
            }
        }
        for(int i=0;i<legs.size();i++){
            var leg=legs.getCompound(i);
            double d=sq(u(leg)-mx,v(leg)-my);
            if(d<distance && leg.contains("X")){
                best=new Hit(-1,i,-1,leg.getString("Name")+"   "+leg.getInt("Wait")+" s");
                distance=d;
            }
        }
        if(best!=null)return best;
        // Only the divergent piece of an alternative can be clicked.
        distance=17;
        if(highlight>=0 && highlight<lines.size() && near(lines.get(highlight),mx,my)<=5)return null;
        for(int n=0;n<options.size();n++){
            double d=near(options.get(n),mx,my);
            if(d<distance) {
                int i=alternatives.getCompound(n).getInt("Index");
                best=new Hit(-1,-1,i,label("other_track",i+1));distance=d;
            }
        }
        return best;
    }
    private double near(int[] xy,double mx,double my){
        double distance=Double.POSITIVE_INFINITY;
        for(int i=2;i+1<xy.length;i+=2){
            int a=u(xy,i-2),b=v(xy,i-2),dx=u(xy,i)-a,dy=v(xy,i)-b;
            double t=Math.clamp(((mx-a)*dx+(my-b)*dy)/Math.max(1,sq(dx,dy)),0,1);
            distance=Math.min(distance,sq(a+t*dx-mx,b+t*dy-my));
        }
        return distance;
    }
    private void stroke(GuiGraphics g,int a,int b,int c,int d,int r,int paint,boolean dash){
        if(Math.max(a,c)<x-3 || Math.min(a,c)>x+w+3 || Math.max(b,d)<y-3 || Math.min(b,d)>y+h+3)return;
        if(!dash && (a==c || b==d)){
            g.fill(Math.min(a,c)-r,Math.min(b,d)-r,Math.max(a,c)+r+1,Math.max(b,d)+r+1,paint);return;
        }
        int n=Math.max(1,Math.max(Math.abs(c-a),Math.abs(d-b)));
        for(int i=0;i<=n;i++){
            int px=a+Math.round((c-a)*(float)i/n),py=b+Math.round((d-b)*(float)i/n);
            if(dash && Math.floorMod(Math.abs(c-a)>Math.abs(d-b)?px:py,7)>3)continue;
            g.fill(px-r,py-r,px+r+1,py+r+1,paint);
        }
    }
    private void path(GuiGraphics g,int[] coords,int paint,int width,boolean dash) {
        for(int i=2;i+1<coords.length;i+=2)
            stroke(g,u(coords,i-2),v(coords,i-2),u(coords,i),v(coords,i),width,paint,dash);
    }
    private void arrows(GuiGraphics g,int[] p) {
        int gap=0;
        for(int i=2;i+1<p.length;i+=2){
            int a=u(p,i),b=v(p,i),dx=a-u(p,i-2),dy=b-v(p,i-2);
            gap+=Math.max(Math.abs(dx),Math.abs(dy));
            if(gap<48)continue;
            gap=0;
            double size=Math.hypot(dx,dy);
            int fx=(int)Math.round(4*dx/size),fy=(int)Math.round(4*dy/size);
            for(int sign:new int[]{1,-1})stroke(g,a,b,a-fx+sign*fy*3/4,b-fy-sign*fx*3/4,0,TEXT,false);
        }
    }
    private void tag(GuiGraphics g,int px,int py,String value,int color,boolean selected){
        if(!inside(px,py))return;
        String text=font.plainSubstrByWidth(value,Math.min(96,w/3));
        int span=font.width(text)+6;
        int u=Math.clamp(px-span/2,x+3,x+w-span-3);
        boolean above=py<y+h/2;
        for(int dy:new int[]{0,1,2,3,4,5}){
            int v=py+((dy%2==0)==above?-22-14*(dy/2):9+14*(dy/2));
            if(v<=y+2 || v>=y+h-14)continue;
            if(names.stream().anyMatch(n->Math.abs(n.y-v)<14 && u<n.x+n.w+3 && u+span>n.x-3))continue;
            names.add(new Label(u,v,span));
            g.fill(u,v,u+span,v+13,selected?0xff543e24:0xee182e34);
            g.fill(u,v,u+1,v+13,color);
            g.drawString(font,text,u+3,v+3,color,false);break;
        }
    }
    private void station(GuiGraphics g,CompoundTag p,int style) {
        if(!p.contains("X"))return;
        int a=u(p),b=v(p);
        int r=style==2?5:style==1?4:3;
        int color=style==2?GOLD:style==1?TEAL:BLUE;
        g.fill(a-r-1,b-r-1,a+r+2,b+r+2,INK);
        g.fill(a-r,b-r,a+r+1,b+r+1,color);
        g.fill(a-r+1,b-r+1,a+r,b+r,INK);
        if(style>0)g.fill(a-1,b-1,a+2,b+2,color);
    }
    void draw(GuiGraphics g,boolean showAll,int chosen) {
        names.clear();
        g.fill(x-1,y-1,x+w+1,y+h+1,0xff3a5959);
        g.fill(x,y,x+w,y+h,0xff0c2025);
        if(legs==null)return;
        g.enableScissor(x,y,x+w,y+h);
        try {
            g.drawManaged(()->{
                for(int i=x+Math.floorMod((int)panX,19);i<x+w;i+=19)g.fill(i,y,i+1,y+h,0xff132d31);
                for(int k=y+Math.floorMod((int)panY,19);k<y+h;k+=19)g.fill(x,k,x+w,k+1,0xff132d31);
                for(var path:lines)path(g,path,0xff46686b,1,false);
                for(var path:lines)path(g,path,TEAL,0,false);
                for(var path:options)path(g,path,BLUE,0,true);
                if(highlight>=0 && highlight<lines.size()){
                    var p=lines.get(highlight);
                    path(g,p,0xff754820,1,false);path(g,p,GOLD,0,false);arrows(g,p);
                }
                for(int i=0;i+2<forks.length;i+=3){
                    int a=u(forks,i),b=v(forks,i);
                    if(i/3==chosen)for(int s:new int[]{-1,1}){
                        g.fill(a+s*8,b-2,a+s*8+1,b+3,GOLD);
                        g.fill(a-2,b+s*8,a+3,b+s*8+1,GOLD);
                    }
                    for(int j=-4;j<=4;j++){
                        int n=4-Math.abs(j);g.fill(a-n,b+j,a+n+1,b+j+1,0xffeda557);
                    }
                    g.fill(a-1,b-1,a+2,b+2,INK);
                }
                for(var item:marks)station(g,(CompoundTag)item,0);
                for(int i=0;i<legs.size();i++)station(g,legs.getCompound(i),i==highlight?2:1);
                if(!skipped.isEmpty()) {
                    int a=u(skipped),b=v(skipped);
                    g.fill(a-4,b-4,a+5,b+5,INK);
                    for(int i=-3;i<=3;i+=2){
                        g.fill(a+i,b-3,a+i+1,b+4,BLUE);
                    }
                }
                int px=u(trainX,trainZ),py=v(trainX,trainZ);
                g.fill(px-4,py-3,px+5,py+4,0xff471e18);
                g.fill(px-3,py-2,px+4,py+3,STOP);g.fill(px-1,py-1,px+2,py+2,INK);
            });
            for(int n=0;n<legs.size();n++){
                int i=(highlight+n)%legs.size();
                var leg=legs.getCompound(i);
                if(!leg.contains("X"))continue;
                tag(g,u(leg),v(leg),(i+1)+" "+leg.getString("Name"),i==highlight?GOLD:TEAL,i==highlight);
            }
            if(!skipped.isEmpty())tag(g,u(skipped),v(skipped),label("pass")+" "+skipped.getString("Name"),BLUE,false);
            if(showAll || legs.size()<2)for(var raw:marks){
                var m=(CompoundTag)raw;if(m.getInt("Visit")==0)tag(g,u(m),v(m),m.getString("Name"),BLUE,false);
            }
            g.drawString(font,horizontal?"N →":"N ↑",x+5,y+5,MUTED,false);
        }finally{g.disableScissor();}
    }
}
