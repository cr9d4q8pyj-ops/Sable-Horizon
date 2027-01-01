package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.foundation.particle.AirParticleData;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import com.vicoleagues.sablehorizon.cockpit.ThrusterExhaust;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** The impeller follows shaft RPM. Only the slipstream follows allocated force. */
public final class ThrusterRenderer implements BlockEntityRenderer<ShaftThruster.Motor> {
    private static final int SIDES=10, MAX_PARTICLES=20;
    private static final AirParticleData BREEZE=new AirParticleData(.85f,.11f);
    private static final AirParticleData WIND=new AirParticleData(.85f,.20f);
    private static final AirParticleData JET=new AirParticleData(.85f,.32f);
    private long budgetTick=Long.MIN_VALUE;
    private int remaining;
    private final RandomSource random=RandomSource.create();
    private static final float[] X=new float[SIDES+1], Y=new float[SIDES+1];
    static {
        for(int i=0;i<=SIDES;i++){
            double a=i*Math.PI*2/SIDES;
            X[i]=(float)Math.cos(a);Y[i]=(float)Math.sin(a);
        }
    }
    public ThrusterRenderer(BlockEntityRendererProvider.Context context){}
    private final Rotor normal=new Rotor(HorizonVisualModels.ROTOR);
    private final Rotor advanced=new Rotor(HorizonVisualModels.ADVANCED_ROTOR);
    private final Rotor complete=new Rotor(HorizonVisualModels.COMPLETE_ROTOR);
    private final Rotor rear=new Rotor(HorizonVisualModels.COMPLETE_REAR);

