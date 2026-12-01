package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;

/** Docking point is relative to the station block center; yaw follows Minecraft world axes. */
public record StationSettings(int height, double yaw) {
    public static final int MIN_HEIGHT=1,MAX_HEIGHT=256;
    public static final StationSettings DEFAULT=new StationSettings(10,180);
    public StationSettings {
        if(height<MIN_HEIGHT||height>MAX_HEIGHT)throw new IllegalArgumentException("停靠高度需为站点上方 1–256 格");
        if(!Double.isFinite(yaw)||yaw<0||yaw>360)throw new IllegalArgumentException("机头航向角需为 0–360 度");
        if(yaw==360)yaw=0;
    }
    public Vector3d heading(){double angle=Math.toRadians(yaw);return new Vector3d(-Math.sin(angle),0,Math.cos(angle));}
    public void save(CompoundTag tag){tag.putInt("DockHeight",height);tag.putDouble("DockYaw",yaw);}
    public static StationSettings load(CompoundTag tag){
        return new StationSettings(tag.contains("DockHeight")?tag.getInt("DockHeight"):DEFAULT.height,
                tag.contains("DockYaw")?tag.getDouble("DockYaw"):DEFAULT.yaw);
    }
}
