package com.vicoleagues.sablehorizon.compat.simurail;

import com.crystaelix.simurail.api.track.TrackTypeEntries;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.vicoleagues.sablehorizon.compat.RailIntegration.Train;
import com.vicoleagues.sablehorizon.navigation.RailProfile;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;

/** Geometry is reusable. Read the actual material's current Simurail suppliers for
 * each forecast, and read the contact curvature again under every trailing bogey.
 * This is a conservative advisory, never an instruction to unseat an axle. */
final class RailEnvelope {
    private record Bend(double lateral,double vertical) {}
    private static final WeakHashMap<TrackEdge,Bend> GEOMETRY=new WeakHashMap<>();
    private static final double INF=Double.POSITIVE_INFINITY;
    static final RailEnvelope OPEN=new RailEnvelope();
    private double critical=INF, distance=INF, permitted=INF, emergency=INF, advisory=INF;
    private boolean vertical;

    static void standard(CompoundTag out) {
        var track=TrackTypeEntries.getEntry(com.simibubi.create.content.trains.track.TrackMaterial.TrackType.STANDARD);
        if(track==null)return;
        out.putDouble("RailLateral",track.lateralMaxSpeedFactor().getAsDouble());
        out.putDouble("RailVertical",track.verticalMaxSpeedFactor().getAsDouble());
    }
    private static Bend sample(TrackEdge edge) {
        double length=edge.getLength();
        int steps=Math.clamp((int)Math.ceil(length*2),3,512);
        double step=length/steps,lateral=0,vertical=0;
        var last=edge.getDirectionAt(0);
        for(int i=1;i<=steps;i++) {
            var tangent=edge.getDirectionAt(i*step);
            lateral=Math.max(lateral,Math.hypot(tangent.x-last.x,tangent.z-last.z)/step);
            vertical=Math.max(vertical,Math.abs(tangent.y-last.y)/step);
            last=tangent;
        }
        return new Bend(lateral,vertical);
    }

    private void observe(TrackEdge edge,double at,double side,double slope,RailProfile policy) {
        if(edge.isTurn()) {
            var shape=GEOMETRY.computeIfAbsent(edge,RailEnvelope::sample);
            side=Math.max(side,shape.lateral);
            slope=Math.max(slope,shape.vertical);
        }
        if(side<=1.e-6 && slope<=1.e-6)return;
        var track=TrackTypeEntries.getEntry(edge.getTrackMaterial());
        if(track==null)throw RailConsist.fault("signal_unknown");
        double horizontal=RailBraking.critical(track.lateralMaxSpeedFactor().getAsDouble(),side);
        double crest=RailBraking.critical(track.verticalMaxSpeedFactor().getAsDouble(),slope);
        double point=Math.min(horizontal,crest);
        // The entry buffer includes a tick of travel and the discrepancy between a
        // sampled tangent and the exact curvature of each native segment.
        double advised=point*policy.safeRatio();
        // Leave room for quantised shaft RPM, braking hysteresis and the delay between
        // two contacts. This matters most on tracks with very low lateral adhesion.
        double buffer=Math.min(.40,point*.08);
        double entry=Math.min(advised,.95*point-buffer);
        double allowed=RailBraking.approach(entry,at-3,policy.brakingRate());
        emergency=Math.min(emergency,RailBraking.approach(point*.95,at-3,policy.brakingRate()));
        if(allowed<permitted) {
            critical=point;distance=at;vertical=crest<horizontal;
            permitted=allowed;advisory=advised;
        }
    }
    static RailEnvelope scan(Train train,RailPath.Start start,List<TrackEdge> path,double until,RailProfile policy) {
        var result=new RailEnvelope();
        for(var be:train.bogeys().values()){
            var b=(PhysicsBogeyBlockEntity)be;
            for(int i=0;i<2;i++){
                var wheel=b.getAxle(i==0);
                if(!wheel.hasTrack() || wheel.getTrackPoint()==null || wheel.getTrackPoint().edge==null)
                    throw RailConsist.fault("offline");
                result.observe(wheel.getTrackPoint().edge,0,Math.abs(wheel.getLateralCurvature()),
                        Math.abs(wheel.getVerticalCurvature()),policy);
            }
        }
        double at=-start.position();
        for(var edge:path) {
            if(at>until)break;
            if(edge.isTurn())result.observe(edge,Math.max(0,at),0,0,policy);
            at+=edge.getLength();
        }
        return result;
    }
    double cap(RailProfile policy,boolean automatic) {
        if(policy.protect(automatic))return permitted;
        return policy.assistance()==RailProfile.NORMAL?emergency:INF;
    }
    void describe(CompoundTag out,double speed) {
        if(!Double.isFinite(critical))return;
        out.putDouble("RailCritical",critical);
        out.putDouble("RailAdvised",advisory);
        out.putDouble("RailCurveAt",distance);
        out.putDouble("RailCurveCap",permitted);
        out.putBoolean("RailCrest",vertical);
        out.putInt("RailRisk",speed>emergency?2:speed>permitted?1:0);
    }
}
