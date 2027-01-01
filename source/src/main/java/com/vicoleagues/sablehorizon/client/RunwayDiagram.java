package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.airport.Runway;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;

/** North-up projection. Rasterize the actual pavement once per edit, then draw cached horizontal spans. */
final class RunwayDiagram {
    static final int GOLD=0xffefba63, BLUE=0xff8ddaff, GREEN=0xff70e6c4, RED=0xffff866c;
    private static final int WHITE=0xfffffae3, INK=0xff10262d;
    private record Span(int x,int y,int end,int color) {}
    private final List<Span> spans=new ArrayList<>();
    private final Runway r;
    private final boolean air;
    private final int x,y,w,h;
    private final double scale,ox,oy;

    RunwayDiagram(Runway r,int x,int y,int w,int h,boolean air){
        this.r=r;this.x=x;this.y=y;this.w=w;this.h=h;this.air=air;
        boolean reverse=r.layout()==Runway.RECIPROCAL;
        int approach=air?r.back()+Math.abs(r.orbit()):0;
        int sMin=-approach,sMax=r.length()+(reverse?approach:0);
        int tMin=r.minRight(),tMax=r.maxRight();
        if(air){
            tMin=reverse?-2*Math.abs(r.orbit()):Math.min(0,r.orbit()*2);
            tMax=reverse?2*Math.abs(r.orbit()):Math.max(0,r.orbit()*2);
        }
        scale=Math.min((w-18d)/(r.dx()==0?tMax-tMin:sMax-sMin),(h-14d)/(r.dz()==0?tMax-tMin:sMax-sMin));
        ox=x+w*.5-scale*(r.dx()*(sMax+sMin)-r.dz()*(tMax+tMin))*.5;
        oy=y+h*.5-scale*(r.dz()*(sMax+sMin)+r.dx()*(tMax+tMin))*.5;
        int[] pixels=new int[w*h];
        if(!air){
            for(int v=0;v<h;v++)for(int u=0;u<w;u++){
                int s=along(x+u,y+v),t=right(x+u,y+v);
                if(r.pavement(s,t))pixels[v*w+u]=Math.abs(t)<=r.margin()?0xff526c73:0xff344c58;
            }
            taxi(pixels,false,GOLD);
            if(r.layout()!=Runway.SINGLE)taxi(pixels,true,BLUE);
        }else{
            approach(pixels,false,GOLD);
            if(reverse)approach(pixels,true,BLUE);
        }
        line(pixels,0,0,r.length(),0,WHITE);
        for(int v=0;v<h;v++)for(int u=0;u<w;){
            int a=u,color=pixels[v*w+u++];
            while(u<w && pixels[v*w+u]==color)u++;
            if(color!=0)spans.add(new Span(x+a,y+v,x+u,color));
        }
    }
    private int px(double s,double t){return (int)Math.round(ox+scale*(r.dx()*s-r.dz()*t));}
    private int py(double s,double t){return (int)Math.round(oy+scale*(r.dz()*s+r.dx()*t));}
    private int along(double u,double v){return (int)Math.round(((u-ox)*r.dx()+(v-oy)*r.dz())/scale);}
    private int right(double u,double v){return (int)Math.round(((v-oy)*r.dx()-(u-ox)*r.dz())/scale);}
    boolean contains(double u,double v){return u>=x && u<x+w && v>=y && v<y+h;}
    BlockPos worldAt(int u,int v){return r.point(along(u,v),right(u,v));}
    private double local(double s,boolean b){return b && r.layout()==Runway.RECIPROCAL?r.length()-s:s;}
    private void line(int[] pixels,double s,double t,double endS,double endT,int color){
        int a=px(s,t),b=py(s,t),dx=px(endS,endT)-a,dy=py(endS,endT)-b;
        int n=Math.max(1,Math.max(Math.abs(dx),Math.abs(dy)));
        for(int i=0;i<=n;i++){
            int u=a-x+Math.round((float)(i*dx)/n),v=b-y+Math.round((float)(i*dy)/n);
            if(u>=0 && u<w && v>=0 && v<h)pixels[v*w+u]=color;
        }
    }
    private void taxi(int[] pixels,boolean b,int color){
        int sign=b?-1:1;
        double oldS=0,oldT=sign*r.lane();
        for(int k=1;k<=36;k++){
            double a=k*Math.PI/36,s=r.radius()*Math.sin(a),t=sign*r.lane()*.5*(1+Math.cos(a));
            line(pixels,r.entry()-oldS,oldT,r.entry()-s,t,color);
            line(pixels,r.exit()+oldS,oldT,r.exit()+s,t,color);
            oldS=s;oldT=t;
        }
        oldT=sign*r.lane();
        for(int s=r.entry()+1;s<=r.exit();s++){
            double t=sign*r.taxi(s);
            line(pixels,local(s-1,b),oldT,local(s,b),t,color);
            oldT=t;
        }
    }
    private void approach(int[] pixels,boolean b,int color){
        int step=Math.max(1,(int)Math.ceil(3/scale));
        for(int i=0;i<r.back();i+=2*step)
            line(pixels,local(-i,b),0,local(-Math.min(i+step,r.back()),b),0,color);
        double oldS=local(-r.back(),b),oldT=0;
        for(int i=1;i<=80;i++){
            double a=i*Math.PI/40;
            double s=local(-r.back()+Math.abs(r.orbit())*Math.sin(a),b),t=(b?-1:1)*r.orbit()*(1-Math.cos(a));
            line(pixels,oldS,oldT,s,t,color);
            oldS=s;oldT=t;
        }
    }
    private void arrow(GuiGraphics g,double s,double t,int sign,int color){
        int u=px(s,t),v=py(s,t);
        for(int k=0;k<4;k++)for(int side=-1;side<=1;side+=2){
            int a=u-sign*k*r.dx()-side*k*r.dz(),b=v-sign*k*r.dz()+side*k*r.dx();
            g.fill(a,b,a+2,b+2,color);
        }
    }
    private void dot(GuiGraphics g,double s,double t,int size,int color){
        int u=px(s,t),v=py(s,t);
        g.fill(u-size-1,v-size-1,u+size+2,v+size+2,INK);
        g.fill(u-size,v-size,u+size+1,v+size+1,color);
    }
    private void stand(GuiGraphics g,Font font,boolean b){
        double s=local(r.stand(),b),t=b?-r.lane():r.lane();
        int color=b?BLUE:GOLD;
        dot(g,s,t,2,color);
        int side=(int)Math.signum(t);
        int u=px(s,t)-3-10*side*r.dz(),v=py(s,t)-4+10*side*r.dx();
        g.drawString(font,b?"B":"A",Math.clamp(u,x+2,x+w-8),Math.clamp(v,y+2,y+h-10),color,true);
        for(var guide:r.guides())mark(g,guide,b,WHITE);
    }
    private void mark(GuiGraphics g,Runway.Guide guide,boolean b,int color){
        double t=(b?-1:1)*(r.lane()+r.hand()*guide.offset());
        dot(g,local(guide.s(),b),t,1,color);
    }
    void ghost(GuiGraphics g,Runway.Guide guide){
        mark(g,guide,false,GREEN);
        if(r.layout()!=Runway.SINGLE)mark(g,guide,true,GREEN);
    }
    /** Either circuit can be edited. Reverse B back into A's local coordinates before storing. */
    Runway.Guide at(int u,int v){
        int t=right(u,v);
        return new Runway.Guide((int)local(along(u,v),t*r.hand()<0),Math.abs(t)-Math.abs(r.lane()));
    }
    void issue(GuiGraphics g,BlockPos pos){
        double s=r.along(pos.getX()+.5,pos.getZ()+.5),t=r.right(pos.getX()+.5,pos.getZ()+.5);
        if(contains(px(s,t),py(s,t)))dot(g,s,t,2,RED);
    }
    void draw(GuiGraphics g,Font font){
        // GuiGraphics.fill otherwise flushes once for each span.
        g.drawManaged(()->{
            g.fill(x,y,x+w,y+h,INK);
            for(var a:spans)g.fill(a.x,a.y,a.end,a.y+1,a.color);
            arrow(g,r.length(),0,1,GOLD);
            if(r.layout()==Runway.RECIPROCAL)arrow(g,0,0,-1,BLUE);
        });
        g.drawString(font,"N",x+4,y+3,0xff91b6c0,false);
        if(!air){
            stand(g,font,false);
            if(r.layout()!=Runway.SINGLE)stand(g,font,true);
        }
    }
}
