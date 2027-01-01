package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3dc;

/** A single cosmetic signal per cockpit. The low three bytes are signed
 * aileron/elevator/rudder demand. Nothing here is persisted as pilot input. */
public final class SurfaceMotion {
    private int signal,lastSignal;
    private float center,lastCenter,forwardCenter,lastForwardCenter,roll,pitch,yaw;
    private long started=Long.MIN_VALUE,lastAuto=Long.MIN_VALUE;
    private Direction direction=Direction.NORTH;
    private static final double RETENTION=Math.pow(1-7*.025,2);

    public static int axis(int mask,int plus,int minus){
        return ((mask>>plus)&1)-((mask>>minus)&1);
    }
    public static double lateral(Direction nose,double x,double z){
        return -nose.getStepZ()*x+nose.getStepX()*z;
    }
    public void command(int keys,Direction nose,Vector3dc com,BlockPos cab){
        encode(axis(keys,3,2),axis(keys,5,4),axis(keys,7,6),nose,com,cab);
    }
    void control(FlightAssist director,int keys,Direction nose,Vector3dc com,BlockPos cab,long tick){
        if(director.mode()==FlightAssist.MANUAL && !director.scheduled()){
            lastAuto=Long.MIN_VALUE;
            command(keys,nose,com,cab);
        }else if(lastAuto==Long.MIN_VALUE || tick-lastAuto>=2){
            // Feedback can vary every substep. Only visual targets are quantized,
            // with at most ten updates a second, regardless of panel count.
            lastAuto=tick;
            encode(director.roll(),director.pitch(),director.yaw(),nose,com,cab);
        }
    }
    private static int pack(double value){return (int)Math.round(Math.clamp(value,-1,1)*32)&255;}
    private static float read(int signal,int shift){return Math.clamp((byte)(signal>>shift)/32f,-1,1);}
    private void encode(double a,double b,double c,Direction nose,Vector3dc com,BlockPos cab){
        int controls=pack(a)|(pack(b)<<8)|(pack(c)<<16);
        signal=controls==0 || nose==null?0:controls|(nose.get2DDataValue()<<24);
        center=(signal&255)!=0?(float)lateral(nose,com.x()-cab.getX(),com.z()-cab.getZ()):0;
        forwardCenter=(signal&0xff0000)!=0?(float)forward(nose,com.x()-cab.getX(),com.z()-cab.getZ()):0;
    }
    private static double forward(Direction nose,double x,double z){
        return nose.getStepX()*x+nose.getStepZ()*z;
    }
    /** Shared with the contact model. Airborne and main wheels stay straight. */
    public static double steeringRadians(double yaw,double speed){
        return -yaw*.42/(1+speed*speed*.012);
    }
    public double steering(Direction face,BlockPos part,BlockPos cab,double time,double speed){
        double arm=forward(face,part.getX()-cab.getX()+.5,part.getZ()-cab.getZ()+.5)-forwardCenter;
        if(arm<=.25)return 0;
        return steeringRadians(degrees(Kind.RUDDER,face,part,cab,time)/12d,speed);
    }
    public void neutral(){signal=0;center=forwardCenter=0;lastAuto=Long.MIN_VALUE;}
    public boolean changed(){
        if(signal==lastSignal && Math.abs(center-lastCenter)<.001f && Math.abs(forwardCenter-lastForwardCenter)<.001f)return false;
        lastSignal=signal;lastCenter=center;lastForwardCenter=forwardCenter;
        return true;
    }
    public void write(CompoundTag tag){
        if(signal==0)return;
        tag.putInt("HorizonFoils",signal);
        if((signal&255)!=0)tag.putFloat("HorizonRollCenter",center);
        if((signal&0xff0000)!=0)tag.putFloat("HorizonYawCenter",forwardCenter);
    }
    private float blend(double time){
        if(started==Long.MIN_VALUE)return 1;
        double dt=time-started;
        if(dt>=18)return 1;
        if(dt<=0)return 0;
        return (float)(1-Math.pow(RETENTION,dt));
    }
    private static float value(float start,float end,float f){return start+(end-start)*f;}
    public void read(CompoundTag tag,long tick){
        int next=tag.getInt("HorizonFoils")&0x3ffffff;
        float anchor=tag.getFloat("HorizonRollCenter");
        if((next&255)!=0)center=Float.isFinite(anchor)?anchor:0;
        // Keep the previous pivot during the spring return to neutral.
        if((next&0xff0000)!=0){
            float axis=tag.getFloat("HorizonYawCenter");
            forwardCenter=Float.isFinite(axis)?axis:0;
        }
        if(next==signal)return;
        float f=blend(tick);
        roll=value(roll,read(signal,0),f);
        pitch=value(pitch,read(signal,8),f);
        yaw=value(yaw,read(signal,16),f);
        if(signal!=0 && next!=0 && (next>>24)!=(signal>>24))roll=pitch=yaw=0;
        if(next!=0)direction=Direction.from2DDataValue(next>>24);
        signal=next;
        started=tick;
    }
    public float degrees(Kind kind,Direction face,BlockPos part,BlockPos cab,double time){
        if(face!=direction || started==Long.MIN_VALUE || (signal==0 && time-started>=18))return 0;
        float f=blend(time);
        return switch(kind){
            case AILERON -> {
                float side=(float)Math.clamp(lateral(face,(part.getX()-cab.getX())+.5,
                        (part.getZ()-cab.getZ())+.5)-center,-1,1);
                yield side*value(roll,read(signal,0),f)*10;
            }
            case ELEVATOR -> value(pitch,read(signal,8),f)*9;
            case RUDDER -> value(yaw,read(signal,16),f)*12;
            default -> 0;
        };
    }
}
