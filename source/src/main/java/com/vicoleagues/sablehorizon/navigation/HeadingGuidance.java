package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.LookHereBlock;
import com.vicoleagues.sablehorizon.cockpit.LookHereBlockEntity;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.joml.Vector3d;

public final class HeadingGuidance {
    public record Markers(Direction forward,boolean conflict){}
    public static Markers scan(ServerSubLevel sub){
        Direction forward=null;int count=0;
        for(var holder:sub.getPlot().getLoadedChunks())for(var entity:holder.getChunk().getBlockEntities().values()){
            if(++count>4096)throw new IllegalStateException("结构超过方向扫描预算");
            if(entity instanceof LookHereBlockEntity&&!entity.isRemoved()){
                var direction=entity.getBlockState().getValue(LookHereBlock.FACING);
                if(forward!=null&&forward!=direction)return new Markers(null,true);
                forward=direction;
            }
        }
        return new Markers(forward,false);
    }
    /** Align local arrow with world travel, local +Y upright. No teleportation. */
    public static Quaterniond orientation(Direction forward,Vector3dc travel,Quaterniondc fallback){
        if(forward==null||travel.x()*travel.x()+travel.z()*travel.z()<0.0625)return new Quaterniond(fallback);
        if(forward.getAxis()==Direction.Axis.Y||!travel.isFinite())throw new IllegalArgumentException("无效水平前向");
        double local=Math.atan2(-forward.getStepX(),-forward.getStepZ());
        double world=Math.atan2(-travel.x(),-travel.z());
        return new Quaterniond().rotationY(world-local);
    }
    /** Remove pitch/roll while preserving the heading of the local +Z reference. */
    public static Quaterniond upright(Quaterniondc rotation){
        var forward=rotation.transform(new Vector3d(0,0,1));
        double yaw;
        if(forward.x*forward.x+forward.z*forward.z>1e-8)yaw=Math.atan2(forward.x,forward.z);
        else {var right=rotation.transform(new Vector3d(1,0,0));yaw=Math.atan2(-right.z,right.x);}
        return new Quaterniond().rotationY(yaw);
    }
    public static double error(Quaterniondc current,Quaterniondc target){
        double denominator=Math.sqrt(current.lengthSquared()*target.lengthSquared());
        if(!Double.isFinite(denominator)||denominator<0.5)throw new IllegalArgumentException("无效导航姿态");
        return 2*Math.acos(Math.clamp(Math.abs(current.dot(target))/denominator,0,1));
    }
    private HeadingGuidance(){}
}
