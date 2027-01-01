package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.vicoleagues.sablehorizon.airport.Runway;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A wire stencil built once per edited layout. All vertices are relative to the
 * threshold, even on a reciprocal second circuit near the world border. */
final class RunwayMarkings {
    static final int WHITE=0xfffffae3, A=0xffefba63, B=0xff8ddaff, PAD=0xff70e6c4, WARNING=0xffff866c;
    private static final int EDGE=0xb8fffae3, SKY=0xb48ddaff;
    private static final double ABOVE=.095;
    private final double x,y,z;
    private final List<Section> sections=new ArrayList<>();
    private final List<Line> lines=new ArrayList<>();

    private record Section(AABB bounds,Line[] strokes){}
    private record Line(float x,float y,float z,float u,float v,float w,float nx,float ny,float nz,int color){}

    RunwayMarkings(Runway field){
        x=field.start().getX()+.5;
        y=field.floor()+ABOVE;
        z=field.start().getZ()+.5;
        boolean reciprocal=field.layout()==Runway.RECIPROCAL;
        double edge=field.width()*.5;
        for(int s=0;s<field.length();s+=64){
            double from=s==0?-.5:s, to=Math.min(s+64,field.length()+.5);
            if(to==field.length())to+=.5;
            line(field,from,-edge,to,-edge,EDGE);
            line(field,from,edge,to,edge,EDGE);
            for(int dash=Math.max(24,s);dash<to && dash<field.length()-24;dash+=12)
                line(field,dash,0,dash+6,0,WHITE);
            finish();
        }
        end(field,0);
        end(field,field.length());
        circuit(field,A,true,reciprocal);
        var other=field.alternate();
        if(other!=null)circuit(other,B,reciprocal,reciprocal);
    }

    private void end(Runway r,int s){
        double edge=r.width()*.5;
        int in=s==0?1:-1;
        line(r,s-in*.5,-edge,s-in*.5,edge,WHITE);
        for(int k=2;k<edge-1;k+=2){
            line(r,s+in,k,s+5*in,k,WHITE);
            line(r,s+in,-k,s+5*in,-k,WHITE);
        }
        finish();
    }

    private void circuit(Runway r,int color,boolean heading,boolean reciprocal){
        if(heading){
            String number=r.designator();
            digit(r,number.charAt(0)-'0',-4);
            digit(r,number.charAt(1)-'0',1);
            for(int s=29;s<r.length()-23;s+=48)
                arrow(r,s,reciprocal?4:0,1,reciprocal?color:WHITE);
            finish();
            // Glide slope to s=47, with the holding circle projected at the gate's height.
            for(int s=-r.back();s<47;s+=16){
                int b=Math.min(s+9,47);
                line(r,s,0,(47-s)*26d/(47+r.back()),b,0,(47-b)*26d/(47+r.back()),SKY);
                if((s+r.back())%128==112)finish();
            }
            finish();
            for(int i=0;i<96;i++){
                double a=i*Math.PI/48,b=(i+1)*Math.PI/48;
                line(r,-r.back()+Math.abs(r.orbit())*Math.sin(a),r.orbit()*(1-Math.cos(a)),26,
                        -r.back()+Math.abs(r.orbit())*Math.sin(b),r.orbit()*(1-Math.cos(b)),26,SKY);
                if(i%8==7)finish();
            }
        }

        // Match the same signed, smooth taxi function and turn radii as the aircraft.
        double half=r.width()*.5;
        int border=0xb0000000 | (color&0xffffff);
        for(int a=r.entry();a<r.exit();a+=4){
            int b=Math.min(a+4,r.exit());
            double ta=r.taxi(a),tb=r.taxi(b);
            line(r,a,ta,b,tb,color);
            line(r,a,ta+half,b,tb+half,border);
            line(r,a,ta-half,b,tb-half,border);
            if((a-r.entry())%32==16 && Math.abs(a-r.stand())>8)arrow(r,a,ta,-1,color);
            if((a-r.entry())%64==60)finish();
        }
        finish();
        for(int side=-1;side<=1;side+=2){
            int centre=side<0?r.entry():r.exit();
            for(int i=0;i<32;i++){
                double a=i*Math.PI/32,b=(i+1)*Math.PI/32;
                for(int k=-1;k<=1;k++){
                    double radius=r.radius()+half*k;
                    line(r,centre+side*radius*Math.sin(a),r.lane()*.5-r.hand()*radius*Math.cos(a),
                            centre+side*radius*Math.sin(b),r.lane()*.5-r.hand()*radius*Math.cos(b),k==0?color:border);
                }
                if(i%8==7)finish();
            }
        }
        for(var g:r.guides()){
            double t=r.taxi(g.s());
            for(int i=-1;i<=1;i+=2){
                line(r,g.s()-2,t,g.s(),t+i*2,WHITE);
                line(r,g.s()+2,t,g.s(),t+i*2,WHITE);
            }
            line(r,g.s(),t,0,g.s(),t,3,WHITE);
        }
        finish();
        int pad=r.stand(),lane=r.lane();
        line(r,pad,lane-5,pad,lane+5,PAD);
        line(r,pad,lane,0,pad,lane,7,PAD);
        arrow(r,pad+2,lane,-1,PAD);
        for(int i=-1;i<=1;i+=2)line(r,pad,lane,5,pad,lane+i*2,7,PAD);
        finish();
    }

