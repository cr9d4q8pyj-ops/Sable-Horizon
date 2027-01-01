package com.vicoleagues.sablehorizon.airport;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeDynamics;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.NavigationData.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;
import static com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.*;
import static com.vicoleagues.sablehorizon.airport.RunwayTraffic.State.*;

/** One-way ground circuit and fixed-wing arrival. All motion goes through AirplaneDrive.
 * Binding.next stays at departure until clear, then follows waypoints to the next airport. */
public final class AirlineFlight {
    public enum Phase {
        STAND, TAXI_OUT, ENTRY, LINE_UP, ROLL, CLIMB, CRUISE, ORBIT, FINAL, FLARE, BRAKE, EXIT, TAXI_IN, GO_AROUND, REJECTED, EMERGENCY;
        public boolean airborne(){return switch(this){case CLIMB,CRUISE,ORBIT,FINAL,FLARE,GO_AROUND,EMERGENCY -> true;default -> false;};}
    }
    private Phase phase=STAND;
    private Runway field,arrival;
    private transient int noThrust,retryPower;
    private transient boolean routeValid;
    private transient long routeChecked=Long.MIN_VALUE;
    private RunwayTraffic traffic,alternateTraffic;
    private transient long armChecked=Long.MIN_VALUE;
    private String reason="";
    private int legs,aborts;
    private transient double lastRef,lastOffset,peakSpeed,peakOrder,entrySpeed;
    private transient int contactTicks,standStill;
    private transient double lastStandS=Double.NaN;
    private transient boolean restored;
    private AirlineFlight(Runway runway){field=Objects.requireNonNull(runway);}
    public Phase phase(){return phase;}
    public String reason(){return reason;}
    public Runway field(){return field;}
    public int legs(){return legs;}
    // Wheels require live terrain. On the ground leave the native storage and
    // unload checks enabled, including on the first physics step after a restart.
    public boolean flyOffline(Binding b){return !b.paused && phase.airborne();}
    public void unloaded(NavigationData data,Binding b){
        b.unavailableTicks=Math.min(201,b.unavailableTicks+1);
        if(b.unavailableTicks>=40 && b.berth!=null){b.berth=null;data.setDirty();}
        if(!phase.airborne()){b.stable=0;if(phase!=REJECTED)reason="UNKNOWN";}
    }
    public int aborts(){return aborts;}
    public void describe(CompoundTag tag,NavigationData data,Binding b){
        tag.putBoolean("Airline",true);
        tag.putBoolean("Scheduled",!b.paused&&!b.stopped());
        tag.putString("FlightReason",b.paused?"":reason);
        if(traffic!=null && !b.paused)traffic.describe(tag,reason);
        var station=data.stations.get(b.route.stops().get(airport(b)).station());
        var layout=station==null?null:station.settings().runway();
        int side=layout==null || layout.layout()==Runway.SINGLE?-1:layout.side(field);
        tag.putString("RunwayNumber",field.designator()+(side<0?"":side==0?" · A":" · B"));
        tag.putString("Airfield",station==null?"—":station.name());
        tag.putInt("Legs",legs);
        if(phase==CRUISE)tag.putInt("ScheduleSpeed",(int)Math.round(10*b.route.maxSpeed(b.next)));
        tag.putInt("AirSlot",b.holdingSlot+1);
        tag.putInt("WaitLeft",Math.max(0,b.route.stops().get(b.next).waitTicks()-b.waited+19)/20);
        tag.putBoolean("Reserved",b.berth!=null);
    }
    public static void check(NavigationData data,String dimension,NavigationRoute route){
        var ids=new HashSet<UUID>();
        var fields=new ArrayList<Runway>();
        for(int i=0;i<route.stops().size();i++){
            var stop=route.stops().get(i);
            var station=data.stations.get(stop.station());
            if(station==null || !station.dimension().equals(dimension))
                throw new IllegalArgumentException("第 "+(i+1)+" 站不存在或跨维度");
            if(stop.waypoint())continue;
            var r=station.settings().runway();
            if(station.settings().mode()!=TransportMode.AIRPLANE || r==null)
                throw new IllegalArgumentException("第 "+(i+1)+" 站「"+station.name()+"」尚未配置飞机跑道");
            if(route.cruiseHeight(i)<r.floor()+30)
                throw new IllegalArgumentException("第 "+(i+1)+" 站巡航高度至少为 Y="+(r.floor()+30));
            if(ids.add(station.id())){
                for(var old:fields)if(old.bounds().intersects(r.bounds()))throw new IllegalArgumentException("航线中有重叠的跑道");
                fields.add(r);
            }
        }
        if(ids.size()<2)throw new IllegalArgumentException("飞机航班需至少两座不同的机场");
    }
    public static boolean valid(NavigationData data,String dimension,NavigationRoute route){
        try{check(data,dimension,route);return true;}catch(IllegalArgumentException invalid){return false;}
    }
    private static Vector3d centre(ServerSubLevel sub){
        return sub.logicalPose().transformPosition(new Vector3d(sub.getMassTracker().getCenterOfMass()));
    }
    private static Direction nose(ServerSubLevel sub,BlockEntity cab){
        var markers=HeadingGuidance.scan(sub);
        if(markers.conflict())throw new IllegalStateException("看这里方向冲突");
        return markers.forward()!=null?markers.forward():cab.getBlockState().getValue(CockpitBlock.FACING);
    }
    private static boolean onStand(Runway r,Vector3d p,double heading,double offset){
        return Math.hypot(r.along(p.x,p.z)-r.stand(),r.right(p.x,p.z)-r.lane())<=2.75
                && Math.abs(FlightPath.wrap(heading-r.bearing()-Math.PI))<.20 && Math.abs(p.y-r.floor()-offset)<.55;
    }
    private static Runway parked(Runway layout,Vector3d p,double heading,double offset){
        var a=layout.primary();
        if(onStand(a,p,heading,offset))return a;
        var b=layout.alternate();
        return b!=null && onStand(b,p,heading,offset)?b:null;
    }
    // Local plot bounds do not grow when banking or turning. Keep one block clear per wingtip.
    private static int span(ServerSubLevel sub,Direction nose){
        var box=sub.getPlot().getBoundingBox();
        return nose.getAxis()==Direction.Axis.Z?box.width():box.maxZ()-box.minZ()+1;
    }
    private static Station tooNarrow(NavigationData data,Binding b,int required){
        for(var stop:b.route.stops()){
            if(stop.waypoint())continue;
            var station=data.stations.get(stop.station());
            if(station!=null && station.settings().runway()!=null && station.settings().runway().width()<required)
                return station;
        }
        return null;
    }
    public static AirlineFlight begin(NavigationData data,Binding b,ServerSubLevel sub,BlockEntity cab){
        var p=centre(sub);
        var drive=((CockpitControl)cab).airplane();
        if(drive.piloted())throw new IllegalStateException("请先退出手动驾驶");
        var d=drive.dynamics();
        if(d.nativeGear()<3)throw new IllegalStateException("自动航班需要至少三组可转向、制动的本模组起落架，外部轮架只提供接地信息");
        if(d.nativeContacts()<2 || d.speed()>.15)throw new IllegalStateException("请在等待位停稳后再绑定航班");
        b.forward=nose(sub,cab);
        int width=span(sub,b.forward)+2;
        var narrow=tooNarrow(data,b,width);
        if(narrow!=null)throw new IllegalStateException("「"+narrow.name()+"」跑道宽 "+narrow.settings().runway().width()+
                " 格，机宽 "+(width-2)+" 格，跑道至少需要 "+(width|1)+" 格");
        var direction=sub.logicalPose().orientation().transform(new Vector3d(b.forward.getStepX(),0,b.forward.getStepZ()));
        for(int i=0;i<b.route.stops().size();i++){
            var stop=b.route.stops().get(i);
            if(stop.waypoint())continue;
            var r=data.stations.get(stop.station()).settings().runway();
            r=parked(r,p,Math.atan2(direction.x,-direction.z),d.wheelOffset()>0?d.wheelOffset():p.y-sub.boundingBox().minY());
            if(r!=null){
                b.next=i;
                return new AirlineFlight(r);
            }
        }
        throw new IllegalStateException("请停妥在航线机位，机头朝向该机位对应的起飞反方向");
    }
    public boolean docked(Binding b,Station station,ServerSubLevel sub,CockpitControl cab){
        if(phase!=STAND || b.paused || b.stable<20 || station.settings().runway()==null || station.settings().runway().side(field)<0)return false;
        var d=cab.airplane().dynamics();
        return d.nativeContacts()>=2 && d.speed()<=.15 && onStand(field,centre(sub),d.heading(),d.wheelOffset());
    }
    public void suspend(Binding b){
        b.berth=null;if(phase!=REJECTED && phase!=EMERGENCY)reason="";RunwayTraffic.leave(b);
        if(phase==FINAL || phase==FLARE)phase=GO_AROUND;
    }
    public void resume(ServerLevel l,NavigationData data,Binding b,int index){
        if(!(SubLevelContainer.getContainer(l).getSubLevel(b.vehicle) instanceof ServerSubLevel sub)
                || !(NavigationService.cockpit(sub) instanceof CockpitControl c))
            throw new IllegalStateException("飞机未加载");
        var d=c.airplane().dynamics();
        var stop=b.route.stops().get(index);
        if(d.contacts()>0){
            // After a manual manoeuvre the old turn or rollout is no longer a safe reference.
            if(index==b.next && phase!=STAND && !phase.airborne() && phase!=REJECTED && phase!=ROLL
                    && onPath(centre(sub),d.heading()))return;
            var cm=centre(sub);
            var stand=stop.waypoint()?null:parked(data.stations.get(stop.station()).settings().runway(),cm,d.heading(),d.wheelOffset());
            // The pilot may have completed the leg manually after a rejected takeoff.
            // Rejoin only at a verified stand, never re-arm partway down a runway.
            if(stand==null && (phase==REJECTED || phase==EMERGENCY) && index==b.next && b.paused && d.nativeContacts()>=2 && d.speed()<=.15){
                int candidate=index;
                for(int n=1;n<b.route.stops().size();n++){
                    candidate=next(b,candidate);
                    var other=b.route.stops().get(candidate);
                    if(other.waypoint())continue;
                    var layout=data.stations.get(other.station()).settings().runway();
                    stand=parked(layout,cm,d.heading(),d.wheelOffset());
                    if(stand!=null){index=candidate;break;}
                }
            }
            if(stand==null)
                throw new IllegalStateException("请在选定机场的等待位恢复");
            select(stand);
            phase=STAND;arrival=null;reason="";routeChecked=Long.MIN_VALUE;
        }else{
            if(!d.sensed() || d.wings()==0 || d.unbalanced() || d.rotateSpeed()>17 || d.misaligned()>0)
                throw new IllegalStateException("请先检查主翼及左右翼面平衡");
            if(d.speed()<d.rotateSpeed()*.8)throw new IllegalStateException("请先恢复可飞空速");
            if(index==b.next && (phase==ROLL || phase==CLIMB)){
                phase=CLIMB;
                return;
            }
            phase=CRUISE;
        }
        b.next=index;b.berth=null;RunwayTraffic.leave(b);
        if(phase==CRUISE)destination(data,b);
    }
    private boolean onPath(Vector3d p,double heading){
        double s=field.along(p.x,p.z),t=field.right(p.x,p.z);
        if(!field.pavement((int)Math.round(s),(int)Math.round(t)))return false;
        if(phase==ENTRY || phase==EXIT){
            double a=s-(phase==ENTRY?field.entry():field.exit()),c=t-.5*field.lane();
            return (phase==ENTRY?a:-a)<3 && Math.abs(Math.hypot(a,c)-field.radius())<3
                    && Math.abs(FlightPath.wrap(heading-field.bearing()-Math.atan2(a*field.hand(),-c*field.hand())))<.3;
        }
        boolean inbound=phase==TAXI_IN || phase==TAXI_OUT;
        double tangent=inbound?Math.PI+Math.atan2(field.taxi(s+1)-field.taxi(s-1),2):0;
        return Math.abs(t-(inbound?field.taxi(s):0))<3
                && Math.abs(FlightPath.wrap(heading-field.bearing()-tangent))<.3
                && (phase!=TAXI_IN || s>field.stand()-.3);
    }
    private static int next(Binding b,int index){return (index+1)%b.route.stops().size();}
    private static int airport(Binding b){
        return airport(b,b.next);
    }
    private static int airport(Binding b,int i){
        for(int n=0;n<b.route.stops().size() && b.route.stops().get(i).waypoint();n++)i=next(b,i);
        return i;
    }
    private void select(Runway arm){
        field=arm;
        traffic=alternateTraffic=null;
        armChecked=Long.MIN_VALUE;
    }
    /** Change circuit only in cruise or holding, before final clearance. Never
     * transfer the lock or lose queue priority when a parked plane blocks one side. */
    private void chooseFreeSide(ServerLevel l,NavigationData data,Binding b,ServerSubLevel sub,Runway layout){
        if(layout.layout()==Runway.SINGLE || b.berth!=null || b.route.stops().get(b.next).waypoint())return;
        long now=l.getGameTime();
        if(armChecked!=Long.MIN_VALUE && now-armChecked<40)return;
        armChecked=now;
        if(inspect(l,data,b,sub,false)==CLEAR)return;
        var other=layout.side(field)==0?layout.alternate():layout.primary();
        if(alternateTraffic==null)alternateTraffic=new RunwayTraffic(other);
        if(alternateTraffic.inspect(l,data,b,sub,true)!=CLEAR)return;
        var old=traffic;
        field=other;traffic=alternateTraffic;alternateTraffic=old;
        phase=CRUISE;
        data.setDirty();
    }
    private void destination(NavigationData data,Binding b){
        var target=data.stations.get(b.route.stops().get(airport(b)).station());
        if(target!=null && target.settings().mode()==TransportMode.AIRPLANE && target.settings().runway()!=null){
            select(target.settings().runway().primary());
        }
    }
    public void update(ServerLevel l,NavigationData data,Binding b,ServerSubLevel sub,BlockEntity cab){
        b.unavailableTicks=0;
        var drive=((CockpitControl)cab).airplane();
        if(drive.piloted()){suspend(b);b.paused=true;b.status="PAUSED";return;}
        if(b.forward==null)b.forward=nose(sub,cab);
        var d=drive.dynamics();
        // A restored cockpit needs one physics sample before its geometry is known.
        if(!d.sensed()){b.status="PLANE_CHECK";return;}
        if(d.rotateSpeed()>0)lastRef=d.rotateSpeed();
        if(d.gear()>0)lastOffset=d.wheelOffset();
        if(phase==CRUISE || phase==ORBIT){
            var target=data.stations.get(b.route.stops().get(airport(b)).station());
            if(target!=null && target.dimension().equals(b.dimension) && target.settings().mode()==TransportMode.AIRPLANE
                    && target.settings().runway()!=null){
                var layout=target.settings().runway();
                if(layout.side(field)<0){
                    destination(data,b);
                    RunwayTraffic.leave(b);
                    phase=CRUISE;
                    data.setDirty();
                }
                chooseFreeSide(l,data,b,sub,layout);
            }
        }
        noThrust=d.contacts()>0 && drive.powered() && drive.left()+drive.right()<=0 ? Math.min(20,noThrust+1) : 0;
        var p=centre(sub);
        var path=new FlightPath(field,d,field.along(p.x,p.z),field.right(p.x,p.z),p.y-field.floor()-lastOffset,lastRef);
        b.speed=d.speed();
        b.error=Math.hypot(path.s()-field.stand(),path.t()-field.lane());
        var before=phase;
        int segment=b.next;
        var previous=b.berth;
        var order=step(l,data,b,sub,p,path);
        recordPhase(before,segment,b,d,order);
        if(before!=phase || segment!=b.next || !Objects.equals(previous,b.berth))data.setDirty();
        b.status="PLANE_"+phase.name();
        drive.serve(b.forward,order,l.getGameTime());
        restored=false;
    }
    private static double round(double v){return Math.round(v*100)/100d;}
    // step() advances b.next inside the waypoint radius. The outgoing order
    // and measured speed still belong to the segment selected before step().
    private void recordPhase(Phase before,int segment,Binding b,AirframeDynamics d,FlightOrder order){
        if(before!=CRUISE){
            peakOrder=peakSpeed=0;
        }else{
            if(peakOrder==0)entrySpeed=d.speed();
            peakSpeed=Math.max(peakSpeed,d.speed());
            if(phase==CRUISE)peakOrder=Math.max(peakOrder,order.speed());
            if(phase!=CRUISE || segment!=b.next){
                if(peakOrder>0)
                    SableHorizon.LOG.info("AIRLINE cruise leg={} requested={} targetPeak={} actualPeak={} m/s stop={} entry={} exit={}",
                            legs+1,com.vicoleagues.sablehorizon.navigation.FlightLimits.display(b.route.maxSpeed(segment)),round(peakOrder),round(peakSpeed),segment+1,
                            round(entrySpeed),round(d.speed()));
                peakOrder=peakSpeed=0;
            }
        }
        if(before==phase)return;
        if(phase==REJECTED || phase==GO_AROUND || phase==EMERGENCY)
            SableHorizon.LOG.info("AIRLINE {} -> {} runway={} reason={} speed={} m/s",before,phase,field.designator(),reason,round(d.speed()));
    }
    private RunwayTraffic.State inspect(ServerLevel l,NavigationData data,Binding b,ServerSubLevel sub,boolean fresh){
        if(traffic==null)traffic=new RunwayTraffic(field);
        return traffic.inspect(l,data,b,sub,fresh||restored);
    }
    private FlightOrder waitAt(FlightPath x,String why){
        reason=why;
        return FlightOrder.brake(x.d().heading());
    }
    private boolean validDeparture(ServerLevel l,NavigationData data,Binding b,boolean commit){
        long now=l.getGameTime();
        if(commit || routeChecked==Long.MIN_VALUE || now-routeChecked>=20){
            routeValid=valid(data,b.dimension,b.route);
            routeChecked=now;
        }
        return routeValid;
    }
    private FlightOrder reject(FlightPath x,String why){
        phase=REJECTED;
        return waitAt(x,why);
    }
    private FlightOrder around(Binding b,FlightPath x,String why){
        b.berth=null;phase=GO_AROUND;reason=why;aborts++;
        return x.takeoff(true);
    }
    private FlightOrder step(ServerLevel l,NavigationData data,Binding b,ServerSubLevel sub,Vector3d p,FlightPath x){
        var d=x.d();
        var stop=b.route.stops().get(b.next);
        var station=data.stations.get(b.route.stops().get(airport(b)).station());
        var state=RunwayTraffic.stationState(l,station,field);
        int span=span(sub,b.forward);
        boolean fits=span+2<=field.width();
        double s=x.s(),t=x.t(),h=x.h(),ref=x.ref();
        if(phase==REJECTED){
            if(d.speed()<.15)b.berth=null;
            return waitAt(x,reason.isEmpty()?"TAKEOFF":reason);
        }
        String issue=d.wings()==0?"NO_WING":d.unbalanced()?"UNBALANCED":ref>17?"WING_LOAD":
                d.nativeGear()<3 || d.elevators()==0 || d.rudders()==0 || d.ailerons()==0 || d.misaligned()!=0?"CHECK":"";
        boolean ready=issue.isEmpty();
        // An extreme area loss can make the rotation reference larger than
        // any valid flight order. Cancel path following before using it.
        boolean critical=d.wings()==0 || d.unbalanced() || ref>25;
        if(phase==EMERGENCY || critical && (phase.airborne() || phase==ROLL)){
            if(phase!=EMERGENCY){reason=issue;phase=EMERGENCY;}
            b.berth=null;
            RunwayTraffic.leave(b);
            if(d.contacts()>0)return reject(x,reason);
            return new FlightOrder(FlightOrder.Mode.GLIDE,d.heading(),0,d.worldY(),0,0);
        }
        if(phase!=GO_AROUND)reason="";
        if(noThrust>=10 && phase==TAXI_OUT && onStand(field,p,d.heading(),lastOffset) && d.speed()<=.15){
            phase=STAND;
            retryPower=50;
            b.stable=20;b.waited=stop.waitTicks();
        }
        if(phase==STAND){
            b.berth=null;
            if(!onStand(field,p,d.heading(),lastOffset) || d.nativeContacts()<2 || d.speed()>.15){
                b.stable=b.waited=0;
                return waitAt(x,"PARK");
            }
            b.stable=Math.min(20,b.stable+1);
            if(b.stable<20)return waitAt(x,"PARK");
            if(b.waited<stop.waitTicks()){b.waited++;return waitAt(x,"DWELL");}
        }
        if(phase==STAND || phase==TAXI_OUT || phase==ENTRY || phase==LINE_UP){
            if(!fits || tooNarrow(data,b,span+2)!=null)return waitAt(x,"WIDTH");
            if(!ready)return waitAt(x,issue);
            if(state!=CLEAR)return waitAt(x,state.name());
            if(stop.waitForSignal() && !DepartureSignal.powered(l,station,b.vehicle))return waitAt(x,"SIGNAL");
            if(retryPower>0){retryPower--;return waitAt(x,"POWER");}
            boolean aligned=phase==LINE_UP && s>field.entry()+14 && Math.abs(t)<1.4 && Math.abs(x.heading())<.075;
            if(!validDeparture(l,data,b,aligned))return waitAt(x,"MISSING");
            var permit=inspect(l,data,b,sub,false);
            if(permit==CLEAR && (phase==STAND || aligned)){
                if(phase==STAND && !validDeparture(l,data,b,true))return waitAt(x,"MISSING");
                permit=inspect(l,data,b,sub,true);
            }
            if(permit!=CLEAR)return waitAt(x,permit.name());
            b.berth=station.id();
            if(phase==STAND){b.stable=b.waited=0;phase=TAXI_OUT;}
            if(phase==TAXI_OUT && s<=field.entry())phase=ENTRY;
            if(phase==ENTRY && s>=field.entry() && Math.abs(t)<field.radius())phase=LINE_UP;
            if(aligned){
                // Preserve the intended orbit if the destination disappears during the takeoff roll.
                int arrivalIndex=airport(b,next(b,b.next));
                arrival=data.stations.get(b.route.stops().get(arrivalIndex).station()).settings().runway().primary();
                phase=ROLL;
            }
            if(noThrust>=10)reason="POWER";
            if(phase==TAXI_OUT)return x.outbound();
            if(phase==ENTRY)return x.curve(true);
            if(phase==LINE_UP){
                if(s>field.entry()+38)return waitAt(x,"ALIGN");
                return FlightOrder.taxi(x.straight(t,Math.clamp(8+.55*(s-field.entry()),8,20)),2.9,0);
            }
        }
        if(phase==ROLL){
            if(h>.45 && d.contacts()==0)phase=CLIMB;
            else if(d.contacts()>0){
                // Signal loss after commitment is not an obstacle. Reject only on the ground.
                if(s>field.exit()-24 && d.speed()<ref || s>field.exit())return reject(x,"TAKEOFF");
                if(d.speed()<ref*.9){
                    if(!fits)return reject(x,"WIDTH");
                    if(!ready || noThrust>=6)return reject(x,ready?"POWER":issue);
                    if(state==CLEAR)state=inspect(l,data,b,sub,false);
                    if(state!=CLEAR)return reject(x,state.name());
                    b.berth=station.id();
                }
            }
            return x.takeoff(false);
        }
        if(phase==CLIMB || phase==GO_AROUND){
            double departure=phase==CLIMB?x.cruiseSpeed(b.route.maxSpeed(next(b,b.next))):0;
            if(h>14)b.berth=null;
            if(h>14 && s>field.length()+15){
                if(phase==CLIMB){
                    b.next=next(b,b.next);
                    if(arrival!=null){select(arrival);arrival=null;}
                    destination(data,b);
                }
                phase=CRUISE;
            }
            if(departure>ref*FlightOrder.FAST_RATIO)return x.climbOut(departure);
            return x.takeoff(true);
        }
        if(phase==CRUISE || phase==ORBIT){
            b.berth=null;
            double cruise=x.cruiseSpeed(b.route.maxSpeed(b.next));
            double y=Math.max(b.route.cruiseHeight(b.next),x.gateHeight());
            if(stop.waypoint()){
                var wp=data.stations.get(stop.station());
                if(wp!=null && wp.dimension().equals(b.dimension)){
                    double dx=wp.pos().getX()+.5-p.x,dz=wp.pos().getZ()+.5-p.z;
                    double range=Math.hypot(dx,dz),course=Math.atan2(dx,-dz);
                    int nextIndex=next(b,b.next);
                    var following=b.route.stops().get(nextIndex);
                    double speed;
                    if(cruise>ref*FlightOrder.FAST_RATIO){
                        var nextFix=following.waypoint()?data.stations.get(following.station()):null;
                        var target=nextFix==null?field.centre():nextFix.pos();
                        double onward=Math.atan2(target.getX()-wp.pos().getX(),wp.pos().getZ()-target.getZ());
                        double limit=x.cruiseSpeed(b.route.maxSpeed(nextIndex));
                        if(!following.waypoint())
                            limit=x.arrivalSpeed(limit,Math.hypot(target.getX()-wp.pos().getX(),target.getZ()-wp.pos().getZ())-Math.abs(field.orbit()));
                        speed=x.waypointSpeed(course,cruise,range,onward,limit);
                    }else speed=x.cornerSpeed(course,cruise);
                    if(range<FlightPath.WAYPOINT_RADIUS)b.next=nextIndex;
                    return new FlightOrder(FlightOrder.Mode.AIR,course,speed,y,0,0);
                }
                reason="MISSING";
            }
            double distance=x.radial();
            if(distance<100)phase=ORBIT;
            int slot=distance<280 && !stop.waypoint() && state!=MISSING && fits && ready?RunwayTraffic.queue(l,data,b):0;
            if(state==MISSING || !fits || !ready)RunwayTraffic.leave(b);
            if(slot==0 && state==CLEAR && fits && ready && !stop.waypoint() && x.aligned()){
                var permit=inspect(l,data,b,sub,true);
                if(permit==CLEAR){
                    RunwayTraffic.leave(b);b.berth=station.id();phase=FINAL;
                    return x.approach(false);
                }
                state=permit;
            }
            if(phase==ORBIT && slot==0 && state==CLEAR)state=inspect(l,data,b,sub,false);
            if(state!=CLEAR)reason=state.name();
            else if(!fits)reason="WIDTH";
            else if(!ready)reason=issue;
            else if(slot>0)reason="QUEUE";
            double k=Math.clamp((distance-100)/260,0,1);
            double assigned=Math.min(l.getMaxBuildHeight()-6,x.gateHeight()*(1-k)+y*k+slot*12);
            double range=phase==ORBIT?Math.min(distance,100):distance;
            return x.orbit(x.arrivalSpeed(cruise,range),assigned);
        }
        if(phase==FINAL || phase==FLARE){
            if(d.contacts()>0 && s>=0 && Math.abs(t)<Math.min(10,field.margin())){
                phase=BRAKE;contactTicks=standStill=0;lastStandS=Double.NaN;
            }else{
                if(state==CLEAR)state=inspect(l,data,b,sub,false);
                if(state!=CLEAR)return around(b,x,state.name());
                if(!fits)return around(b,x,"WIDTH");
                if(!ready || x.unstable())return around(b,x,ready?"UNSTABLE":"CHECK");
                if(h<x.flareHeight() && s>-8)phase=FLARE;
                return x.approach(phase==FLARE);
            }
        }
        if(phase==BRAKE || phase==EXIT || phase==TAXI_IN){
            if(state==CLEAR)state=inspect(l,data,b,sub,false);
            if(state!=CLEAR){contactTicks=0;return waitAt(x,state.name());}
            int release=Math.max(24,field.margin()+(span+1)/2+1);
            if(phase==BRAKE || phase==EXIT && Math.abs(t)<=release)b.berth=station.id();
            if(noThrust>=10)reason="POWER";
            if(phase==BRAKE && s>=field.exit())phase=EXIT;
            if(phase==EXIT && Math.abs(t)>release)b.berth=null;
            if(phase==EXIT && s<=field.exit() && Math.abs(t)>field.radius())phase=TAXI_IN;
            if(phase==BRAKE)return x.rollout();
            if(phase==EXIT)return x.curve(false);
            b.berth=null;
            // At distant world coordinates a small wheel velocity can be rounded to
            // zero travel. Brake on the painted mark instead of creeping forever. Still
            // require the measured stop, heading and wheel contacts before arrival.
            boolean inBay=d.nativeContacts()>=2 && onStand(field,p,d.heading(),lastOffset);
            if(inBay && Math.abs(s-field.stand())<1.2 && Math.abs(s-lastStandS)<.002)standStill++;
            else standStill=0;
            lastStandS=s;
            if(inBay && d.speed()<=.15){
                if(++contactTicks>=4){phase=STAND;legs++;b.waited=b.stable=0;}
            }else contactTicks=0;
            return standStill>=10 || contactTicks>0 ? FlightOrder.brake(x.taxiCourse()) : x.toStand();
        }
        throw new IllegalStateException("无效航班阶段");
    }
    public CompoundTag save(){
        var tag=new CompoundTag();
        tag.putString("Phase",phase.name());tag.put("Field",field.save());
        tag.putInt("Legs",legs);tag.putInt("Aborts",aborts);
        if(arrival!=null)tag.put("Arrival",arrival.save());
        if(phase==REJECTED || phase==GO_AROUND || phase==EMERGENCY)tag.putString("Reason",reason);
        return tag;
    }
    public static AirlineFlight load(CompoundTag tag){
        var flight=new AirlineFlight(Runway.load(tag.getCompound("Field")));
        flight.phase=Phase.valueOf(tag.getString("Phase"));flight.restored=true;
        if(tag.contains("Arrival"))flight.arrival=Runway.load(tag.getCompound("Arrival"));
        if(flight.phase==REJECTED || flight.phase==GO_AROUND || flight.phase==EMERGENCY)flight.reason=tag.getString("Reason");
        flight.legs=Math.max(0,tag.getInt("Legs"));flight.aborts=Math.max(0,tag.getInt("Aborts"));
        return flight;
    }
}
