package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.vicoleagues.sablehorizon.cockpit.ShaftThruster;
import net.minecraft.core.Direction;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import org.joml.Matrix4f;

/** The shaft follows Create exactly. The blades retain their own spin-down. The faint tapered slipstream follows allocated force. */
public final class ThrusterRenderer implements BlockEntityRenderer<ShaftThruster.Motor> {
    private static final int SIDES=10;
    private static final float[] X=new float[SIDES+1], Y=new float[SIDES+1];
    static {
        for(int i=0;i<=SIDES;i++){
            double a=i*Math.PI*2/SIDES;
            X[i]=(float)Math.cos(a);Y[i]=(float)Math.sin(a);
        }
    }
    public ThrusterRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(ShaftThruster.Motor motor,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var state=motor.getBlockState();
        if(motor.getLevel()==null||!state.hasProperty(ShaftThruster.FACING))return;
        var face=state.getValue(ShaftThruster.FACING);
        // The socket ends two pixels before the block boundary. Compress only along
        // the input axis, keeping Create's shaft cross section, rotation and phase.
        var input=face.getOpposite();
        var axis=input.getAxis();
        poses.pushPose();
        poses.translate(.5+input.getStepX()*7/16d,.5+input.getStepY()*7/16d,.5+input.getStepZ()*7/16d);
        poses.scale(axis==Direction.Axis.X?.125f:1,axis==Direction.Axis.Y?.125f:1,axis==Direction.Axis.Z?.125f:1);
        poses.translate(-.5,-.5,-.5);
        KineticBlockEntityRenderer.renderRotatingKineticBlock(motor,KineticBlockEntityRenderer.shaft(axis),
                poses,buffers.getBuffer(RenderType.solid()),light);
        poses.popPose();

        poses.pushPose();
        poses.translate(.5,.5,.5);
        if(face.getAxis().isVertical())poses.mulPose(Axis.XP.rotationDegrees(face==Direction.UP?90:-90));
        else poses.mulPose(Axis.YP.rotationDegrees(180-face.toYRot()));
        poses.mulPose(Axis.ZP.rotationDegrees(motor.angle+motor.step*partial));
        poses.translate(-.5,-.5,-.5);
        HorizonVisualModels.render(HorizonVisualModels.ROTOR,state,poses,buffers,light,overlay);
        float power=motor.plume;
        if(power>.025f){
            poses.translate(.5,.5,0);
            var v=buffers.getBuffer(RenderType.lightning());
            var matrix=poses.last().pose();
            plume(v,matrix,.235f,.14f,-.05f-.74f*power,12+(int)(power*18));
            plume(v,matrix,.266f,.24f,-.055f,16+(int)(power*20));
        }
        poses.popPose();
    }
    private static void plume(VertexConsumer v, Matrix4f pose,float r,float tip,float z,int alpha){
        for(int i=0;i<SIDES;i++){
            v.addVertex(pose,r*X[i],r*Y[i],.012f).setColor(136,191,213,alpha);
            v.addVertex(pose,r*X[i+1],r*Y[i+1],.012f).setColor(136,191,213,alpha);
            v.addVertex(pose,tip*X[i+1],tip*Y[i+1],z).setColor(122,180,204,0);
            v.addVertex(pose,tip*X[i],tip*Y[i],z).setColor(122,180,204,0);
        }
    }
}
