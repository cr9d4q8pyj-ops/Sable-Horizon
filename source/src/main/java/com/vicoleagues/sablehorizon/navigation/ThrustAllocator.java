package com.vicoleagues.sablehorizon.navigation;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Body-frame least squares with bounded, one-way vector nozzles. No Minecraft or FC types. */
public final class ThrustAllocator {
    private ThrustAllocator() {}
    public record Jet(Vector3dc arm, Vector3dc axis, double capacity, double halfAngle) {
        public Jet {
            if (!arm.isFinite() || !axis.isFinite() || axis.lengthSquared()<1e-12
                    || !Double.isFinite(capacity) || capacity<0 || !Double.isFinite(halfAngle)
                    || halfAngle<0 || halfAngle>Math.PI/2) throw new IllegalArgumentException("Invalid jet");
            axis=new Vector3d(axis).normalize();
            arm=new Vector3d(arm);
        }
    }
    public record Result(Vector3d[] commands, Vector3d force, Vector3d torque) {}

    // Orthogonal projection onto a cone intersected with a ball centered at its apex.
    private static void project(Vector3d v,Jet j,double cos,double sin) {
        double axial=v.dot(j.axis);
        double length=v.length();
        if(axial<length*cos){
            v.fma(-axial,j.axis);
            double lateral=v.length();
            double along=Math.clamp(axial*cos+lateral*sin,0,j.capacity);
            if(lateral>1e-12)v.mul(along*sin/lateral);
            else v.zero();
            v.fma(along*cos,j.axis);
        } else if(length>j.capacity)v.mul(j.capacity/length);
    }

    public static Result solve(Jet[] jets, Vector3dc force, Vector3dc torque) {
        int n=jets.length;
        if(n>128 || !force.isFinite() || !torque.isFinite())throw new IllegalArgumentException("Invalid demand");
        Vector3d[] x=new Vector3d[n], y=new Vector3d[n];
        double[] cos=new double[n], sin=new double[n];
        double arms=0;
        for(int i=0;i<n;i++){
            x[i]=new Vector3d(); y[i]=new Vector3d();
            cos[i]=Math.cos(jets[i].halfAngle);sin[i]=Math.sin(jets[i].halfAngle);
            arms+=jets[i].arm.lengthSquared();
        }
        // Normalize by RMS lever length. Penalize torque error more heavily during saturation.
        double weight=144*n/Math.max(n,arms);
        double step=1/Math.max(1,n+weight*arms);
        var f=new Vector3d(); var t=new Vector3d(); var tmp=new Vector3d(); var old=new Vector3d();
        for(int k=0;k<120 && n>0;k++){
            f.set(force).negate(); t.set(torque).negate();
            for(int i=0;i<n;i++){
                f.add(y[i]); t.add(jets[i].arm.cross(y[i],tmp));
            }
            t.mul(weight);
            for(int i=0;i<n;i++){
                old.set(x[i]);
                // Adjoint of arm cross force maps the torque residual to torque cross arm.
                x[i].set(y[i]).fma(-step,t.cross(jets[i].arm,tmp).add(f));
                project(x[i],jets[i],cos[i],sin[i]);
                y[i].set(x[i]).fma(k/(k+3.0),x[i].sub(old,tmp));
            }
        }
        f.zero(); t.zero();
        for(int i=0;i<n;i++){
            f.add(x[i]); t.add(jets[i].arm.cross(x[i],tmp));
        }
        if(!f.isFinite()||!t.isFinite())throw new IllegalStateException("Nonfinite allocation");
        return new Result(x,f,t);
    }
}
