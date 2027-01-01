package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import static com.vicoleagues.sablehorizon.client.WingModel.*;

/** Chunk compiler only. Coordinates in sixteenths: x along the span, z nose to tail.
 * A double panel meets a single halfway between their axes, on both skins.
 * The same height field is used for the rib, metalwork and moving blade. */
final class WingProfile {
    record Paint(TextureAtlasSprite body,TextureAtlasSprite nose,TextureAtlasSprite side,TextureAtlasSprite rib,
                 TextureAtlasSprite stack,TextureAtlasSprite joint,TextureAtlasSprite brass,
                 TextureAtlasSprite flap,TextureAtlasSprite heavy) {
        static Paint from(Map<String,TextureAtlasSprite> sprites,Kind kind,boolean copycat){
            if(!kind.stackable())return null;
            var p=new Paint(sprites.get(copycat?"primer":"ivory"),sprites.get(kind.id+"_edge"),
                    sprites.get("cheek"),sprites.get("stack_rib"),sprites.get("stack_"+kind.id),
                    sprites.get("hinge"),sprites.get("brass"),sprites.get("aileron_blade"),sprites.get("stack_flap"));
            if(p.body==null || p.nose==null || p.side==null || p.rib==null || p.stack==null)return null;
            if(kind==Kind.AILERON && (p.joint==null || p.brass==null || p.flap==null || p.heavy==null))return null;
            return p;
        }
    }

    // A paired block may border a single at either elevation. Both halves
    // must suppress the leading/trailing cap even on the unoccupied level.
    private static final int VOID=2;
    private static int sample(BlockAndTintGetter world,BlockPos p,BlockState self,int step){
        var state=world.getBlockState(p);
        int shift=0;
        if(!AirframeBlock.joins(self,state)){
            if(step==0)return VOID;
            p=p.above(step);shift=step*2;
            state=world.getBlockState(p);
            if(!AirframeBlock.joins(self,state))return VOID;
        }
        var b=(AirframeBlock)state.getBlock();
        if(!b.kind.stackable())return VOID;
        int delta=AirframeBlock.layer(world,p,state)+shift-step;
        return Math.abs(delta)>1?VOID:delta;
    }

    // Four edge midpoints + four corners in local order. An isolated
    // diagonal cannot pull a disconnected wing tip into a raised shoulder.
    private static int corner(int a,int b,int diagonal){
        if(a==VOID && b==VOID)return 0;
        return Integer.signum((a==VOID?0:a)+(b==VOID?0:b)+(diagonal==VOID?0:diagonal));
    }
    private static int encode(int delta,int index){
        return (delta==VOID?0:delta&3)<<(2*index);
    }
    static int sampleGrid(BlockAndTintGetter w,BlockPos pos,BlockState self,int step){
        var f=self.getValue(AirframeBlock.FACING);
        var left=f.getCounterClockWise();
        var right=left.getOpposite();
        var nose=pos.relative(f);
        var rear=pos.relative(f.getOpposite());
        int a=sample(w,nose,self,step),b=sample(w,rear,self,step);
        int l=sample(w,pos.relative(left),self,step),r=sample(w,pos.relative(right),self,step);
        int grid=encode(l,0)|encode(r,1)|encode(a,2)|encode(b,3);
        grid|=encode(corner(l,a,sample(w,nose.relative(left),self,step)),4);
        grid|=encode(corner(r,a,sample(w,nose.relative(right),self,step)),5);
        grid|=encode(corner(l,b,sample(w,rear.relative(left),self,step)),6);
        grid|=encode(corner(r,b,sample(w,rear.relative(right),self,step)),7);
        return grid;
    }