    private void arrow(Runway r,double s,double t,int dir,int color){
        line(r,s-3*dir,t-2,s,t,color);
        line(r,s-3*dir,t+2,s,t,color);
    }

    // Seven stroke runway numbers, upright to a pilot approaching the threshold.
    private static final int[] DIGITS={63,6,91,79,102,109,125,7,127,111};
    private void digit(Runway r,int number,int t){
        int mask=DIGITS[number];
        if((mask&1)!=0)line(r,17,t,17,t+3,WHITE);
        if((mask&2)!=0)line(r,17,t+3,13,t+3,WHITE);
        if((mask&4)!=0)line(r,13,t+3,9,t+3,WHITE);
        if((mask&8)!=0)line(r,9,t,9,t+3,WHITE);
        if((mask&16)!=0)line(r,9,t,13,t,WHITE);
        if((mask&32)!=0)line(r,13,t,17,t,WHITE);
        if((mask&64)!=0)line(r,13,t,13,t+3,WHITE);
    }
    private void line(Runway r,double s,double t,double u,double v,int color){
        line(r,s,t,0,u,v,0,color);
    }
    private void line(Runway r,double s,double t,double h,double u,double v,double w,int color){
        double x0=r.start().getX()+.5-x,z0=r.start().getZ()+.5-z;
        float ax=(float)(x0+s*r.dx()-t*r.dz()),az=(float)(z0+s*r.dz()+t*r.dx());
        float bx=(float)(x0+u*r.dx()-v*r.dz()),bz=(float)(z0+u*r.dz()+v*r.dx());
        float dx=bx-ax,dy=(float)(w-h),dz=bz-az;
        float m=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
        if(m>0)lines.add(new Line(ax,(float)h,az,bx,(float)w,bz,dx/m,dy/m,dz/m,color));
    }
    private void finish(){
        if(lines.isEmpty())return;
        AABB bounds=null;
        for(var l:lines){
            var span=new AABB(l.x,l.y,l.z,l.u,l.v,l.w);
            bounds=bounds==null?span:bounds.minmax(span);
        }
        sections.add(new Section(bounds.move(x,y,z).inflate(.5),lines.toArray(Line[]::new)));
        lines.clear();
    }
    void render(PoseStack poses,VertexConsumer out,Vec3 camera,Frustum frustum,boolean lit){
        poses.pushPose();
        poses.translate(x-camera.x,y-camera.y,z-camera.z);
        var pose=poses.last();
        for(int i=0;i<sections.size();i++){
            var group=sections.get(i);
            if(!frustum.isVisible(group.bounds))continue;
            for(var l:group.strokes){
                // In the lit view, give the glide slope and holding arc the
                // same width as the centre line. Keep clearance edges lighter.
                int color=lit && l.color==SKY?B:l.color;
                out.addVertex(pose,l.x,l.y,l.z).setColor(color).setNormal(pose,l.nx,l.ny,l.nz);
                out.addVertex(pose,l.u,l.v,l.w).setColor(color).setNormal(pose,l.nx,l.ny,l.nz);
            }
        }
        poses.popPose();
    }
}
