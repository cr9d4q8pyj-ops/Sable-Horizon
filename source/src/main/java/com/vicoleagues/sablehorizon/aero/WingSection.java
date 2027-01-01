package com.vicoleagues.sablehorizon.aero;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Symmetric, two-dimensional section in body coordinates. One block is taken as
 * one metre. Chord points toward the nose. Spanwise flow produces no lift.
 * These are prototype coefficients, not a calibrated aircraft polar.
 */
public final class WingSection {
    public static final double STALL = Math.toRadians(15);
    private static final double PEAK_CL = 1.2;
    private final Vector3d chord, normal;
    private final double area;

    public WingSection(Vector3dc forward, Vector3dc up, double area) {
        chord=new Vector3d(forward).normalize();
        normal=new Vector3d(up).normalize();
        if (!chord.isFinite() || !normal.isFinite() || Math.abs(chord.dot(normal))>1e-7
                || !(area>0) || !Double.isFinite(area)) throw new IllegalArgumentException("Invalid wing geometry");
        this.area=area;
    }

    public record Sample(double speed, double alpha, double lift, double drag, Vector3dc force) {
        public boolean stalled() { return Math.abs(alpha)>STALL; }
    }

    static double liftCoefficient(double alpha) {
        // The input may include a fixed incidence or a hinge deflection.
        double angle=Math.abs(alpha);
        return angle<=STALL ? PEAK_CL*alpha/STALL :
                Math.copySign(PEAK_CL*Math.max(0,(Math.PI/2-angle)/(Math.PI/2-STALL)),alpha);
    }
    static double dragCoefficient(double cl,double sine) {
        return .025+.065*cl*cl+1.25*sine*sine;
    }

    /** velocity is body velocity relative to the air at the centre of mass. */
    public Sample sample(Vector3dc velocity, Vector3dc omega, Vector3dc arm, double density) {
        if (!velocity.isFinite() || !omega.isFinite() || !arm.isFinite() || density<0 || !Double.isFinite(density))
            throw new IllegalArgumentException("Non-finite flow or invalid density");
        var local=omega.cross(arm,new Vector3d()).add(velocity);
        double u=local.dot(chord), w=local.dot(normal);
        double speed=Math.hypot(u,w);
        if (speed<1e-7) return new Sample(0,0,0,0,new Vector3d());
        double alpha=Math.atan2(-w,u);
        double cl=liftCoefficient(alpha);
        double cd=dragCoefficient(cl,w/speed);
        double qS=.5*density*speed*speed*area;
        double lift=qS*cl, drag=qS*cd;
        // Lift direction (-w,u) is perpendicular to the in-plane velocity (u,w).
        var force=new Vector3d(chord).mul((-w*lift-u*drag)/speed).fma((u*lift-w*drag)/speed,normal);
        if (!force.isFinite()) throw new IllegalArgumentException("Wing load overflow");
        return new Sample(speed,alpha,lift,drag,force);
    }
}
