package com.vicoleagues.sablehorizon.navigation;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3d;

/** Live terrain or saved heights. Never issue world tickets, teleport, or overwrite the route. */
public final class TerrainPilot {
    public record Scan(int high, int low, boolean complete, boolean solid, boolean overBudget, boolean live, double knownDistance) {}
    private String stopReason;
    private double limit;
    private int leg=-1, raised;
    private long nextScan;
    private Scan scan;
    private double scanX,scanZ,surveyed;
    private boolean reachedGoal;
    private Vector3d brake;
    private boolean landed;
    private FlightLeg.Phase phase;
    private boolean waiting;
    int cruise;
    boolean landing,contact,blocked;
    double clearance;
    public void reset(){leg=-1;raised=Integer.MIN_VALUE;nextScan=0;scan=null;brake=null;landed=false;}

    // A heightmap query is O(1) regardless of mountain height. The projected footprint
    // includes both ends of the braking corridor and the swept radius of turns.
    public static Scan scan(ServerLevel level,double x0,double x1,double z0,double z1,boolean pad){
        return corridor(level,x0,x1,z0,z1,pad,0,0,0,0,0);
    }
    private static final Scan LIMIT=new Scan(0,0,false,false,true,false,0);
    private static Scan corridor(ServerLevel level,double x0,double x1,double z0,double z1,boolean pad,
                                 double ox,double oz,double dx,double dz,double radius){
        long start=System.nanoTime();
        int minX=(int)Math.floor(x0),maxX=(int)Math.floor(x1);
        int minZ=(int)Math.floor(z0),maxZ=(int)Math.floor(z1);
        if((maxX-minX+1L)*(maxZ-minZ+1L)>(pad?8192:32768))return LIMIT;
        var cache=TerrainCache.of(level);
        int high=Integer.MIN_VALUE,low=Integer.MAX_VALUE,count=0;
        boolean live=true,solid=true;
        double unknown=Double.POSITIVE_INFINITY;
        double len2=Math.max(.000001,dx*dx+dz*dz);
        // Include partially intersected columns, even at diagonal wing tips.
        double r2=Math.pow(radius+Math.sqrt(.5),2);
        long now=level.getGameTime();
        var pos=new BlockPos.MutableBlockPos();
        for(int cx=minX>>4;cx<=maxX>>4;cx++)for(int cz=minZ>>4;cz<=maxZ>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            net.minecraft.util.SimpleBitStorage heights=null;
            boolean first=true;
            for(int x=Math.max(minX,cx*16);x<=Math.min(maxX,cx*16+15);x++)
                for(int z=Math.max(minZ,cz*16);z<=Math.min(maxZ,cz*16+15);z++){
                    if(radius>0){
                        double a=x+.5-ox,b=z+.5-oz,t=Math.clamp((a*dx+b*dz)/len2,0,1);
                        a-=t*dx;b-=t*dz;
                        if(a*a+b*b>r2)continue;
                    }
                    if(++count>8192)return LIMIT;
                    if(first){
                        first=false;
                        long key=net.minecraft.world.level.ChunkPos.asLong(cx,cz);
                        if(chunk!=null)cache.live(key,now,chunk);
                        else{
                            live=false;
                            double distance=pad?0:Math.max(0,Math.hypot(cx*16+8-ox,cz*16+8-oz)-radius-11.314);
                            heights=cache.lookup(level,key,now,distance);
                        }
                    }
                    if(chunk==null&&heights==null){
                        unknown=Math.min(unknown,pad?0:Math.max(0,Math.hypot(x+.5-ox,z+.5-oz)-radius-.708));
                        continue;
                    }
                    int top=chunk!=null?chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x&15,z&15)+1:
                            level.getMinBuildHeight()+heights.get((z&15)*16+(x&15));
                    high=Math.max(high,top);low=Math.min(low,top);
                    if(pad&&chunk!=null){
                        var state=chunk.getBlockState(pos.set(x,top-1,z));
                        if(!state.getFluidState().isEmpty()||!state.isCollisionShapeFullBlock(chunk,pos))solid=false;
                    }
                }
        }
        cache.sample(System.nanoTime()-start,count);
        return new Scan(high,low,Double.isInfinite(unknown),solid,false,live,unknown);
    }

    // Split a long diagonal into narrow swept capsules. This bounds both height samples
    // and chunks touched per query. If the budget runs out the known length, never the
    // selected speed, is the boundary of the movement authority.
    private Scan forward(ServerLevel level,Vector3d point,double dx,double dz,double radius,double look){
        scanX=point.x;scanZ=point.z;surveyed=0;reachedGoal=false;
        double distance=Math.hypot(dx,dz);
        double along=Math.min(look,distance);
        int high=Integer.MIN_VALUE,low=Integer.MAX_VALUE;
        boolean live=true;
        long budget=65536;
        // Short craft have room for a longer sweep within the same sample budget.
        int stride=(int)Math.min(112,Math.floor((7900-Math.PI*Math.pow(radius+1.5,2))/(2*radius+3)));
        if(stride<1)return LIMIT;
        double ux=dx/Math.max(.0001,distance),uz=dz/Math.max(.0001,distance);
        do {
            double span=Math.min(stride,along-surveyed);
            long cost=(long)Math.ceil(Math.PI*Math.pow(radius+1.5,2)+(2*radius+3)*span);
            if(budget<cost)break;
            budget-=cost;
            double x=point.x+ux*surveyed,z=point.z+uz*surveyed,a=span*ux,b=span*uz;
            var slice=corridor(level,x-radius+Math.min(0,a),x+radius+Math.max(0,a),
                    z-radius+Math.min(0,b),z+radius+Math.max(0,b),false,x,z,a,b,radius);
            if(slice.overBudget())return LIMIT;
            high=Math.max(high,slice.high());low=Math.min(low,slice.low());live&=slice.live();
            if(!slice.complete()){
                surveyed+=Math.min(span,slice.knownDistance());
                return new Scan(high,low,false,true,false,live,surveyed);
            }
            surveyed+=span;
        }while(surveyed<along);
        reachedGoal=surveyed>=distance;
        return new Scan(high,low,true,true,false,live,Double.POSITIVE_INFINITY);
    }

    void plan(ServerLevel level,NavigationData.Binding b,BoundingBox3dc box,Vector3d point,Vector3d goal,boolean queue) {
        if(leg!=b.next||waiting!=queue){reset();leg=b.next;waiting=queue;}
        var current=b.flight.phase();
        if(phase!=current){phase=current;scan=null;brake=null;}
        boolean descent=!queue&&(phase==FlightLeg.Phase.DESCENDING||phase==FlightLeg.Phase.HOLDING);
        int base=queue?(int)Math.ceil(goal.y):b.route.cruiseHeight(b.next);
        cruise=Math.max(base,raised);
        landing=contact=blocked=false;
        double below=point.y-box.minY(),above=box.maxY()-point.y;
        double acceleration=b.route.maxAcceleration();
        double request=b.route.maxSpeed(b.next);
        double maxV=AirshipSpeed.command(request,b.speed,acceleration);
        double look=AirshipSpeed.horizon(request,b.speed,acceleration);
        if(scan==null||level.getGameTime()>=nextScan){
            int interval=descent?2:4;
            long now=level.getGameTime();
            nextScan=now+interval-Math.floorMod(now-b.vehicle.hashCode(),interval);
            double dx=goal.x-point.x,dz=goal.z-point.z;
            if(descent){
                // Ignore numerical noise on the exact edges of a block-aligned hull.
                scan=scan(level,box.minX()+dx+.05,box.maxX()+dx-.05,box.minZ()+dz+.05,box.maxZ()+dz-.05,true);
            }else{
                double rx=Math.max(point.x-box.minX(),box.maxX()-point.x);
                double rz=Math.max(point.z-box.minZ(),box.maxZ()-point.z);
                double radius=Math.hypot(rx,rz)+.6;
                scan=forward(level,point,dx,dz,radius,look);
            }
        }
        limit=queue?Math.min(maxV,8):maxV;
        if(!descent && !reachedGoal){
            double left=surveyed-Math.hypot(point.x-scanX,point.z-scanZ);
            limit=Math.min(limit,AirshipSpeed.safe(left,acceleration));
        }
        stopReason="TERRAIN_BLOCKED";
        if(scan.overBudget()){
            blocked=true;stopReason="TERRAIN_LIMIT";
        }else if(!scan.complete()){
            // The last completed slice may be used while the next heightmap loads.
            if(descent||limit<Math.min(.5,maxV)||b.speed>limit+.15){
                blocked=true;stopReason="TERRAIN_PENDING";
            }
        }
        if(!blocked && scan.high()!=Integer.MIN_VALUE){
            if(descent){
                clearance=box.minY()-scan.high();
                double floorError=goal.y-below-scan.high();
                if(floorError<.4&&!scan.live()){
                    blocked=true;stopReason="TERRAIN_PENDING";
                }else if(floorError<.4){
                    blocked=!scan.complete()||!scan.solid()||scan.low()!=scan.high()||Math.abs(floorError)>.35;
                    landing=!blocked;
                    contact=landing&&clearance<=.065&&clearance>-.12;
                }
            }else{
                int required=(int)Math.ceil(scan.high()+below+2);
                if(required+above>=level.getMaxBuildHeight())blocked=true;
                else if(required>base)raised=Math.max(raised,required);
                cruise=Math.max(base,raised);
            }
        }
        if(!descent&&cruise+above>=level.getMaxBuildHeight())blocked=true;
        if(blocked || (!descent && (queue||phase==FlightLeg.Phase.CRUISING) && raised>base && point.y<cruise-.45)){
            if(brake==null)brake=new Vector3d(point);
            if(!blocked)brake.y=cruise;
        }else brake=null;
        if(landing&&!contact)b.flight.resetStability();
    }

    boolean intercept(NavigationData.Binding b,com.vicoleagues.sablehorizon.cockpit.CockpitControl control){
        if(brake!=null){
            b.flight.resetStability();b.stalled=0;b.bestError=Double.POSITIVE_INFINITY;
            b.status=blocked?stopReason:"AVOIDING_TERRAIN";
            control.navigateTo(brake,b.orientation);return true;
        }
        double speed=limit;
        if(landing)speed=Math.min(speed,clearance<1.6?.38:Math.min(2,Math.sqrt(Math.max(.1,clearance)*.8)));
        control.configureNavigation(Math.max(.1,speed),b.route.maxAcceleration());
        return false;
    }

    boolean park(NavigationData.Binding b,com.vicoleagues.sablehorizon.cockpit.CockpitControl control){
        if(contact&&("AT_STATION".equals(b.status)||"WAITING_SIGNAL".equals(b.status))){
            if(!landed)control.stopCockpit();
            landed=true;
            return true;
        }
        landed=false;
        return false;
    }
}
