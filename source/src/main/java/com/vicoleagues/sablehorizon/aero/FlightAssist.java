package com.vicoleagues.sablehorizon.aero;

import net.minecraft.nbt.CompoundTag;
import com.vicoleagues.sablehorizon.navigation.FlightLimits;
import com.vicoleagues.sablehorizon.airport.FlightOrder;
import static com.vicoleagues.sablehorizon.airport.FlightOrder.Mode.*;

/** Cockpit-local flight director. It has no handle to the rigid body.
 * Its only outputs are normalized control deflections and a capped throttle. */
public final class FlightAssist {
    public static final int MANUAL=0, ASSIST=1, CRUISE=2;
    private static final double RAD=Math.PI/180;
    private int mode;
    private FlightOrder order;
    private boolean brake;
    private double phaseSeconds,entryPitch,entryPower,landingBrake;
    private double commandedBank,commandedPitch;
    private boolean tracking;
    double wheelBrake(){return brake?1:landingBrake;}
    public boolean scheduled(){return order!=null;}
    void schedule(FlightOrder next){
        if(order==null || next.mode()!=order.mode()){
            phaseSeconds=landingBrake=0;
            entryPitch=pitch;
            entryPower=power;
            speedTrim=next.mode()==AIR && next.speed()>20?Math.clamp(entryPower,.58,.84):.58;
            altitudeTrim=0;
            shortfall=weakPower=0;
            lowPower=false;
        }
        order=next;
        targetSpeed=order.speed();targetHeading=order.course();targetY=order.height();
    }
    private double selectedSpeed,targetSpeed,targetY,targetHeading,minY,maxY;
    private double speedTrim,altitudeTrim,shortfall,weakPower;
    private double lastSpeed,acceleration;
    private double roll,pitch,yaw,power;
    private double installedAcceleration,throttleScale=1;
    private boolean protecting,lowPower,override,wasTurning,wasClimbing;
    private int wings,ailerons,elevators,rudders,gear,engines,live,damage;

    public int mode(){return mode;}
    public boolean unlimited(){return mode==CRUISE && selectedSpeed==FlightLimits.UNLIMITED;}
    public double targetSpeed(){return targetSpeed;}
    public double targetY(){return targetY;}
    public double targetHeading(){return targetHeading;}
    public boolean protecting(){return protecting;}
    public boolean lowPower(){return lowPower;}
    public boolean overriding(){return override;}
    public int damage(){return damage;}
    public double roll(){return roll;}
    public double pitch(){return pitch;}
    public double yaw(){return yaw;}
    public double power(){return power*throttleScale;}
    // Estimate maximum acceleration from the last delivered thrust. This
    // includes coupled shafts and optional propulsion without a second scan.
    void observeThrust(double acceleration){
        if(scheduled() && power()>.0001 && Double.isFinite(acceleration) && acceleration>0)
            installedAcceleration=acceleration/power();
    }

