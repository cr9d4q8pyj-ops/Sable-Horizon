package com.vicoleagues.sablehorizon.airport;

import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;

/** Test support in the aircraft's frame. A world AABB alone also contains the pavement. */
public final class AircraftOccupants {
    private static final double CONTACT=.04, TRACKED_CONTACT=.12, CABIN_GAP=1.45;

    private AircraftOccupants(){}

    public static boolean aboard(ServerLevel level,ServerSubLevel own,LivingEntity person){
        return aboard(level,own,person,Double.NEGATIVE_INFINITY);
    }
    static boolean aboard(ServerLevel level,ServerSubLevel own,LivingEntity person,double pavement){
        if(own==null || own.isRemoved() || own.getLevel()!=level || person.level()!=level)return false;
        var root=person.getRootVehicle();
        if(root!=person){
            var vehicle=NavigationAccess.subAt(level,root.blockPosition());
            if(vehicle!=null)return vehicle==own;
        }
        // Sable's standing entities use world coordinates. A person under a wing
        // can be inside the aircraft AABB without standing on the aircraft.
        var box=own.boundingBox();
        var feet=root.getBoundingBox();
        // A stale tracking reference must never excuse somebody on the runway.
        if(feet.minY<=pavement+CONTACT)return false;
        if(feet.maxX<=box.minX() || feet.minX>=box.maxX() || feet.maxZ<=box.minZ() || feet.minZ>=box.maxZ()
                || feet.minY<box.minY()-TRACKED_CONTACT || feet.minY>box.maxY()+TRACKED_CONTACT)return false;
        var support=Sable.HELPER.getTrackingSubLevel(root);
        if(support!=null && support!=own)return false;
        // On spawn or just after dismount Sable may not have a contact yet.
        // During taxi the collision tick can still refer to the previous pose.
        var point=new Vector3d();
        var pos=new BlockPos.MutableBlockPos();
        boolean cabin=root==person && feet.minY>pavement+.25;
        return supported(own,own.logicalPose(),feet,point,pos,support==own?TRACKED_CONTACT:CONTACT,cabin)
                || support==own && supported(own,own.lastPose(),feet,point,pos,TRACKED_CONTACT,cabin);
    }

    private static boolean supported(ServerSubLevel own,Pose3dc pose,AABB feet,Vector3d point,
                                     BlockPos.MutableBlockPos pos,double tolerance,boolean cabin){
        // Check the centre first. A step across a slab edge or a seam can
        // leave just a corner of the footprint supported.
        var plot=own.getPlot();
        for(int i=0;i<5;i++){
            double x=(feet.minX+feet.maxX)*.5, z=(feet.minZ+feet.maxZ)*.5;
            if(i>0){
                x=(i&1)==0?feet.minX+.001:feet.maxX-.001;
                z=i<=2?feet.minZ+.001:feet.maxZ-.001;
            }
            pose.transformPositionInverse(point.set(x,feet.minY,z));
            pos.set(Mth.floor(point.x),Mth.floor(point.y+tolerance),Mth.floor(point.z));
            var section=new ChunkPos(pos);
            if(!plot.contains(section))continue;
            var chunk=plot.getChunk(plot.toLocal(section));
            if(chunk==null)continue;
            boolean deck=false;
            int layers=cabin?3:2;
            for(int layer=0;layer<layers;layer++,pos.move(Direction.DOWN)){
                var state=chunk.getBlockState(pos);
                if(state.isAir())continue;
                var shape=state.getCollisionShape(chunk,pos);
                // VoxelShape.max uses the next two axes in cyclic order.
                double top=shape.max(Direction.Axis.Y,point.z-pos.getZ(),point.x-pos.getX());
                double gap=point.y-pos.getY()-top;
                if(Math.abs(gap)<=tolerance)return true;
                if(gap>tolerance && gap<=CABIN_GAP)deck=true;
            }
            // A jump, a seat edge or a step can lift the feet off the floor.
            // Require *both* a deck and a roof on this aircraft in this exact
            // column. No grace timer follows a player onto the pavement.
            if(!cabin || !deck)continue;
            double crown=point.y+feet.getYsize();
            pos.setY(Mth.floor(crown-TRACKED_CONTACT));
            for(int layer=0;layer<4;layer++,pos.move(Direction.UP)){
                var state=chunk.getBlockState(pos);
                if(state.isAir())continue;
                var shape=state.getCollisionShape(chunk,pos);
                double bottom=shape.min(Direction.Axis.Y,point.z-pos.getZ(),point.x-pos.getX());
                double above=pos.getY()+bottom-crown;
                if(above>=-TRACKED_CONTACT && above<3)return true;
            }
        }
        return false;
    }
}
