package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;

/** Docking point is relative to the station block center; yaw follows Minecraft world axes. */
public record StationSettings(int height, double yaw, int holdX, int holdY, int holdZ) {
    public StationSettings(int height,double yaw){this(height,yaw,0,Math.max(64,height+32),64);}
    public static final int MIN_HEIGHT=1,MAX_HEIGHT=256;
    public static final StationSettings DEFAULT=new StationSettings(10,180);
    public StationSettings {
        if(height<MIN_HEIGHT||height>MAX_HEIGHT)throw new IllegalArgumentException("停靠高度需为站点上方 1–256 格");
        if(!Double.isFinite(yaw)||yaw<0||yaw>360)throw new IllegalArgumentException("机头航向角需为 0–360 度");
        if(yaw==360)yaw=0;
        if(Math.abs(holdX)>1024||Math.abs(holdZ)>1024||holdY<height+16||holdY>512||Math.hypot(holdX,holdZ)<32)
            throw new IllegalArgumentException("候机偏移 X/Z 为 -1024–1024，水平距离至少 32 格，Y 需高于停靠点至少 16 格且不超过 512");
    }
    public Vector3d heading(){double angle=Math.toRadians(yaw);return new Vector3d(-Math.sin(angle),0,Math.cos(angle));}
    public void save(CompoundTag tag){tag.putInt("DockHeight",height);tag.putDouble("DockYaw",yaw);tag.putInt("HoldX",holdX);tag.putInt("HoldY",holdY);tag.putInt("HoldZ",holdZ);}
    public static StationSettings load(CompoundTag tag){
        int height=tag.contains("DockHeight")?tag.getInt("DockHeight"):DEFAULT.height;
        double yaw=tag.contains("DockYaw")?tag.getDouble("DockYaw"):DEFAULT.yaw;
        return tag.contains("HoldX")?new StationSettings(height,yaw,tag.getInt("HoldX"),tag.getInt("HoldY"),tag.getInt("HoldZ")):new StationSettings(height,yaw);
    }
}
