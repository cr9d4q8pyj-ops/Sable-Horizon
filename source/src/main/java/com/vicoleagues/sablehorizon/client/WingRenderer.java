package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Pivot the actual, already textured trailing edge around the brass hinge.
 * No neighbour queries, model baking or material sampling on the draw path. */
final class WingRenderer implements BlockEntityRenderer<Marker> {
    private static final float[] TOP={1,1,1,1},BOTTOM={.5f,.5f,.5f,.5f},
            NORTH_SOUTH={.8f,.8f,.8f,.8f},EAST_WEST={.6f,.6f,.6f,.6f};
    private static float[] shade(Direction direction){
        return switch(direction){
            case UP -> TOP;
            case DOWN -> BOTTOM;
            case NORTH,SOUTH -> NORTH_SOUTH;
            case WEST,EAST -> EAST_WEST;
        };
    }
    private final int[] lights=new int[4];
    private final WeakHashMap<LevelPlot,Lookup> cabins=new WeakHashMap<>();
    WingRenderer(BlockEntityRendererProvider.Context context){}

    // Some Sable backends submit every visible plot's block entities without
    // checking each transformed tile. Cache the camera planes on the render thread.
    private final Matrix4f view=new Matrix4f(),projection=new Matrix4f(),clip=new Matrix4f();
    private final FrustumIntersection frustum=new FrustumIntersection();
    private final Vector3f center=new Vector3f();
    private boolean visible(Matrix4f pose){
        var lens=RenderSystem.getProjectionMatrix();
        if(lens.m33()!=0)return true;
        var camera=RenderSystem.getModelViewMatrix();
        if(!projection.equals(lens) || !view.equals(camera)){
            view.set(camera);
            projection.set(lens);
            frustum.set(clip.set(lens).mul(camera),false);
        }
        pose.transformPosition(.5f,.72f,.5f,center);
        // Include the upper leaf (including the raised tip at full travel) when the
        // lower block owns the pair. Transform through the full body pose.
        float x=.625f*(Math.abs(pose.m00())+Math.abs(pose.m20()))+.88f*Math.abs(pose.m10());
        float y=.625f*(Math.abs(pose.m01())+Math.abs(pose.m21()))+.88f*Math.abs(pose.m11());
        float z=.625f*(Math.abs(pose.m02())+Math.abs(pose.m22()))+.88f*Math.abs(pose.m12());
        return frustum.testAab(center.x-x,center.y-y,center.z-z,center.x+x,center.y+y,center.z+z);
    }

    private static final class Lookup {
        WeakReference<BlockEntity> cab;
        long retry=Long.MIN_VALUE;
        BlockEntity find(LevelPlot plot,long tick){
            var cached=cab==null?null:cab.get();
            if(cached!=null && !cached.isRemoved())return cached;
            if(tick<retry)return null;
            retry=tick+10;
            for(var holder:plot.getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
                if(be instanceof CockpitControl && !be.isRemoved()){
                    cab=new WeakReference<>(be);
                    return be;
                }
            return null;
        }
    }
    BlockEntity cockpit(LevelPlot plot,long tick){
        return cabins.computeIfAbsent(plot,key->new Lookup()).find(plot,tick);
    }
    private float angle(Marker part,WingModel.Blade blade,float partial){
        var level=part.getLevel();
        if(level==null)return 0;
        var pos=part.getBlockPos();
        var container=SubLevelContainer.getContainer(level);
        if(container==null)return 0;
        var plot=container.getPlot(pos.getX()>>4,pos.getZ()>>4);
        if(plot==null)return 0;
        long tick=level.getGameTime();
        var be=cockpit(plot,tick);
        if(!(be instanceof CockpitControl control) || !control.tuning().airplane())return 0;
        return control.airplane().surfaces().degrees(blade.kind(),blade.face(),pos,be.getBlockPos(),tick+(double)partial);
    }
    @Override public int getViewDistance(){return 384;}
    @Override public AABB getRenderBoundingBox(Marker marker){
        var pos=marker.getBlockPos();
        if(!(marker.blade() instanceof WingModel.Blade blade))return new AABB(pos);
        return new AABB(pos.getX()-.125,pos.getY()-.125,pos.getZ()-.125,
                pos.getX()+1.125,pos.getY()+(blade.paired()?1.6:1.125),pos.getZ()+1.125);
    }
    @Override public boolean shouldRender(Marker marker,Vec3 camera){
        return marker.blade()!=null && BlockEntityRenderer.super.shouldRender(marker,camera);
    }
    @Override public void render(Marker marker,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        if(!(marker.blade() instanceof WingModel.Blade blade))return;
        if(!visible(poses.last().pose()))return;
        float angle=angle(marker,blade,partial);
        boolean turn=Math.abs(angle)>.001f;
        if(turn){
            var face=blade.face();
            double x=.5+face.getStepX()*2.7/16,z=.5+face.getStepZ()*2.7/16;
            double y=blade.paired()?1:.5;
            poses.pushPose();
            poses.translate(x,y,z);
            if(blade.kind()==Kind.RUDDER)poses.mulPose(Axis.YP.rotationDegrees(angle));
            else {
                var hinge=face.getClockWise();
                poses.mulPose((hinge.getAxis()==Direction.Axis.X?Axis.XP:Axis.ZP)
                        .rotationDegrees(-angle*hinge.getAxisDirection().getStep()));
            }
            poses.translate(-x,-y,-z);
        }
        var vertices=buffers.getBuffer(blade.layer());
        lights[0]=lights[1]=lights[2]=lights[3]=light;
        var pose=poses.last();
        var quads=blade.quads();
        for(int i=0;i<quads.size();i++){
            var quad=quads.get(i);
            vertices.putBulkData(pose,quad,shade(quad.getDirection()),1,1,1,1,lights,overlay,true);
        }
        if(blade.paired()){
            if(blade.upperLayer()!=blade.layer())vertices=buffers.getBuffer(blade.upperLayer());
            var upper=blade.upper();
            for(int i=0;i<upper.size();i++){
                var quad=upper.get(i);
                vertices.putBulkData(pose,quad,shade(quad.getDirection()),1,1,1,1,lights,overlay,true);
            }
        }
        if(turn)poses.popPose();
    }
}
