package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import com.vicoleagues.sablehorizon.aero.GearSize;
import com.vicoleagues.sablehorizon.aero.LandingGearBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Bake only one mesh per size and heading. Tint slots in the template mark
 * the steering head, fork and tyre. Static meshes keep all three groups. */
final class GearModel extends BakedModelWrapper<BakedModel> {
    record Wheel(Direction face,GearSize size,List<BakedQuad> swivel,List<BakedQuad> fork,List<BakedQuad> tyre)
            implements AirframeBlock.MovingMesh {}
    private final List<BakedQuad> complete,mount;
    private final Wheel wheel;

    static void install(ModelEvent.ModifyBakingResult event){
        var gear=CockpitContent.part(AirframeBlock.Kind.GEAR);
        for(var state:gear.getStateDefinition().getPossibleStates())
            event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                    (key,original)->new GearModel(original,state));
    }
    private GearModel(BakedModel original,BlockState state){
        super(original);
        var all=new ArrayList<BakedQuad>();
        var fixed=new ArrayList<BakedQuad>();
        var swivel=new ArrayList<BakedQuad>();
        var fork=new ArrayList<BakedQuad>();
        var tyre=new ArrayList<BakedQuad>();
        for(var q:original.getQuads(state,null,RandomSource.create(42),ModelData.EMPTY,null)){
            int group=q.getTintIndex();
            var plain=group<0?q:new BakedQuad(q.getVertices(),-1,q.getDirection(),q.getSprite(),q.isShade(),false);
            all.add(plain);
            (group==1?fork:group==2?tyre:group==3?swivel:fixed).add(plain);
        }
        complete=List.copyOf(all);
        mount=List.copyOf(fixed);
        wheel=new Wheel(state.getValue(AirframeBlock.FACING),state.getValue(LandingGearBlock.SIZE),
                List.copyOf(swivel),List.copyOf(fork),List.copyOf(tyre));
    }
    @Override public ModelData getModelData(BlockAndTintGetter world,BlockPos pos,BlockState state,ModelData data){
        var look=data.get(Marker.LOOK);
        if(look==null){
            look=world.getModelData(pos).get(Marker.LOOK);
            if(look==null)return data;
            data=data.derive().with(Marker.LOOK,look).build();
        }
        look.blade=look.assembled?wheel:null;
        return data;
    }
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random){
        return side==null?complete:List.of();
    }
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType type){
        if(side!=null)return List.of();
        var look=data.get(Marker.LOOK);
        return look!=null && look.assembled?mount:complete;
    }
}
