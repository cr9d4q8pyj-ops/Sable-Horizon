package com.vicoleagues.sablehorizon.navigation;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

public final class CruiseAltitudeChecks {
    public static void main(String[] args){
        for(double step:new double[]{.05,1.0/120}){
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
