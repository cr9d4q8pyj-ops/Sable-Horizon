package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Marker;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

/** Client-only odometry. One terrain sample per visible wheel and game tick.
 * No wheel tickers, packets, saved spin or level references. */
final class GearRenderer {
    private static final float[] SHADE={1,1,1,1};
    private final int[] lights=new int[4];
    private final WeakHashMap<Marker,Stroke> strokes=new WeakHashMap<>();
    private final Vector3d contact=new Vector3d(),forward=new Vector3d();
    private final BlockPos.MutableBlockPos probe=new BlockPos.MutableBlockPos();

    private final WingRenderer cabins;
    GearRenderer(WingRenderer cabins){this.cabins=cabins;}

    static final class Stroke {
        final Vector3d last=new Vector3d();
        long tick=Long.MIN_VALUE;
        double angle,step,previous,extension,speed,previousTurn,turn;
        boolean update(long now,double gap,double travel,double radius,Vector3d point,Vector3d heading){
            double next=gap>=-.11 && gap<travel?Math.max(0,gap):travel;
            boolean reset=tick==Long.MIN_VALUE || now<=tick || now-tick>3 || last.distanceSquared(point)>16*(now-tick)*(now-tick);
            previous=reset?next:extension;
            extension=next;
            if(reset){
                step=speed=turn=0;
            }else{
                // Interpolate one tick, including after a short gap in visibility.
                long ticks=now-tick;
                angle+=step;
                if(extension<travel){
                    double dx=point.x-last.x,dz=point.z-last.z;
                    speed=Math.sqrt(dx*dx+dz*dz)*20/ticks;
                    double run=(dx*heading.x+dz*heading.z)/ticks;
                    step=Math.abs(run)<.0002?0:-run/radius;
                    angle+=step*(ticks-1);
                }else{
                    speed=0;
                    for(int i=1;i<=ticks;i++){
                        step=Math.abs(step)<.001?0:step*.93;
                        if(i<ticks)angle+=step;
                    }
                }
                angle=Math.IEEEremainder(angle,Math.TAU);
            }
            previousTurn=turn;
            tick=now;
            last.set(point);
            return reset;
        }
    }

    private double gap(Level level,double travel){
        probe.set(contact.x,contact.y-travel-.001,contact.z);
        var chunk=level.getChunkSource().getChunkNow(probe.getX()>>4,probe.getZ()>>4);
        if(chunk==null)return travel;
        var shape=chunk.getBlockState(probe).getCollisionShape(level,probe);
        if(shape.isEmpty())return travel;
        return contact.y-probe.getY()-shape.max(Direction.Axis.Y,contact.z-probe.getZ(),contact.x-probe.getX());
    }
    private void sample(Marker marker,GearModel.Wheel wheel,Level level,Stroke stroke,long now){
        var pos=marker.getBlockPos();
        var container=SubLevelContainer.getContainer(level);
        var plot=container==null?null:container.getPlot(pos.getX()>>4,pos.getZ()>>4);
        if(plot==null || plot.getSubLevel()==null)return;
        var pose=plot.getSubLevel().logicalPose();
        double travel=wheel.size().travel();
        pose.transformPosition(contact.set(pos.getX()+.5,pos.getY(),pos.getZ()+.5));
        var face=wheel.face();
        var q=pose.orientation();
        // Project the last displacement onto the running direction of the tyre,
        // including the steering angle it had during that interval.
        q.transform(forward.set(face.getStepX(),0,face.getStepZ()).rotateY(stroke.turn));
        if(!contact.isFinite() || !forward.isFinite())return;
        double up=1-2*(q.x()*q.x()+q.z()*q.z());
        boolean reset=stroke.update(now,up>=.6?gap(level,travel):travel,travel,wheel.size().radius(),contact,forward);
        if(stroke.extension<travel){
            var cab=cabins.cockpit(plot,now);
            if(cab instanceof CockpitControl control && control.tuning().airplane()){
                stroke.turn=control.airplane().surfaces().steering(face,pos,cab.getBlockPos(),now,stroke.speed);
                if(reset)stroke.previousTurn=stroke.turn;
                return;
            }
        }
        stroke.turn=Math.abs(stroke.turn)<.001?0:stroke.turn*.65;
    }
    private void submit(List<BakedQuad> quads,PoseStack.Pose pose,VertexConsumer buffer,int overlay){
        for(int i=0;i<quads.size();i++){
            var quad=quads.get(i);
            float shade=switch(quad.getDirection()){
                case DOWN->.60f;
                case UP->1;
                case NORTH,SOUTH->.82f;
                case WEST,EAST->.76f;
            };
            buffer.putBulkData(pose,quad,SHADE,shade,shade,shade,1,lights,overlay,true);
        }
    }
    void draw(Marker marker,GearModel.Wheel wheel,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var level=marker.getLevel();
        if(level==null)return;
        var matrix=poses.last().pose();
        double x=matrix.m30(),y=matrix.m31(),z=matrix.m32();
        double extension=0,angle=0,turn=0;
        // Beyond this distance the entire tyre is only a few pixels across.
        if(x*x+y*y+z*z<96*96){
            long now=level.getGameTime();
            var stroke=strokes.computeIfAbsent(marker,k->new Stroke());
            if(stroke.tick!=now)sample(marker,wheel,level,stroke,now);
            angle=stroke.angle+partial*stroke.step;
            turn=stroke.previousTurn+partial*(stroke.turn-stroke.previousTurn);
            extension=stroke.previous+partial*(stroke.extension-stroke.previous);
        }
        var buffer=buffers.getBuffer(RenderType.cutout());
        lights[0]=lights[1]=lights[2]=lights[3]=light;
        poses.pushPose();
        if(Math.abs(turn)>.0001){
            poses.translate(.5,0,.5);
            poses.mulPose(Axis.YP.rotation((float)turn));
            poses.translate(-.5,0,-.5);
        }
        submit(wheel.swivel(),poses.last(),buffer,overlay);
        if(extension>0)poses.translate(0,-extension,0);
        submit(wheel.fork(),poses.last(),buffer,overlay);
        if(Math.abs(angle)>.0001){
            var axle=wheel.face().getClockWise();
            double r=wheel.size().radius();
            poses.translate(.5,r,.5);
            poses.mulPose((axle.getAxis()==Direction.Axis.X?Axis.XP:Axis.ZP)
                    .rotation((float)angle*axle.getAxisDirection().getStep()));
            poses.translate(-.5,-r,-.5);
        }
        submit(wheel.tyre(),poses.last(),buffer,overlay);
        poses.popPose();
    }
}