    private final int grid,flags,half;
    private final float center;
    private final boolean stacked,trail;
    private final Direction face,span;
    private final Paint paint;
    private final List<Piece> output;
    private WingProfile(int grid,int flags,int half,Direction face,Paint paint,List<Piece> output){
        this.grid=grid;this.flags=flags;this.half=half;
        this.face=face;this.paint=paint;this.output=output;
        span=face.getClockWise();
        center=half==UPPER?0:half==LOWER?16:8;
        stacked=half!=SINGLE;
        trail=(flags&TRAIL)!=0;
    }
    static List<Piece> build(int grid,int flags,Direction face,Paint paint){
        var out=new ArrayList<Piece>();
        int half=flags&(SINGLE|UPPER|LOWER);
        new WingProfile(grid,flags,half,face,paint,out).build(false);
        if((flags&(DYNAMIC|LOWER|TRAIL))==(DYNAMIC|LOWER|TRAIL))
            new WingProfile(grid,flags,UPPER,face,paint,out).build(true);
        return out;
    }
    private int offset(int index){return grid<<(30-index*2)>>30;}
    // Interpolate from a central flat ridge to each shared edge and corner.
    // Where the depthwise profile changes at a hinge, keep the shaft rigid.
    static float shift(int grid,float x,float z){
        int i=x<8?0:1,j=z<8?0:1;
        float u=Math.max(0,Math.abs(x-8)-2)/6f, v=Math.max(0,Math.abs(z-8)-3)/5f;
        int side=grid<<(30-2*i)>>30;
        int end=grid<<(26-2*j)>>30;
        int corner=grid<<(22-2*i-4*j)>>30;
        return side*u*(1-v)+end*v*(1-u)+corner*u*v;
    }
    private float height(float x,float z,float sign,float thin,float thick){
        float h=grid==0?0:shift(grid,x,z);
        float mix=stacked?1-Math.abs(h)*.5f:Math.abs(h)*.5f;
        return center+4*h+sign*(thin+(thick-thin)*mix);
    }
    private boolean has(int mask){return (flags&mask)!=0;}
    private boolean capL(){return has(FREE_LEFT);}
    private boolean capR(){return has(FREE_RIGHT);}

    private void build(boolean movingOnly){
        if(!movingOnly){
            if(has(FRONT)){
                strip(0,1.5f,1.12f,3.35f,2.05f,5.5f,stacked?paint.stack:paint.nose,true,false,false);
                strip(1.5f,4,2.05f,5.5f,2.25f,6,stacked?paint.stack:paint.nose,false,false,false);
            }else strip(0,4,2.25f,6,2.25f,6,paint.body,false,false,false);
            if(!trail){
                if(has(END)){
                    strip(4,10.75f,2.25f,6,2.25f,6,paint.body,false,false,false);
                    strip(10.75f,14.5f,2.25f,6,1.36f,3.4f,stacked?paint.stack:paint.nose,false,false,false);
                    strip(14.5f,16,1.36f,3.4f,.65f,1.4f,stacked?paint.stack:paint.nose,false,true,false);
                }else{
                    if(grid==0)strip(4,16,2.25f,6,2.25f,6,paint.body,false,false,false);
                    else {
                        strip(4,11,2.25f,6,2.25f,6,paint.body,false,false,false);
                        strip(11,16,2.25f,6,2.25f,6,paint.body,false,false,false);
                    }
                }
                return;
            }
            // The recessed spar, graphite hinge barrel and its two small
            // bearing collars remain in the chunk mesh even in flight.
            strip(4,4.55f,2.25f,6,1.92f,4.1f,paint.body,false,true,false);
            fitting(0,16,4.5f,6.75f,1.7f,3.75f,paint.joint,capL(),capR());
            fitting(1.6f,3.2f,4.48f,6.82f,1.91f,3.96f,paint.brass,true,true);
            fitting(12.8f,14.4f,4.48f,6.82f,1.91f,3.96f,paint.brass,true,true);
            if(capL())fitting(.04f,.54f,4.43f,6.89f,2,4.06f,paint.brass,true,true);
            if(capR())fitting(15.46f,15.96f,4.43f,6.89f,2,4.06f,paint.brass,true,true);
        }
        if(has(DYNAMIC) && half==UPPER && !movingOnly)return;
        var surface=stacked?paint.heavy:paint.flap;
        strip(5.76f,10.6f,1.48f,3.24f,1.45f,2.85f,surface,true,false,true);
        strip(10.6f,14.2f,1.45f,2.85f,1.02f,1.75f,surface,false,false,true);
        strip(14.2f,16,1.02f,1.75f,.62f,.95f,surface,false,true,true);
    }

