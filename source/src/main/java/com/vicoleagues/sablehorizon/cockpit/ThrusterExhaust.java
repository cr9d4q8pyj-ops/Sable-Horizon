package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.control.PilotMenu;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** World-space nozzle shared by the server's slipstream and client particles. */
public record ThrusterExhaust(Vec3 origin, Vec3 axis, SubLevel body) {
    public static ThrusterExhaust at(ShaftThruster.Motor motor){
        var level=motor.getLevel();
        if(level==null || !motor.primary() || motor.isRemoved())return null;
        var face=motor.getBlockState().getValue(ShaftThruster.FACING);
        var normal=new Vector3d(face.getStepX(),face.getStepY(),face.getStepZ());
        var outlet=motor.center().fma(.51,normal);
        var pos=motor.getBlockPos();
        var container=SubLevelContainer.getContainer(level);
        SubLevel body=null;
        if(container!=null && container.inBounds(pos)){
            var plot=container.getPlot(pos.getX()>>4,pos.getZ()>>4);
            if(plot==null || plot.getSubLevel()==null || plot.getSubLevel().isRemoved())return null;
            var sub=plot.getSubLevel();
            var pose=sub.logicalPose();
            pose.transformPosition(outlet);
            pose.orientation().transform(normal);
            body=sub;
        }
        if(!normal.isFinite() || !outlet.isFinite())return null;
        return new ThrusterExhaust(new Vec3(outlet.x,outlet.y,outlet.z),new Vec3(normal.x,normal.y,normal.z),body);
    }

    /** Run on the ordinary game tick only. Physics substeps must never multiply player impulses. */
    public static void pulse(ShaftThruster.Motor motor,List<ServerPlayer> players){
        if(players.isEmpty() || !(motor.getLevel() instanceof ServerLevel level))return;
        double power=motor.exhaustPower();
        if(!(power>0))return;
        var jet=at(motor);
        if(jet==null)return;
        int size=motor.size();
        double speed=Math.sqrt(power);
        double reach=1+(3+size)*speed;
        for(var player:players){
            if(player.level()!=level || player.distanceToSqr(jet.origin)>100 || !player.isAlive()
                    || player.isPassenger() || player.isSpectator() || player.isSleeping()
                    || player.getAbilities().flying || player.noPhysics)continue;
            if(jet.body!=null && player.containerMenu instanceof PilotMenu pilot && pilot.controls(jet.body.getUniqueId()))continue;
            jet.push(level,player,size,speed,reach);
        }
    }

    private void push(ServerLevel level,ServerPlayer player,int size,double speed,double reach){
        // Test the stream against the torso or legs, including low nozzles on landing gear.
        var box=player.getBoundingBox();
        var center=box.getCenter();
        double projectedY=origin.y+axis.y*center.subtract(origin).dot(axis);
        double margin=Math.min(.05,box.getYsize()*.25);
        var target=new Vec3(center.x,Math.clamp(projectedY,box.minY+margin,box.maxY-margin),center.z);
        var offset=target.subtract(origin);
        double depth=offset.dot(axis);
        if(depth<=0 || depth>=reach)return;
        double radius=.39*size+player.getBbWidth()*.5+.10*depth;
        double radial=Math.max(0,offset.lengthSqr()-depth*depth)/(radius*radius);
        if(radial>=1)return;
        double decay=(1-depth/reach)*(1-.65*radial);
        double impulse=(.23+.07*size)*speed*decay;
        // Cap the component along the jet. Crossing streams cannot keep accelerating
        // a player upwards, and a player moving faster than the air is never braked.
        double limit=.60-.27*Math.abs(axis.y);
        impulse=Math.min(impulse,limit-player.getDeltaMovement().dot(axis));
        if(!(impulse>.003))return;
        // Test the host hull directly. The global clip can miss it on the
        // tick a plot is moved or resized, before its spatial index catches up.
        if(body!=null && blockedByHull(level,target))return;
        var start=BlockPos.containing(origin);
        var end=BlockPos.containing(target);
        if(!level.hasChunksAt(BlockPos.min(start,end),BlockPos.max(start,end)))return;
        var hit=level.clip(new ClipContext(origin,target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        if(hit.getType()!=HitResult.Type.MISS)return;
        player.push(axis.x*impulse,axis.y*impulse,axis.z*impulse);
        player.hurtMarked=true;
    }

    private Vec3 local(Vec3 world){
        var p=body.logicalPose().transformPositionInverse(new Vector3d(world.x,world.y,world.z));
        return new Vec3(p.x,p.y,p.z);
    }

    private boolean blockedByHull(ServerLevel level,Vec3 target){
        var from=local(origin);
        var to=local(target);
        var container=SubLevelContainer.getContainer(level);
        return BlockGetter.traverseBlocks(from,to,container,(plots,pos)->{
            var holder=plots.getChunkHolder(new ChunkPos(pos));
            if(holder==null || holder.getChunk()==null)return null;
            var state=holder.getChunk().getBlockState(pos);
            return !state.isAir() && state.getCollisionShape(level,pos).clip(from,to,pos)!=null?Boolean.TRUE:null;
        },plots->Boolean.FALSE);
    }
}
