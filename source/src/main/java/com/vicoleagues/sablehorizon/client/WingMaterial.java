package com.vicoleagues.sablehorizon.client;

import com.simibubi.create.content.decoration.copycat.FilteredBlockAndTintGetter;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/** A material is sampled once at chunk build time. Preserve the source model's
 * face-specific UVs, including Create CT coordinates, through the hinge cut. */
final class WingMaterial {
    private final BlockState state;
    private final BlockPos pos;
    private final BlockAndTintGetter view;
    private final BakedModel model;
    private final ModelData data;
    private final RandomSource random;
    private final Face[] faces=new Face[6];
    final RenderType layer;

    WingMaterial(BlockAndTintGetter world,BlockPos at,BlockState panel,BlockState material){
        this.state=material;
        this.pos=at;
        this.view=new SkinView(world,at,panel,material);
        model=Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        data=model.getModelData(view,pos,state,ModelData.EMPTY);
        random=RandomSource.create(state.getSeed(pos));
        var layers=model.getRenderTypes(state,random,data);
        layer=layers.contains(RenderType.translucent())?RenderType.translucent()
                :layers.contains(RenderType.cutoutMipped())?RenderType.cutoutMipped()
                :layers.contains(RenderType.cutout())?RenderType.cutout():RenderType.solid();
    }

    /** Include the mate and matching adjacent stacks in side-face CT queries.
     * A separate wing overhead must not leak into the sampled material. */
    private static final class SkinView extends FilteredBlockAndTintGetter {
        private final BlockAndTintGetter world;
        private final BlockPos origin;
        private final BlockState panel,material;
        private final Direction.Axis normal;
        private final int step;
        SkinView(BlockAndTintGetter world,BlockPos pos,BlockState panel,BlockState material){
            super(world,p->true);
            this.world=world;this.origin=pos;this.panel=panel;this.material=material;
            this.step=AirframeBlock.layer(world,pos,panel);
            this.normal=((AirframeBlock)panel.getBlock()).kind==AirframeBlock.Kind.RUDDER?
                    panel.getValue(AirframeBlock.FACING).getClockWise().getAxis():Direction.Axis.Y;
        }
        @Override public BlockState getBlockState(BlockPos p){
            if(origin.equals(p))return material;
            var actual=world.getBlockState(p);
            boolean sameHeight=p.get(normal)==origin.get(normal);
            if(sameHeight && ((AirframeBlock)panel.getBlock()).kind.stackable()){
                // Connected textures follow the exposed skin over a shoulder.
                // A lower sheet samples the lower material and vice versa.
                if(!AirframeBlock.joins(panel,actual) && step!=0){
                    var mate=p.above(step);
                    var neighbour=world.getBlockState(mate);
                    if(AirframeBlock.joins(panel,neighbour) && AirframeBlock.layer(world,mate,neighbour)==0){
                        p=mate;actual=neighbour;
                    }
                }
                if(AirframeBlock.joins(panel,actual)){
                    int other=AirframeBlock.layer(world,p,actual);
                    if(step!=0 && other==-step)return Blocks.AIR.defaultBlockState();
                }
            }else if(actual.getBlock() instanceof AirframeBlock){
                int other=AirframeBlock.layer(world,p,actual);
                if(sameHeight?other!=step:step==0 || p.getY()!=origin.getY()+step || other!=-step)
                    return Blocks.AIR.defaultBlockState();
            }
            if(!(actual.getBlock() instanceof AirframeBlock))return actual;
            if(!AirframeBlock.joins(panel,actual))return Blocks.AIR.defaultBlockState();
            var next=world.getModelData(p).get(AirframeBlock.Marker.LOOK);
            return next!=null && next.skin==material?material:Blocks.AIR.defaultBlockState();
        }
        @Override public ModelData getModelData(BlockPos pos){return ModelData.EMPTY;}
    }

    BakedQuad coat(BakedQuad target){
        Direction dir=target.getDirection();
        var face=faces[dir.ordinal()];
        if(face==null)face=faces[dir.ordinal()]=face(dir);
        int[] v=target.getVertices().clone();
        for(int i=0;i<4;i++){
            int off=i*8;
            float a=component(v,off,face.a), b=component(v,off,face.b);
            v[off+3]=face.color;
            v[off+4]=Float.floatToRawIntBits(face.uv(0,a,b));
            v[off+5]=Float.floatToRawIntBits(face.uv(1,a,b));
        }
        return new BakedQuad(v,-1,dir,face.sprite,true,false);
    }
    private Face face(Direction side){
        for(int pass=0;pass<2;pass++){
            random.setSeed(state.getSeed(pos));
            List<BakedQuad> list=model.getQuads(state,pass==0?side:null,random,data,layer);
            for(var q:list){
                if(q.getDirection()!=side || q.getVertices().length!=32)continue;
                int color=q.isTinted()?Minecraft.getInstance().getBlockColors().getColor(state,view,pos,q.getTintIndex()):-1;
                var face=new Face(side,q.getSprite(),color);
                if(face.read(q))return face;
            }
        }
        // A model without a full face still has a usable particle texture.
        return new Face(side,model.getParticleIcon(data),-1);
    }
    private static float component(int[] v,int offset,int coord){
        return Math.clamp(Float.intBitsToFloat(v[offset+coord]),0,1);
    }
    private static final class Face {
        final int a,b,color;
        final TextureAtlasSprite sprite;
        final float[] uv=new float[8];
        Face(Direction side,TextureAtlasSprite texture,int rgb){
            a=side.getAxis()==Direction.Axis.X?2:0;
            b=side.getAxis()==Direction.Axis.Y?2:1;
            color=0xff000000|(rgb&255)<<16|(rgb&0xff00)|(rgb>>>16&255);
            sprite=texture;
            for(int i=0;i<4;i++){
                uv[2*i]=sprite.getU((i&1)==0?.001f:.999f);
                uv[2*i+1]=sprite.getV((i&2)==0?.999f:.001f);
            }
        }
        boolean read(BakedQuad quad){
            int found=0;
            int[] v=quad.getVertices();
            for(int i=0;i<32;i+=8){
                float x=component(v,i,a),y=component(v,i,b);
                if((x>.002 && x<.998) || (y>.002 && y<.998))return false;
                int j=(x>.5?1:0)|(y>.5?2:0);
                found|=1<<j;
                uv[2*j]=Float.intBitsToFloat(v[i+4]);uv[2*j+1]=Float.intBitsToFloat(v[i+5]);
            }
            return found==15;
        }
        float uv(int k,float x,float y){
            float low=uv[k]+x*(uv[k+2]-uv[k]), high=uv[k+4]+x*(uv[k+6]-uv[k+4]);
            return low+y*(high-low);
        }
    }
}
