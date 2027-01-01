package com.vicoleagues.sablehorizon.airport;

import com.vicoleagues.sablehorizon.aero.AirframeDynamics;
import com.vicoleagues.sablehorizon.navigation.FlightLimits;
import static com.vicoleagues.sablehorizon.airport.FlightOrder.Mode.*;

/** Local coordinates of the mass centre. Curved paths supply heading and turn rate.
 * Heights use wheel-plane clearance above the surveyed pavement, even before it loads. */
record FlightPath(Runway r,AirframeDynamics d,double s,double t,double h,double ref){
    static double wrap(double x){return Math.atan2(Math.sin(x),Math.cos(x));}
    double heading(){return wrap(d.heading()-r.bearing());}
    double groundY(){return r.floor()+d.wheelOffset();}
    double gateHeight(){return groundY()+26;}
    double landingSpeed(){return ref*1.055;}
    double straight(double offset,double look){return r.bearing()-Math.atan2(offset,look);}
    // A 1.21.1 player's steady sprint on normal blocks, without jumping or effects.
    private static final double TURN=2.6,STRAIGHT=5.61;
    private double taxiLimit(){
        if(r.guides().isEmpty())return STRAIGHT;
        // Preview curvature three metres ahead. A guide on a straight line costs
        // nothing. On tight bends limit lateral acceleration to about 1 m/s².
        double bend=Math.abs(r.taxi(s+2)-2*r.taxi(s-3)+r.taxi(s-8))/25;
        return bend*STRAIGHT*STRAIGHT<=1?STRAIGHT:Math.max(TURN,Math.sqrt(1/bend));
    }
    double taxiCourse(){
        double look=r.guides().isEmpty()?4.5:5;
        // Ease out steering before the brake sets. At distant coordinates Sable
        // may quantise a small transverse speed to zero for the last few blocks.
        if(s>r.stand() && s-r.stand()<12)look+=.7*(12-(s-r.stand()));
        double ahead=s>r.stand()?Math.max(r.stand(),s-look):s-look;
        return r.bearing()+Math.PI+Math.atan2(t-r.taxi(ahead),look);
    }
    FlightOrder outbound(){
        return FlightOrder.taxi(taxiCourse(),Math.clamp(TURN+.16*(s-r.entry()),TURN,taxiLimit()),0);
    }
    FlightOrder curve(boolean departure){
        double a=s-(departure?r.entry():r.exit()),b=t-.5*r.lane();
        double radial=Math.hypot(a,b)-r.radius();
        double tangent=Math.atan2(a*r.hand(),-b*r.hand());
        return FlightOrder.taxi(r.bearing()+tangent+r.hand()*Math.atan2(radial,8),TURN,r.hand()*TURN/r.radius());
    }
    FlightOrder toStand(){
        double dist=s-r.stand();
        if(dist<.26)return FlightOrder.brake(taxiCourse());
        // Approach at 1 m/s² before joining the established 2 m/s² parking
        // profile over the final four metres, leaving room for brake response.
        double limit=Math.sqrt(2*(dist+Math.min(dist,4)));
        return FlightOrder.taxi(taxiCourse(),Math.clamp(limit,.7,taxiLimit()),0);
    }
    FlightOrder rollout(){
        double available=Math.max(0,r.exit()-s);
        return new FlightOrder(ROLLOUT,straight(t,10),Math.clamp(TURN+.14*(available-6),TURN,6),
                groundY(),0,0,available);
    }
    FlightOrder takeoff(boolean lifting){
        return new FlightOrder(lifting?CLIMB:ROLL,straight(t,lifting?55:18),ref*1.18,gateHeight(),0,0,Math.max(0,r.exit()-s));
    }
    // Keep the slow climb out of ground effect. Once safely clear, use the
    // straight departure to accelerate rather than waiting until the first turn.
    FlightOrder climbOut(double cruise){
        double initial=ref*1.18;
        double k=Math.clamp((h-3.5)/11,0,1);
        // The first turn may be directly over the runway. Finish the climb before
        // opening the high-speed envelope and using the next leg's braking distance.
        double speed=initial+(Math.min(cruise,ref*1.78)-initial)*k*k*(3-2*k);
        return new FlightOrder(CLIMB,straight(t,55),speed,gateHeight(),0,0);
    }
    double cruiseSpeed(double requested){
        // A moving reference opens the throttle without asking the rate controller for
        // an infinite speed. In steady flight drag, power and mass set the attainable speed.
        double room=Math.max(ref*1.55,d.speed()+Math.max(9,.55*ref));
        return Math.max(ref*FlightOrder.MIN_CRUISE_RATIO,FlightLimits.cap(requested,room));
    }
    static final double WAYPOINT_RADIUS=FlightLimits.TURN_ROOM;
    private static double brakingLimit(double exitSpeed,double room){
        return Math.sqrt(exitSpeed*exitSpeed+2*2.55*Math.max(0,room));
    }
    double waypointSpeed(double course,double cruise,double distance,double onward,double nextSpeed){
        // Aim to reach turn speed on the edge of the acceptance circle.
        // A straight-through fix with no speed change should not cause braking.
        double bend=Math.clamp((Math.abs(wrap(onward-course))-.20)/1.10,0,1);
        double exit=Math.min(cruise,nextSpeed);
        exit-=(exit-Math.min(exit,ref*1.24))*bend*bend*(3-2*bend);
        // Taper the last four seconds of deceleration before banking.
        double room=Math.max(0,distance-WAYPOINT_RADIUS),taper=4*exit;
        double effective=room<taper?.5*room*room/taper:room-.5*taper;
        // A shallow change of course also needs room at high kinetic energy.
        double curve=turnLimit(Math.abs(wrap(onward-course)),WAYPOINT_RADIUS);
        return Math.min(cornerSpeed(course,cruise),brakingLimit(Math.min(curve,exit),effective));
    }
    double arrivalSpeed(double cruise,double distance){
        double holding=ref*1.16;
        double blend=Math.clamp((distance-100)/260,0,1);
        if(cruise<=ref*FlightOrder.FAST_RATIO)return holding+(cruise-holding)*blend;
        // A high-speed flight needs a deceleration distance, independent of
        // the descent interpolation. Reach circuit speed before the tangent.
        double slow=holding+(ref*FlightOrder.FAST_RATIO-holding)*blend;
        double limit=brakingLimit(holding,distance-20);
        return Math.max(slow,Math.min(cruise,limit));
    }
    // Fit a tangent turn inside the available distance at a bank below the 25 degree
    // control limit. Never command a speed that sacrifices the wing's lift margin.
    private double turnLimit(double angle,double room){
        return FlightLimits.turnSpeed(ref,angle,room);
    }
    double cornerSpeed(double course,double speed){
        // At high speed a turn sharper than the available bank allows can
        // miss the whole circuit. Unwind the heading error before accelerating.
        double error=Math.abs(wrap(course-d.track()));
        double slow=Math.min(speed,ref*1.24);
        double k=Math.clamp((error-.62)/.74,0,1);
        return Math.min(speed-(speed-slow)*k*k*(3-2*k),turnLimit(error,WAYPOINT_RADIUS));
    }
    double radius(){return Math.hypot(s+r.back(),t-r.orbit());}
    double radial(){return radius()-Math.abs(r.orbit());}
    FlightOrder orbit(double speed,double y){
        int side=Integer.signum(r.orbit());
        double tangent=Math.atan2((s+r.back())*side,(r.orbit()-t)*side);
        // Give long wings time to settle before crossing the tangent.
        double correction=Math.atan2(radial(),64+4*d.wideWing()*speed);
        double course=r.bearing()+tangent+side*correction;
        double radius=Math.abs(r.orbit());
        if(speed>ref*FlightOrder.FAST_RATIO){
            // Far from the airport the tangent is turning about the aircraft's
            // current radius. Using the small holding radius there leads to a
            // sustained false bank on a long straight approach.
            radius+=Math.max(0,radial())*Math.clamp((speed/ref-FlightOrder.FAST_RATIO)/.8,0,1);
            speed=cornerSpeed(course,speed);
        }
        double turn=side*speed/radius*Math.cos(correction);
        return new FlightOrder(AIR,course,speed,y,0,turn);
    }
    boolean aligned(){
        return Math.abs(s+r.back())<22 && Math.abs(t)<12 && Math.abs(heading())<.23
                && Math.abs(d.worldY()-gateHeight())<3 && Math.abs(d.speed()-ref*1.16)<1.8;
    }
    double slope(){return 26.0/(r.back()+47);}
    double glide(){return Math.max(0,(47-s)*slope());}
    FlightOrder approach(boolean flare){
        double speed=landingSpeed()+Math.clamp((-s-40)/190,0,1)*ref*.09;
        return new FlightOrder(flare?FLARE:FINAL,straight(t,Math.clamp((60-s)*.25,32,58)),
                speed,groundY()+glide(),-speed*slope(),0);
    }
    double flareHeight(){
        // Start rounding out earlier on large airframes. Leave headroom for
        // float on short fields where the end of the landing zone is close.
        double extra=Math.clamp((r.exit()-180)/105.,0,1);
        double span=d.wideWing();
        return 1.85+1.27*span*span*span*extra;
    }
    boolean unstable(){
        return s>r.exit()-75 || Math.abs(t)>13 ||
                (s>-95 && (Math.abs(t)>5.5 || Math.abs(heading())>.16 || Math.abs(d.bank())>.20
                || Math.abs(h-glide())>5 || d.climb()<-2.5 || d.speed()<ref*(h<2?.83:.90) || d.speed()>ref*1.27));
    }
}
