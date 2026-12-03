package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Holds one fixed recovery point and upright heading without advancing the flight leg. */
public final class FlightRecovery {
    private final Vector3d target=new Vector3d();
    private final Quaterniond orientation=new Quaterniond();
    private boolean active;
    private int stable;
    public boolean active(){return active;}
    public Vector3d target(){return new Vector3d(target);}
    public Quaterniond orientation(){return new Quaterniond(orientation);}
    public void clear(){active=false;stable=0;}
    public void start(Vector3dc point,Quaterniondc rotation){
        if(active)return;
        if(!point.isFinite()||!Double.isFinite(rotation.lengthSquared())||rotation.lengthSquared()<0.5)
            throw new IllegalArgumentException("INVALID_RECOVERY_STATE");
        target.set(point);orientation.set(HeadingGuidance.upright(rotation));active=true;stable=0;
    }
    public void tick(Vector3dc point,Vector3dc velocity,Quaterniondc rotation,Vector3dc omega){
        var up=rotation.transform(new Vector3d(0,1,0)).normalize();
        double tilt=Math.acos(Math.clamp(up.y,-1,1));
        var tiltRate=new Vector3d(omega.x(),0,omega.z());
        if(!active&&(tilt>=Math.toRadians(35)||tiltRate.length()>=Math.toRadians(45)))start(point,rotation);
        if(!active)return;
        boolean settled=point.distance(target)<=NavigationService.POSITION_TOLERANCE
                &&velocity.length()<=NavigationService.SPEED_TOLERANCE&&omega.length()<=0.05
                &&HeadingGuidance.error(rotation,orientation)<=NavigationService.ATTITUDE_TOLERANCE;
        stable=settled?stable+1:0;
        if(stable>=20)clear();
    }
    public CompoundTag save(){
        var tag=new CompoundTag();
        if(active){
            tag.putBoolean("Active",true);tag.putDouble("X",target.x);tag.putDouble("Y",target.y);tag.putDouble("Z",target.z);
            tag.putDouble("QY",orientation.y);tag.putDouble("QW",orientation.w);
        }
        return tag;
    }
    public void load(CompoundTag tag){
        clear();
        if(!tag.getBoolean("Active"))return;
        target.set(tag.getDouble("X"),tag.getDouble("Y"),tag.getDouble("Z"));
        orientation.set(0,tag.getDouble("QY"),0,tag.getDouble("QW"));
        if(!target.isFinite()||!Double.isFinite(orientation.lengthSquared())||orientation.lengthSquared()<0.5)return;
        orientation.normalize();active=true;
    }
}
