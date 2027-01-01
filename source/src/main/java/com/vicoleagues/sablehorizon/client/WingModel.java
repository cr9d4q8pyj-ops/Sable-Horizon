package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** A joined wing is built by the chunk compiler. Only the last row of
 * controls on an assembled vehicle is submitted to the dynamic renderer. */
final class WingModel extends BakedModelWrapper<BakedModel> {
    // The template bit field lives in the tint slot only until baking. See tools/wing_panels.py.
    static final int FRONT=1,IN_FRONT=2,END=4,IN_BACK=8,PORT=16,STARBOARD=32,MOVING=64,
            SKIN=128,TRAIL=256,BRIDGE=512,FREE_LEFT=1024,FREE_RIGHT=2048,DYNAMIC=4096,SEAL_LEFT=8192,SEAL_RIGHT=16384,
            SINGLE=32768,LOWER=65536,UPPER=131072,COVER_FRONT=262144,COVER_BACK=524288,
            RISE_FRONT=1048576,DIP_FRONT=2097152,RISE_BACK=4194304,DIP_BACK=8388608;
    private static final ModelProperty<Mesh> MESH=new ModelProperty<>();
    private final Kind kind;
    private final Direction face,left,right;
    private final List<Piece> pieces=new ArrayList<>();
    private final Map<Long,Mesh> plain=new ConcurrentHashMap<>();
    private final WingProfile.Paint paint;
    private final Map<Long,List<Piece>> patterns=new ConcurrentHashMap<>();
    private final Mesh open;