    // The fixed shroud lives in the chunk mesh. Only the wheel and exhaust
    // extend beyond the primary block, so normal section culling still applies.
    @Override public AABB getRenderBoundingBox(ShaftThruster.Motor motor){
        var state=motor.getBlockState();
        if(!state.hasProperty(ShaftThruster.FACING) || !motor.primary())return new AABB(motor.getBlockPos());
        var face=state.getValue(ShaftThruster.FACING);
        int size=motor.size();
        if(size==1)return new AABB(motor.getBlockPos()).expandTowards(
                face.getStepX()*.8,face.getStepY()*.8,face.getStepZ()*.8);
        var center=motor.center();
        double half=size*.5;
        double w=face.getAxis()==Direction.Axis.X?.5:half;
        double h=face.getAxis()==Direction.Axis.Y?.5:half;
        double d=face.getAxis()==Direction.Axis.Z?.5:half;
        double plumeLength=size==2?1.2:1.7;
        return new AABB(center.x-w,center.y-h,center.z-d,center.x+w,center.y+h,center.z+d)
                .expandTowards(face.getStepX()*plumeLength,face.getStepY()*plumeLength,face.getStepZ()*plumeLength);
    }
    @Override public void render(ShaftThruster.Motor motor,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var state=motor.getBlockState();
        if(motor.getLevel()==null||!state.hasProperty(ShaftThruster.FACING))return;
        var face=state.getValue(ShaftThruster.FACING);
        int size=motor.size();
        var matrix=poses.last().pose();
        // World rendering supplies a camera-relative pose, including a Sable
        // body's own transform. Ponder and GUI projections need neither test.
        boolean perspective=RenderSystem.getProjectionMatrix().m33()==0;
        int side=perspective?viewSide(matrix,face,.5f,.5f,.5f):0;
        if(side<=0){
            var input=face.getOpposite();
            var axis=input.getAxis();
            poses.pushPose();
            poses.translate(.5+input.getStepX()*7/16d,.5+input.getStepY()*7/16d,.5+input.getStepZ()*7/16d);
            poses.scale(axis==Direction.Axis.X?.125f:1,axis==Direction.Axis.Y?.125f:1,axis==Direction.Axis.Z?.125f:1);
            poses.translate(-.5,-.5,-.5);
            KineticBlockEntityRenderer.renderRotatingKineticBlock(motor,KineticBlockEntityRenderer.shaft(axis),
                    poses,buffers.getBuffer(RenderType.solid()),light);
            poses.popPose();
        }
        if(!motor.primary())return;
        float x=.5f, y=.5f, z=.5f;
        if(size==2){
            // Even-size primary sits at the low corner. The 3x3 primary
            // already occupies the central cell.
            if(face.getAxis()!=Direction.Axis.X)x=1;
            if(face.getAxis()!=Direction.Axis.Y)y=1;
            if(face.getAxis()!=Direction.Axis.Z)z=1;
            if(perspective)side=viewSide(matrix,face,x,y,z);
        }
        if(size>1 && side<0 && motor.plume<=.025f)return;
        poses.pushPose();
        poses.translate(x,y,z);
        if(face.getAxis().isVertical())poses.mulPose(Axis.XP.rotationDegrees(face==Direction.UP?90:-90));
        else poses.mulPose(Axis.YP.rotationDegrees(180-face.toYRot()));
        // The model looks out along -Z. Transforming its +Z spin axis to the input
        // side reverses it on south-, east- and up-facing nozzles.
        float angle=(motor.angle+motor.step*partial)*inputSign(face);
        if(size==1 || side>=0){
            var consumer=buffers.getBuffer(RenderType.cutout());
            if(size==3)rear.draw(-angle,state,poses,consumer,light,overlay);
            (size==3?complete:size==2?advanced:normal).draw(angle,state,poses,consumer,light,overlay);
        }
        float power=motor.plume;
        if(power>.025f){
            poses.mulPose(Axis.ZP.rotationDegrees(angle));
            poses.translate(0,0,-.5);
            float width=size==1?1:size==2?2.45f:4f;
            float length=size==1?1:size==2?1.55f:2.15f;
            var v=buffers.getBuffer(RenderType.lightning());
            matrix=poses.last().pose();
            plume(v,matrix,.235f*width,(.14f+.055f*power)*width,-.05f-.74f*power*length,10+(int)(power*34),power);
            plume(v,matrix,.266f*width,.24f*width,-.055f,14+(int)(power*36),power);
            if(perspective)particles(motor,power);
        }
        poses.popPose();
    }
    private static int inputSign(Direction face) {
        return -face.getAxisDirection().getStep();
    }
    // A single visible controller emits at most once per game tick. The shared
    // budget bounds crowded test stands and the normal client particle setting still applies.
    private void particles(ShaftThruster.Motor motor,float power){
        var level=motor.getLevel();
        long now=level.getGameTime();
        if(motor.particleTick==now)return;
        motor.particleTick=now;
        if(now!=budgetTick){
            budgetTick=now;
            remaining=MAX_PARTICLES;
        }
        int period=power<.25f?8:power<.70f?4:2;
        long phase=now+motor.getBlockPos().hashCode();
        if(remaining==0 || phase%period!=0)return;
        var mc=Minecraft.getInstance();
        if(mc.level!=level || mc.isPaused() || motor.exhaustPower()<=0)return;
        var jet=ThrusterExhaust.at(motor);
        if(jet==null || mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(jet.origin())>32*32)return;
        var axis=jet.axis();
        double spread=.32*motor.size();
        double x=(random.nextDouble()-.5)*spread;
        double y=(random.nextDouble()-.5)*spread;
        double z=(random.nextDouble()-.5)*spread;
        // Project jitter into the outlet plane, including tilted or vertical engines.
        double axial=.06-axis.x*x-axis.y*y-axis.z*z;
        var at=jet.origin().add(x+axial*axis.x,y+axial*axis.y,z+axial*axis.z);
        if(period==2 && phase%6==0){
            double speed=.14+.15*power;
            var type=phase%12==0?ParticleTypes.CLOUD:ParticleTypes.ELECTRIC_SPARK;
            level.addParticle(type,at.x,at.y,at.z,axis.x*speed,axis.y*speed,axis.z*speed);
        }else{
            // Create's air particles take a displacement instead of a velocity.
            double distance=.8+(motor.size()+2)*Math.sqrt(power);
            var type=period==8?BREEZE:period==4?WIND:JET;
            level.addParticle(type,at.x,at.y,at.z,axis.x*distance,axis.y*distance,axis.z*distance);
        }
        remaining--;
    }
    // Inside a conservative cone the opaque backplate hides either the
    // input shaft (+1) or the entire fan (-1). Keep both at oblique angles.
    private static int viewSide(Matrix4f m, Direction face,float x,float y,float z){
        float cx=m.m30()+x*m.m00()+y*m.m10()+z*m.m20();
        float cy=m.m31()+x*m.m01()+y*m.m11()+z*m.m21();
        float cz=m.m32()+x*m.m02()+y*m.m12()+z*m.m22();
        float distance2=cx*cx+cy*cy+cz*cz;
        if(distance2<2.25f)return 0;
        float along=switch(face.getAxis()){
            case X -> cx*m.m00()+cy*m.m01()+cz*m.m02();
            case Y -> cx*m.m10()+cy*m.m11()+cz*m.m12();
            case Z -> cx*m.m20()+cy*m.m21()+cz*m.m22();
        };
        if(along*along<distance2*.75f*.75f)return 0;
        return along*face.getAxisDirection().getStep()<0?1:-1;
    }
    // Each rotor has one unculled, untinted list of quads and no variants.
    // Re-query only when resource reload replaces its baked model.
    private static final class Rotor {
        private final ModelResourceLocation id;
        private BakedModel model;
        private List<BakedQuad> quads;
        Rotor(ModelResourceLocation id){this.id=id;}
        void draw(float angle,BlockState state,PoseStack poses,VertexConsumer consumer,int light,int overlay){
            var current=Minecraft.getInstance().getModelManager().getModel(id);
            if(current!=model){
                quads=current.getQuads(state,null,RandomSource.create(42),ModelData.EMPTY,null);
                model=current;
            }
            poses.pushPose();
            poses.mulPose(Axis.ZP.rotationDegrees(angle));
            poses.translate(-.5,-.5,-.5);
            var pose=poses.last();
            for(int i=0;i<quads.size();i++)consumer.putBulkData(pose,quads.get(i),1,1,1,1,light,overlay);
            poses.popPose();
        }
    }
    private static void plume(VertexConsumer v, Matrix4f pose,float r,float tip,float z,int alpha,float power){
        int red=145+(int)(power*52), green=190+(int)(power*46), blue=214+(int)(power*41);
        for(int i=0;i<SIDES;i++){
            v.addVertex(pose,r*X[i],r*Y[i],.012f).setColor(red,green,blue,alpha);
            v.addVertex(pose,r*X[i+1],r*Y[i+1],.012f).setColor(red,green,blue,alpha);
            v.addVertex(pose,tip*X[i+1],tip*Y[i+1],z).setColor(122,180,204,0);
            v.addVertex(pose,tip*X[i],tip*Y[i],z).setColor(122,180,204,0);
        }
    }
}
