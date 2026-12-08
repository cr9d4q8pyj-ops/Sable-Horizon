package com.vicoleagues.sablehorizon.navigation;

import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Tick-averaged arrival velocity from authoritative poses, not a physics-substep snapshot. */
public final class PoseMotion {
    public record Sample(Vector3d velocity,Vector3d omega) {}
    private final Vector3d previousPosition=new Vector3d();
    private final Quaterniond previousRotation=new Quaterniond();
    private long previousTick=Long.MIN_VALUE;
    public void reset(){previousTick=Long.MIN_VALUE;}
    public Sample sample(Vector3dc position,Quaterniondc rotation,long tick,Vector3dc initialVelocity,Vector3dc initialOmega) {
        Vector3d velocity=new Vector3d(initialVelocity),omega=new Vector3d(initialOmega);
        if(previousTick!=Long.MIN_VALUE&&tick-previousTick==1) {
            velocity.set(position).sub(previousPosition).div(0.05);
            var delta=new Quaterniond(rotation).mul(new Quaterniond(previousRotation).conjugate()).normalize();
            if(delta.w<0)delta.mul(-1);
            omega.set(delta.x,delta.y,delta.z);
            double length=omega.length();
            if(length>1e-12)omega.mul(2*Math.atan2(length,delta.w)/length/0.05);else omega.zero();
        }
        previousPosition.set(position);previousRotation.set(rotation);previousTick=tick;
        return new Sample(velocity,omega);
    }
}
