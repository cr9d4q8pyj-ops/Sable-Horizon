package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;

/** Single luminous faces in the instrument recesses. No light updates, particles
 * or changes to global render state. Coordinates match the models' 16-unit grid. */
final class AirfieldLamps {
    private AirfieldLamps(){}

    private static void lens(PoseStack.Pose pose,VertexConsumer out,float x0,float z0,float x1,float z1,
                             float bottom,float top,int color){
        out.addVertex(pose,x0/16,bottom/16,z0/16).setColor(color);
        out.addVertex(pose,x1/16,bottom/16,z1/16).setColor(color);
        out.addVertex(pose,x1/16,top/16,z1/16).setColor(color);
        out.addVertex(pose,x0/16,top/16,z0/16).setColor(color);
    }

    static void station(PoseStack.Pose base,PoseStack.Pose arm,MultiBufferSource buffers,float raised,long tick,float partial){
        var out=buffers.getBuffer(RenderType.debugQuads());
        int tint=FastColor.ARGB32.lerp(raised,0xfff4b753,0xffc4a2ff);
        float pulse=(float)(.5+.5*Math.cos((tick%40+partial)*Math.PI/20));
        int bulb=FastColor.ARGB32.lerp(pulse*pulse*.65f,tint,0xfffff5ee);
        lens(arm,out,12.73f,8.81f,14.52f,8.81f,25.06f,26.14f,bulb);
        lens(arm,out,14.52f,7.19f,12.73f,7.19f,25.06f,26.14f,bulb);
        lens(arm,out,14.91f,8.52f,14.91f,7.48f,25.06f,26.14f,bulb);
        lens(base,out,5.36f,15.26f,9.64f,15.26f,9.81f,10.69f,tint);
    }

    static void cockpit(PoseStack poses,MultiBufferSource buffers,long tick,float partial){
        var out=buffers.getBuffer(RenderType.debugQuads());
        // The unrotated cockpit faces north. Port is west and starboard is east.
        lens(poses.last(),out,-.32f,7.5f,-.32f,8.5f,14.25f,15.35f,0xffff5849);
        lens(poses.last(),out,16.32f,8.5f,16.32f,7.5f,14.25f,15.35f,0xff5affad);
        lens(poses.last(),out,8.5f,-.32f,7.5f,-.32f,14.25f,15.35f,0xffffefd3);
        float pulse=(float)(.5+.5*Math.cos((tick%24+partial)*Math.PI/12));
        int tail=FastColor.ARGB32.lerp(pulse*pulse,0xff68879d,0xfff5ffff);
        lens(poses.last(),out,7.5f,16.32f,8.5f,16.32f,14.25f,15.35f,tail);
    }
}