    private static double wrap(double radians){return Math.atan2(Math.sin(radians),Math.cos(radians));}
    private static double limit(double v,double range){return Math.clamp(v,-range,range);}
    private static int tenths(double value){return (int)Math.round(value*10);}
    private static double minSpeed(AirframeDynamics d){return Math.max(3,d.rotateSpeed()*.92);}
    private void release(){
        mode=MANUAL;
        order=null;brake=false;
        throttleScale=1;installedAcceleration=0;
        tracking=false;
        phaseSeconds=landingBrake=entryPitch=entryPower=0;
        protecting=lowPower=override=wasTurning=wasClimbing=false;
        speedTrim=altitudeTrim=shortfall=weakPower=0;
        selectedSpeed=targetSpeed=targetY=targetHeading=0;
    }
    void reset(){
        release();
        wings=ailerons=elevators=rudders=gear=engines=live=damage=0;
        roll=pitch=yaw=power=0;
        lastSpeed=acceleration=0;
    }
    private static boolean controllable(AirframeDynamics d){
        return d.wings()>0 && d.ailerons()>0 && d.elevators()>0 && d.rudders()>0 && d.misaligned()==0 && !d.unbalanced();
    }
    void select(int next,AirframeDynamics d,int bottom,int top){
        if(next<MANUAL || next>CRUISE)throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        if(next==mode)return;
        if(next==CRUISE){
            if(!controllable(d))
                throw new IllegalStateException("sablehorizon.controller.cruise_limited");
            if(d.contacts()!=0 || d.forwardSpeed()<minSpeed(d) || d.highAlpha() || !Double.isFinite(d.worldY())
                    || Math.abs(d.bank())>65*RAD || !Double.isFinite(d.clearance()) || d.clearance()<1)
                throw new IllegalStateException("sablehorizon.controller.cruise_airborne");
        }
        release();
        mode=next;
        if(next==CRUISE){
            minY=bottom+1;maxY=top-1;
            targetY=Math.clamp(d.worldY(),minY,maxY);
            selectedSpeed=targetSpeed=d.speed();
            targetHeading=d.heading();
            speedTrim=.62;
        }
    }
    void adjust(int channel,int direction,AirframeDynamics d){
        if(mode!=CRUISE || (direction!=1 && direction!=-1))
            throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        switch(channel){
            case 0 -> selectedSpeed=targetSpeed=Math.clamp((unlimited()?d.speed():selectedSpeed)+direction,
                    minSpeed(d),Math.max(FlightLimits.MAX_SPEED,minSpeed(d)*2));
            case 3 -> {
                selectedSpeed=direction>0?FlightLimits.UNLIMITED:Math.max(minSpeed(d),d.speed());
                targetSpeed=Math.max(minSpeed(d),d.speed());
                shortfall=0;
            }
            case 1 -> targetY=Math.clamp(targetY+direction*5,minY,maxY);
            case 2 -> targetHeading=wrap(targetHeading+direction*5*RAD);
            default -> throw new IllegalArgumentException("sablehorizon.controller.invalid_input");
        }
    }
    void brake(){if(mode==CRUISE)release();}
    // Compare with this flight's known-good counts. Designs with one engine or
    // a short tail must not be marked damaged merely for being asymmetric.
    void monitor(AirframeDynamics d,int detected,int active,boolean commanded,double dt){
        wings=Math.max(wings,d.wings());ailerons=Math.max(ailerons,d.ailerons());
        elevators=Math.max(elevators,d.elevators());rudders=Math.max(rudders,d.rudders());
        gear=Math.max(gear,d.gear());engines=Math.max(engines,detected);
        if(commanded)live=Math.max(live,active);
        damage=(d.wings()<wings?1:0)|(d.ailerons()<ailerons?2:0)|(d.elevators()<elevators?4:0)
                |(d.rudders()<rudders?8:0)|(d.gear()<gear?16:0)|(detected<engines || commanded && active<live?32:0);
        if(mode==CRUISE || scheduled()){
            boolean missing=commanded && active==0;
            weakPower=missing?Math.min(2,weakPower+dt):0;
            lowPower=weakPower>.2 || shortfall>.7;
        }
    }
    // Called after sensing local airflow and before the pressure calculation.
    // Manual axes win independently. On release, capture the new reference.
    void update(AirframeDynamics d,int keys,double cap,boolean ground,double rollRate,double pitchRate,double yawRate,double dt){
        // Full power during a sustained acceleration is normal. Report a
        // shortfall only after speed stops building or the aircraft sinks.
        acceleration+=((d.speed()-lastSpeed)/dt-acceleration)*Math.min(1,dt*3);
        lastSpeed=d.speed();
        if(order!=null){
            // Keep the speed loop in units of usable thrust per mass. A light
            // airframe with a large motor must still taxi slowly and settle at
            // idle in the flare. Allow more thrust for drag at high airspeed.
            double budget=4.35+.0011*Math.max(0,d.speed()*d.speed()-400);
            // While safely established on a straight leg, progressively open the full
            // installed throttle. Restore fine authority as we meet a target or start a turn.
            if(order.mode()==AIR && d.rotateSpeed()>0 && !ground && !protecting){
                double fast=ease((d.speed()/d.rotateSpeed()-1.38)/.62);
                double lead=ease((targetSpeed-d.speed()-1.5)/5.5);
                double level=1-ease((Math.abs(d.bank())/RAD-6)/12);
                budget+=Math.max(0,installedAcceleration-budget)*fast*lead*level;
            }
            throttleScale=installedAcceleration>budget?budget/installedAcceleration:1;
            follow(d,cap,ground,rollRate,pitchRate,yawRate,dt);
            return;
        }
        roll=SurfaceMotion.axis(keys,3,2);
        pitch=SurfaceMotion.axis(keys,5,4);
        yaw=SurfaceMotion.axis(keys,7,6);
        // On a rolling takeoff ease the first application of power. Releasing
        // W, braking or losing the pilot lease must still cut thrust instantly.
        boolean runway=ground && d.nativeGear()>=2 && d.wings()>0 && d.speed()<.8*d.rotateSpeed();
        power=(keys&3)!=1?0:runway?Math.min(cap,power+dt*1.5):cap;
        if(mode==CRUISE && (ground || (keys&2)!=0 || !controllable(d))){
            release();
            if((keys&2)==0)mode=ASSIST;
        }
        override=mode!=MANUAL && ((keys&252)!=0 || mode==CRUISE && (keys&1)!=0);
        if(mode==MANUAL || ground || d.rotateSpeed()<=0 || d.speed()<.5){
            protecting=tracking=false;
            return;
        }
        boolean cruise=mode==CRUISE;
        boolean turning=(keys&204)!=0,climbing=(keys&48)!=0;
        double ref=d.rotateSpeed(),v=d.speed();
        if(cruise){
            if(turning || wasTurning)targetHeading=d.heading();
            if(climbing || wasClimbing){
                targetY=Math.clamp(d.worldY(),minY,maxY);
                altitudeTrim=0;
            }
        }
        wasTurning=turning;wasClimbing=climbing;
        double goalBank=0;
        if(cruise && !turning){
            double courseError=wrap(targetHeading-d.heading());
            goalBank=bankCommand(d,courseError,yawRate,0,.68,24);
            yaw=limit(.92*(limit(courseError*.55,.26)-yawRate),.32);
        }
        if(cruise){
            // A speed key leaves MAX at the measured airspeed. Bank protection
            // changes only the live target and never rewrites the pilot's choice.
            double requested=unlimited()?v+Math.max(6,.55*ref):selectedSpeed;
            double corner=FlightLimits.turnSpeed(ref,Math.abs(wrap(targetHeading-d.track())),FlightLimits.TURN_ROOM);
            targetSpeed=Math.min(requested,corner);
        }
        if(cruise && (keys&1)==0){
            double error=targetSpeed-v;
            if(powerRoom(speedTrim+.21*error,error,0,cap))
                speedTrim=Math.clamp(speedTrim+.083*error*dt,.04,1);
            power=Math.clamp(speedTrim+.21*error+.14*d.climb(),0,cap);
            boolean saturated=power>=cap-.005 && ((!unlimited() || v<ref) && error>.55 && acceleration<.15
                    || targetY-d.worldY()>1 && d.climb()<-.2);
            shortfall=Math.clamp(shortfall+(saturated?dt:-2*dt),0,2);
        }else shortfall=0;
        // For a power shortage, trade height for airspeed before reaching stall.
        double desiredPitch=power>0?0:-5*RAD;
        if(cruise && !climbing){
            double heightError=targetY-d.worldY();
            if(!lowPower && v>ref*.95 && Math.abs(heightError)<6)
                altitudeTrim=limit(altitudeTrim+heightError*.024*dt,.8);
            double rise=limit(.4*heightError+altitudeTrim,2.0);
            rise=Math.min(rise,Math.max(-2.7,(v-ref*.91)*.92));
            if(lowPower)rise=Math.min(rise,limit((v-Math.min(targetSpeed,ref*1.16))*.8,2.8));
            double trim=levelTrim(d,ref,v);
            desiredPitch=limit(Math.atan2(rise,v)+trim+.025*(rise-d.climb()),13*RAD);
        }
        double angle=d.alpha();
        protecting=Math.abs(angle)>(protecting?10:12.5)*RAD || d.forwardSpeed()<ref*(protecting?.86:.76);
        if(protecting){
            goalBank=0;
            if(!climbing || Math.signum(pitch)==Math.signum(angle)){
                // Unload until angle of attack and pitch rate start recovering.
                // A constant down input through the entire low-speed interval
                // wastes altitude after the wing has already reattached.
                double sign=angle<0?-1:1;
                double excess=Math.max(0,Math.abs(angle)-9.5*RAD);
                double demand=limit(4.6*excess+2.1*sign*pitchRate,.85);
                if(!climbing)pitch=-sign*demand;
                else pitch=-sign*Math.max(0,demand);
            }
        }
        // Returning the stick to neutral must not snap the wings level.
        // Capture each released axis independently. Direct input still wins.
        if(!tracking || climbing || protecting)commandedPitch=d.pitch();
        if(!tracking || (keys&12)!=0)commandedBank=d.bank();
        tracking=true;
        if(!protecting && !climbing){
            commandedPitch=approach(commandedPitch,desiredPitch,(cruise?7:11)*RAD*dt);
            pitch=limit(5.3*(commandedPitch-d.pitch())-1.85*pitchRate,1);
        }
        if((keys&12)==0){
            commandedBank=protecting?0:approach(commandedBank,goalBank,(cruise?16:23)*RAD*dt);
            roll=bankStick(d,commandedBank,rollRate);
        }
    }
    // Aim the turn along the ground track when the fuselage lags behind. Long
    // wings need earlier roll input, but less aggressive changes of the bank target.
    private static double bankCommand(AirframeDynamics d,double course,double yawRate,double rate,double gain,double degrees){
        double w=d.wideWing();
        double drift=limit(wrap(d.heading()-d.track()),20*RAD);
        double pathError=course+.65*w*drift;
        double coordinated=Math.atan2(d.speed()*rate,9.81);
        double bound=Math.min(degrees,25-11*w);
        return limit(coordinated+(gain-.32*w)*pathError-(.72+.38*w)*(yawRate-rate),bound*RAD);
    }
    private static double levelTrim(AirframeDynamics d,double ref,double speed){
        double required=6.1*ref*ref/(Math.max(speed*speed,1)*Math.max(.72,Math.cos(d.bank())));
        return limit((required-5)*RAD,5*RAD)-.85*RAD*ease((speed/Math.max(.1,ref)-1.5)/.75);
    }
    private static double bankStick(AirframeDynamics d,double goal,double rate){
        double w=d.wideWing();
        return limit((5+5*w)*wrap(goal-d.bank())-(1.1+1.4*w)*rate,1);
    }
    private static double ease(double t){
        double u=Math.clamp(t,0,1);
        return u*u*(3-2*u);
    }
    private static double approach(double from,double to,double step){
        return from+limit(to-from,step);
    }
    // During rotation there is no step from idle to maximum thrust. Reserve
    // enough pavement for rotation and the normal rejected-takeoff decision.
    private void departure(AirframeDynamics d,double previous,double cap,double pitchRate,double dt){
        double v=d.speed(),ref=d.rotateSpeed();
        double fraction=v/Math.max(.1,ref);
        double reserve=order.remaining()-24-Math.max(0,ref*ref-v*v)/(2*1.45);
        double room=ease(reserve/42);
        double target=Math.min(cap,.46+.5*fraction*fraction);
        power=cap+room*(Math.min(target,previous+.32*dt)-cap);
        double rotate=ease((fraction-.94)/.15);
        commandedPitch=7*RAD*rotate;
        commandedBank=0;
        tracking=true;
        pitch=rotate*limit(5.3*(commandedPitch-d.pitch())-1.85*pitchRate,1);
    }
    // Hold the elevator across first contact. Let aerodynamic drag and the
    // suspension settle the nose before adding wheel braking. A STOP order
    // bypasses this path, as does an explicit pilot brake command.
    private void rollout(AirframeDynamics d,double cap,double pitchRate){
        double v=d.speed(),over=v-targetSpeed;
        double room=ease((order.remaining()-10-Math.max(0,v*v-targetSpeed*targetSpeed)/5)/30);
        double settle=ease(phaseSeconds/1.65);
        double trim=limit(.10*(1-settle)+5*(1.4*RAD*(1-settle)-d.pitch())-2.4*pitchRate,.45);
        pitch=(entryPitch+(trim-entryPitch)*ease(phaseSeconds/.72))*(1-ease((phaseSeconds-1.4)/1.2));
        double coast=entryPower*(1-ease(phaseSeconds/1.55))*room;
        double demand=Math.clamp(.065-.30*over+.002*v*v,0,cap);
        power=Math.min(cap,Math.max(coast,demand));
        double pressure=(1-room)+room*.31*ease((phaseSeconds-.8)/1.5);
        landingBrake=pressure*ease((over-.15)/1.4);
    }
    // A scheduled flight shares the manual engine, wheel and surface limits. In particular,
    // a parking brake only produces friction through wheels touching a loaded surface.
    private void follow(AirframeDynamics d,double cap,boolean ground,double rollRate,double pitchRate,double yawRate,double dt){
        var phase=order.mode();
        double v=d.speed(),ref=d.rotateSpeed(),error=targetSpeed-v,course=wrap(targetHeading-d.heading());
        double rate=order.turn(),previous=power;
        phaseSeconds+=dt;
        landingBrake=0;
        roll=pitch=yaw=power=0;
        brake=protecting=false;
        if(phase==STOP){tracking=false;brake=true;return;}
        if(phase==GLIDE){
            // Only the remaining controls may oppose a roll or unload a stall.
            // The pilot can take over immediately. Never restore lost lift.
            tracking=false;
            if(ground){brake=true;return;}
            roll=bankStick(d,0,rollRate);
            yaw=limit(-yawRate,.3);
            double desired=limit(d.pitch()+7*RAD-d.alpha(),12*RAD);
            pitch=limit(4*(desired-d.pitch())-1.6*pitchRate,.85);
            return;
        }
        if(phase==TAXI || phase==ROLLOUT || phase==ROLL && ground){
            tracking=false;
            double wheel=rate*6.3/Math.max(1,v)*(1+.012*v*v)/.42;
            yaw=limit(wheel+3.2*course-.95*(yawRate-rate),1);
            if(phase==TAXI){
                brake=v>targetSpeed+.22;
                // The old straight-line trim left the trainer 0.21 m/s slow at
                // 4.2. Feed the rolling losses forward only at higher taxi speeds.
                // Fade back to the low-speed tune for parking, turns and line-up.
                double fast=ease((targetSpeed-3.1)/2.5);
                double hold=.065+.002*v*v+fast*.018*v;
                power=brake?0:Math.clamp(hold+(.30+.17*fast)*error,0,cap);
            }else if(phase==ROLLOUT)rollout(d,cap,pitchRate);
            else departure(d,previous,cap,pitchRate,dt);
            return;
        }
        double bankLimit=phase==FINAL?10:phase==FLARE?4:phase==CLIMB||phase==ROLL?9:25;
        double bank=bankCommand(d,course,yawRate,rate,.74,bankLimit);
        yaw=limit(.92*(limit(course*.55,.26)+rate-yawRate),.34);
        if(powerRoom(speedTrim+.21*error,error,0,cap))
            speedTrim=Math.clamp(speedTrim+.083*error*dt,.04,1);
        power=Math.clamp(speedTrim+.21*error+.14*d.climb(),0,cap);
        if(phase==ROLL || phase==CLIMB && v<ref*1.1)power=cap;
        if(phase==FLARE)power=Math.clamp(.33+.21*(ref*.93-v),0,cap*.5);
        if(phase!=ROLL && !(phase==CLIMB && v<ref*1.1))
            power=Math.clamp(approach(previous,power,(phase==FLARE?1.25:.65)*dt),0,cap);
        shortfall=Math.clamp(shortfall+(power>=cap-.005 && error>.6 && acceleration<.15?dt:-2*dt),0,2);
        double heightError=targetY-d.worldY();
        if(v>ref*.95 && Math.abs(heightError)<6 && phase!=CLIMB)
            altitudeTrim=limit(altitudeTrim+heightError*.024*dt,.8);
        // Lead the level-off by the measured climb trend instead of pushing
        // through the altitude and then forcing the nose down to recapture it.
        double gain=phase==CLIMB?.22:phase==AIR?.32:.40;
        double lead=phase==CLIMB?1.2+1.15*d.wideWing():phase==AIR?.8:0;
        double rise=limit(order.climb()+gain*(heightError-lead*d.climb())+altitudeTrim,phase==CLIMB?1.78:2.2);
        if(phase==CLIMB && targetSpeed>ref*1.4)
            rise=Math.min(rise,1.78-.49*ease((targetSpeed/ref-1.4)/.5));
        rise=Math.min(rise,Math.max(-3,(v-ref*.91)*.92));
        double trim=levelTrim(d,ref,v);
        double angle=limit(Math.atan2(rise,v)+trim+.025*(rise-d.climb()),13*RAD);
        if(phase==FLARE){
            // A slow tail may still be descending at the end of the flare.
            // Release the extra elevator as sink rate falls to avoid floating.
            double span=d.wideWing();
            double cushion=span*span*Math.clamp((-d.climb()-.32)*.14,0,1.5*RAD);
            angle=Math.clamp(trim+.035-.055*(d.climb()+.55),4*RAD+cushion,5.7*RAD);
        }
        protecting=!ground && (d.forwardSpeed()<ref*.79 || Math.abs(d.alpha())>13*RAD);
        if(protecting){
            bank=0;
            angle=Math.min(angle,-6*RAD);
        }
        if(!tracking){
            commandedBank=d.bank();commandedPitch=d.pitch();tracking=true;
        }
        // Slew the reference, not the aircraft. Stall relief is immediate.
        commandedBank=protecting?0:approach(commandedBank,bank,(15-6*d.wideWing())*RAD*dt);
        double slew=phase==FLARE?22:phase==CLIMB || phase==ROLL?8:6;
        commandedPitch=protecting?angle:approach(commandedPitch,angle,slew*RAD*dt);
        pitch=limit(5.3*(commandedPitch-d.pitch())-1.85*pitchRate,1);
        roll=bankStick(d,commandedBank,rollRate);
    }
    private static boolean powerRoom(double demand,double change,double low,double high){
        return change>0?demand<high:demand>low;
    }
    public void describe(CompoundTag tag){
        tag.putInt("FlightMode",mode);
        if(scheduled())tag.putBoolean("Scheduled",true);
        tag.putInt("Damage",damage);
        tag.putBoolean("Protect",protecting);
        tag.putBoolean("LowPower",lowPower);
        tag.putBoolean("Override",override);
        if(mode==CRUISE || scheduled()){
            tag.putBoolean("CruiseMax",unlimited());
            tag.putInt("TargetSpeed",tenths(targetSpeed));
            tag.putInt("TargetY",tenths(targetY));
            tag.putInt("TargetHeading",Math.floorMod((int)Math.round(Math.toDegrees(targetHeading)),360));
        }
    }
}