    static void install(ModelEvent.ModifyBakingResult event){
        for(Kind kind:Kind.values()){
            if(kind==Kind.GEAR)continue;
            for(AirframeBlock block:List.of(CockpitContent.part(kind),CockpitContent.copycat(kind)))
                for(var state:block.getStateDefinition().getPossibleStates())
                    event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                            (key,original)->new WingModel(original,state));
        }
    }

    record Piece(int required,boolean moves,boolean skin,BakedQuad quad){}
    record Blade(Kind kind,Direction face,List<BakedQuad> quads,RenderType layer,
                 List<BakedQuad> upper,RenderType upperLayer) implements AirframeBlock.MovingMesh {
        boolean paired(){return !upper.isEmpty();}
    }
    private record Mesh(List<BakedQuad> solid,List<BakedQuad> coated,List<BakedQuad> all,
                        RenderType layer,ChunkRenderTypeSet layers,Blade blade){}

    private WingModel(BakedModel original,BlockState state){
        super(original);
        kind=((AirframeBlock)state.getBlock()).kind;
        face=state.getValue(AirframeBlock.FACING);
        left=kind==Kind.RUDDER?Direction.DOWN:face.getCounterClockWise();
        right=left.getOpposite();
        var sprites=new java.util.HashMap<String,net.minecraft.client.renderer.texture.TextureAtlasSprite>();
        for(var q:original.getQuads(state,null,RandomSource.create(42),ModelData.EMPTY,null)){
            int flags=Math.max(0,q.getTintIndex());
            var base=new BakedQuad(q.getVertices(),-1,q.getDirection(),q.getSprite(),q.isShade(),false);
            var path=q.getSprite().contents().name().getPath();
            if(path.startsWith("block/wing_"))sprites.put(path.substring("block/wing_".length()),q.getSprite());
            pieces.add(new Piece(flags&~(MOVING|SKIN),(flags&MOVING)!=0,(flags&SKIN)!=0,base));
        }
        paint=WingProfile.Paint.from(sprites,kind,((AirframeBlock)state.getBlock()).copycat);
        open=compose(0,SINGLE|FRONT|END|PORT|STARBOARD|(kind.movable()?TRAIL:0)|FREE_LEFT|FREE_RIGHT|SEAL_LEFT|SEAL_RIGHT,null,null);
    }

    // Cache the upper leaf in its lower partner's coordinates. Apply the
    // material beforehand, while the vertices still have their local UVs.
    private static BakedQuad raised(BakedQuad quad){
        int[] v=quad.getVertices().clone();
        for(int i=1;i<v.length;i+=8)v[i]=Float.floatToRawIntBits(Float.intBitsToFloat(v[i])+1);
        return new BakedQuad(v,-1,quad.getDirection(),quad.getSprite(),quad.isShade(),false);
    }
    private List<Piece> pattern(int grid,int flags,boolean coated){
        if(paint==null)return pieces;
        if(!coated)return WingProfile.build(grid,flags,face,paint);
        // Copycats reuse the unpainted pattern. Never cache a world, a biome
        // tint, or a connected-texture choice from a neighbouring block.
        long key=((long)grid<<32)|flags;
        var cached=patterns.get(key);
        if(cached!=null)return cached;
        var fresh=List.copyOf(WingProfile.build(grid,flags,face,paint));
        if(patterns.size()<96)patterns.putIfAbsent(key,fresh);
        return fresh;
    }
    private Mesh compose(int grid,int flags,WingMaterial material,WingMaterial above){
        var solid=new ArrayList<BakedQuad>();
        var coated=new ArrayList<BakedQuad>();
        var moving=new ArrayList<BakedQuad>();
        boolean dynamic=(flags&DYNAMIC)!=0;
        var upper=dynamic && (flags&LOWER)!=0?new ArrayList<BakedQuad>():null;
        int upperFlags=(flags&~LOWER)|UPPER;
        RenderType layer=material==null?RenderType.solid():material.layer;
        for(var piece:pattern(grid,flags,material!=null || above!=null)){
            if(piece.moves && dynamic){
                if((flags&UPPER)!=0)continue;
                if(upper!=null && (piece.required&upperFlags)==piece.required){
                    upper.add(raised(piece.skin && above!=null?above.coat(piece.quad):piece.quad));
                    continue;
                }
            }
            if((piece.required&flags)!=piece.required)continue;
            boolean paint=piece.skin && material!=null;
            var quad=paint?material.coat(piece.quad):piece.quad;
            if(piece.moves && dynamic)moving.add(quad);
            else if(paint && layer!=RenderType.solid())coated.add(quad);
            else solid.add(quad);
        }
        var base=List.copyOf(solid);
        var extra=List.copyOf(coated);
        solid.addAll(extra);
        var layers=extra.isEmpty()?ChunkRenderTypeSet.of(RenderType.solid()):ChunkRenderTypeSet.of(RenderType.solid(),layer);
        var blade=moving.isEmpty()?null:new Blade(kind,face,List.copyOf(moving),layer,
                upper==null?List.of():List.copyOf(upper),above==null?RenderType.solid():above.layer);
        return new Mesh(base,extra,extra.isEmpty()?base:List.copyOf(solid),layer,layers,blade);
    }

    private boolean same(BlockState state){
        return state.getBlock() instanceof AirframeBlock b && b.kind==kind && state.getValue(AirframeBlock.FACING)==face;
    }
    // The two layers have one continuous hinge, even where only one of
    // them runs into another row. Only the rearmost row is allowed to move.
    private boolean bridge(BlockAndTintGetter world,BlockPos pos,BlockState behind,int step){
        return same(behind) || step!=0 && same(world.getBlockState(pos.above(step)));
    }
    private static BlockState skinAt(BlockAndTintGetter world,BlockPos pos,BlockState state){
        if(!(state.getBlock() instanceof AirframeBlock part) || !part.copycat)return null;
        var other=world.getModelData(pos).get(Marker.LOOK);
        return other==null?null:other.skin;
    }
    private boolean projected(BlockAndTintGetter world,BlockPos pos,BlockState self,int step,boolean front){
        var other=world.getBlockState(pos);
        if(!AirframeBlock.joins(self,other) && step!=0)other=world.getBlockState(pos.above(step));
        return AirframeBlock.joins(self,other) && (!front || !((AirframeBlock)other.getBlock()).kind.movable());
    }
    // A step in the leading edge, a different skin or an adjacent hinge
    // can expose a side wall. Only a break in the hinge itself needs caps.
    private int edge(BlockAndTintGetter world,BlockPos pos,BlockState state,int flags,int step,
                     BlockState skin,BlockState mateSkin,int wall,int cap){
        int exposed=wall|((flags&TRAIL)!=0?cap:0);
        if(paint!=null && kind==Kind.WING && !same(state) && step!=0){
            var mate=pos.above(step);
            var other=world.getBlockState(mate);
            if(same(other) && AirframeBlock.layer(world,mate,other)==0){
                pos=mate;state=other;
            }
        }
        if(!same(state))return exposed;
        int adjacent=AirframeBlock.layer(world,pos,state);
        if(adjacent!=step){
            // At a change of thickness keep the exposed rib of a staggered
            // leading/trailing edge. Matching contours need no facing walls.
            if(paint==null || kind!=Kind.WING || step*adjacent!=0)return exposed;
            if(projected(world,pos.relative(face),state,adjacent,true)!=((flags&IN_FRONT)!=0)
                    || projected(world,pos.relative(face.getOpposite()),state,adjacent,false)!=((flags&IN_BACK)!=0))
                return exposed;
            return 0;
        }
        var back=pos.relative(face.getOpposite());
        var behind=world.getBlockState(back);
        if(kind.movable() ? bridge(world,back,behind,step)!=((flags&BRIDGE)!=0)
                : AirframeBlock.joins(state,behind)!=((flags&IN_BACK)!=0))return exposed;
        if(skinAt(world,pos,state)!=skin || AirframeBlock.joins(state,world.getBlockState(pos.relative(face)))
                !=((flags&IN_FRONT)!=0))return wall;
        if(step!=0){
            var mate=pos.above(step);
            if(skinAt(world,mate,world.getBlockState(mate))!=mateSkin)return wall;
        }
        return 0;
    }
    @Override public ModelData getModelData(BlockAndTintGetter world,BlockPos pos,BlockState state,ModelData data){
        var look=data.get(Marker.LOOK);
        if(look==null)look=world.getModelData(pos).get(Marker.LOOK);
        int step=AirframeBlock.layer(world,pos,state);
        var fore=pos.relative(face);
        var front=world.getBlockState(fore);
        var back=pos.relative(face.getOpposite());
        var behind=world.getBlockState(back);
        var lpos=pos.relative(left);
        var rpos=pos.relative(right);
        var l=world.getBlockState(lpos);
        var r=world.getBlockState(rpos);
        int flags=AirframeBlock.joins(state,front)?IN_FRONT:FRONT;
        flags|=AirframeBlock.joins(state,behind)?IN_BACK:END;
        if(!AirframeBlock.joins(state,l))flags|=PORT;
        if(!AirframeBlock.joins(state,r))flags|=STARBOARD;
        if(kind.movable()){
            if(bridge(world,back,behind,step)){
                flags|=BRIDGE;
            }else {
                flags|=TRAIL;
                var owner=step==-1?world.getModelData(pos.below()).get(Marker.LOOK):look;
                if(owner!=null && owner.assembled)flags|=DYNAMIC;
            }
        }
        int grid=paint==null?0:WingProfile.sampleGrid(world,pos,state,step);
        if(kind.stackable()){
            flags|=step==1?LOWER:step==-1?UPPER:SINGLE;
            if(paint!=null){
                // Project a single neighbour onto both stacked halves. A free
                // moving blade in front of a fixed panel still needs an end wall.
                if((grid&0x30)!=0)flags=(flags&~FRONT)|IN_FRONT;
                if((grid&0xc0)!=0)flags=(flags&~END)|IN_BACK;
                if(kind==Kind.WING && (flags&IN_FRONT)!=0){
                    var frontPanel=AirframeBlock.joins(state,front)?front:world.getBlockState(fore.above(step));
                    if(frontPanel.getBlock() instanceof AirframeBlock part && part.kind.movable())
                        flags=(flags&~IN_FRONT)|FRONT;
                }
            }else{
                // Seal both elevations at a step. A narrow fairing on the
                // single sheet laps onto the thicker neighbour's shoulder.
                if((flags&IN_FRONT)!=0){
                    int ahead=AirframeBlock.layer(world,fore,front);
                    if(ahead!=step){
                        flags|=COVER_FRONT;
                        if(step==0)flags|=ahead>0?RISE_FRONT:DIP_FRONT;
                    }
                }
                if((flags&(kind==Kind.WING?IN_BACK:BRIDGE))!=0){
                    int aft=AirframeBlock.layer(world,back,behind);
                    if(aft!=step || (flags&IN_BACK)==0){
                        flags|=COVER_BACK;
                        if(step==0)flags|=aft>0?RISE_BACK:DIP_BACK;
                    }
                }
            }
        }
        var skin=look==null?null:look.skin;
        BlockState mateSkin=null;
        WingMaterial above=null;
        if(step!=0){
            var mate=pos.above(step);
            var panel=world.getBlockState(mate);
            mateSkin=skinAt(world,mate,panel);
            if(step==1 && (flags&DYNAMIC)!=0 && mateSkin!=null)above=new WingMaterial(world,mate,panel,mateSkin);
        }
        flags|=edge(world,lpos,l,flags,step,skin,mateSkin,SEAL_LEFT,FREE_LEFT);
        flags|=edge(world,rpos,r,flags,step,skin,mateSkin,SEAL_RIGHT,FREE_RIGHT);
        Mesh mesh;
        if(skin==null && above==null){
            long key=((long)grid<<32)|flags;
            mesh=plain.get(key);
            if(mesh==null){
                mesh=compose(grid,flags,null,null);
                if(plain.size()<192)plain.putIfAbsent(key,mesh);
            }
        }else mesh=compose(grid,flags,skin==null?null:new WingMaterial(world,pos,state,skin),above);
        if(look!=null)look.blade=mesh.blade;
        return data.derive().with(MESH,mesh).build();
    }
    private Mesh mesh(ModelData data){
        var result=data.get(MESH);
        return result==null?open:result;
    }
    @Override public ChunkRenderTypeSet getRenderTypes(BlockState state,RandomSource random,ModelData data){
        return mesh(data).layers;
    }
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random){
        return side==null?open.all:List.of();
    }
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType type){
        if(side!=null)return List.of();
        Mesh mesh=mesh(data);
        if(type==null)return mesh.all;
        if(type==RenderType.solid())return mesh.solid;
        return type==mesh.layer?mesh.coated:List.of();
    }
}