    private void fitting(float a,float b,float f,float t,float h,float k,TextureAtlasSprite sprite,boolean left,boolean right){
        // The shaft follows exactly the same span stations as the flap.
        if(a==0 && b==16 && grid!=0){
            panel(a,6,f,t,h,k,h,k,sprite,false,true,left,false,false,false);
            panel(6,10,f,t,h,k,h,k,sprite,false,true,false,false,false,false);
            panel(10,b,f,t,h,k,h,k,sprite,false,true,false,right,false,false);
        }else panel(a,b,f,t,h,k,h,k,sprite,false,true,left,right,false,false);
    }
    private void strip(float f,float t,float h,float k,float endH,float endK,TextureAtlasSprite sprite,
                       boolean front,boolean back,boolean blade){
        boolean left=blade?capL():has(SEAL_LEFT), right=blade?capR():has(SEAL_RIGHT);
        float start=blade && left?.12f:0, end=blade && right?15.88f:16;
        float a=start;
        if(offset(0)!=0 || offset(4)!=0 || offset(6)!=0){
            panel(a,6,f,t,h,k,endH,endK,sprite,front,back,left,false,true,blade);
            a=6;left=false;
        }
        if(offset(1)!=0 || offset(5)!=0 || offset(7)!=0){
            panel(a,10,f,t,h,k,endH,endK,sprite,front,back,left,false,true,blade);
            a=10;left=false;
        }
        panel(a,end,f,t,h,k,endH,endK,sprite,front,back,left,right,true,blade);
    }

    private void panel(float a,float b,float f,float t,float h,float k,float endH,float endK,TextureAtlasSprite sprite,
                       boolean front,boolean back,boolean left,boolean right,boolean skin,boolean moves){
        float top=half==LOWER?0:1, bottom=half==UPPER?0:-1;
        var al=point(a,f,top,h,k);var ar=point(b,f,top,h,k);
        var bl=point(a,t,top,endH,endK);var br=point(b,t,top,endH,endK);
        var cl=point(a,f,bottom,h,k);var cr=point(b,f,bottom,h,k);
        var dl=point(a,t,bottom,endH,endK);var dr=point(b,t,bottom,endH,endK);
        var wall=skin?(stacked?paint.rib:paint.side):sprite;
        if(top!=0)quad(Direction.UP,sprite,al,bl,br,ar,skin,moves);
        if(bottom!=0)quad(Direction.DOWN,sprite,dl,cl,cr,dr,skin,moves);
        if(left)quad(span.getOpposite(),wall,al,cl,dl,bl,skin,moves);
        if(right)quad(span,wall,br,dr,cr,ar,skin,moves);
        if(front)quad(face,wall,ar,cr,cl,al,skin,moves);
        if(back)quad(face.getOpposite(),wall,bl,dl,dr,br,skin,moves);
    }
    private record Point(float x,float y,float z){}
    private Point point(float x,float z,float sign,float thin,float thick){
        return new Point(x,height(x,z,sign,thin,thick),z);
    }
    private int bits(float x){return Float.floatToRawIntBits(x);}
    private void quad(Direction dir,TextureAtlasSprite sprite,Point a,Point b,Point c,Point d,boolean skin,boolean moves){
        boolean deck=dir.getAxis()==Direction.Axis.Y;
        int[] v=new int[32];
        vertex(v,0,a,dir,sprite,deck && skin,0,0);
        vertex(v,8,b,dir,sprite,deck && skin,0,1);
        vertex(v,16,c,dir,sprite,deck && skin,1,1);
        vertex(v,24,d,dir,sprite,deck && skin,1,0);
        net.neoforged.neoforge.client.ClientHooks.fillNormal(v,dir);
        output.add(new Piece(half,moves,skin,new BakedQuad(v,-1,dir,sprite,true,false)));
    }
    private void vertex(int[] v,int i,Point p,Direction dir,TextureAtlasSprite sprite,boolean topSkin,int u,int t){
        v[i]=bits(.5f+(span.getStepX()*(p.x-8)-face.getStepX()*(p.z-8))/16);
        v[i+1]=bits(p.y/16);
        v[i+2]=bits(.5f+(span.getStepZ()*(p.x-8)-face.getStepZ()*(p.z-8))/16);
        v[i+3]=-1;
        float s=topSkin?p.x/16:u;
        float z=topSkin?(dir==Direction.DOWN?1-p.z/16:p.z/16):stacked && dir.getAxis()!=Direction.Axis.Y?
                (half==LOWER?.5f:0)+t*.5f:t;
        v[i+4]=bits(sprite.getU(.001f+.998f*s));
        v[i+5]=bits(sprite.getV(.001f+.998f*z));
    }
}
