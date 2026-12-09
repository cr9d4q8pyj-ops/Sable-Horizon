package com.vicoleagues.sablehorizon.navigation;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

public final class CruiseAltitudeChecks {
    private static void sustainedLift(double step,boolean manual,boolean limited){
        var g=new HoverGuidance();g.limits(100,32);var p=new Vector3d(0,128,0);var v=new Vector3d(6,0,0);
        var q=new Quaterniond();var zero=new Vector3d();var gravity=new Vector3d(0,-9.81,0);var inertia=new Matrix3d();
        g.target(new Vector3d(20000,128,0),q);double peak=0;
        for(int i=0;i<180/step;i++){
            if(limited)g.allocation(new Vector3d(0,1,0),zero,inertia,step);
            double mass=i*step<90?1:2;
            if(manual)g.target(new Vector3d(p.x,128,p.z),q);
            var force=(manual?g.computeVelocityHoldingAltitude(p,v,q,zero,mass,inertia,gravity,step,zero,new Vector3d(6,0,0))
                :g.compute(p,v,q,zero,mass,inertia,gravity,step)).force();
            v.fma(step,force.div(mass).add(gravity).add(0,2.5/mass,0));p.fma(step,v);
            peak=Math.max(peak,Math.abs(p.y-128));
        }
        if(peak>2||Math.abs(p.y-128)>.12||Math.abs(v.y)>.03)throw new AssertionError("Sustained lift drift: manual="+manual+" limited="+limited+" dt="+step+" peak="+peak+" y="+p.y+" vy="+v.y);
        if(manual&&!limited&&p.x<900)throw new AssertionError("Altitude holding stopped manual forward movement");
        System.out.println("VERTICAL_STABILITY passed manual="+manual+" limitedAllocation="+limited+" dt="+step+" peak="+peak+" finalY="+p.y+" vy="+v.y);
    }
    public static void main(String[] args){
        for(double step:new double[]{.05,1.0/120}){
            for(boolean manual:new boolean[]{true,false})for(boolean limited:new boolean[]{false,true})sustainedLift(step,manual,limited);
            var guidance=new HoverGuidance();var rotation=new Quaterniond();var zero=new Vector3d();
            var position=new Vector3d(0,128.5,0);var velocity=new Vector3d(6,.3,0);
            var gravity=new Vector3d(0,-9.81,0);var inertia=new Matrix3d();
            guidance.target(new Vector3d(20000,128,0),rotation);
            double maxError=0;
            for(int i=0;i<180/step;i++){
                var demand=guidance.compute(position,velocity,rotation,zero,1,inertia,gravity,step);
                var acceleration=demand.force().add(gravity).add(0,.3,0);
                velocity.fma(step,acceleration);position.fma(step,velocity);
                maxError=Math.max(maxError,Math.abs(position.y-128));
            }
            if(maxError>.65||Math.abs(position.y-128)>.12)
                throw new AssertionError("Cruise altitude drift at dt="+step+": peak="+maxError+", final="+position.y);
            if(position.x<900)throw new AssertionError("Altitude control stopped horizontal cruise");
            System.out.println("CRUISE_ALTITUDE passed: dt="+step+", 180s cruise with sustained upward disturbance, peak="+maxError+", final="+position.y);
        }
    }
}
