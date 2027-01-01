package com.vicoleagues.sablehorizon.compat.flight;

import com.vicoleagues.sablehorizon.aero.AirplaneDrive;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.control.PilotInput;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Native actuator owner. No optional flight classes in the control path. */
public final class NativeCockpit extends BlockEntity implements CockpitControl, BlockEntitySubLevelActor, IHaveGoggleInformation {
    private final AirplaneDrive airplane=new AirplaneDrive();
    public AirplaneDrive airplane(){return airplane;}
    private enum Mode { OFF, HOLD, PILOT, ROUTE, DIRECT }
    private Mode mode=Mode.OFF;
    private final CockpitTuning tuning=new CockpitTuning();
    private final PoseMotion motion=new PoseMotion();
    private final DescentBrake brake=new DescentBrake();
    private final ThrustFeedback hints=new ThrustFeedback();
    private final double[] force=new double[3], torque=new double[3];
    private HoverController controller=new HoverController();
    private HoverController.Feedback last;
    private UUID pilot;
    private Direction forward;
    private long captureUntil;
    private long deadline, sampleTick=Long.MIN_VALUE;
    private double speed=6, acceleration=5;
    private NavigationPidSettings pid=NavigationPidSettings.DEFAULT;
    private CockpitTelemetry display=CockpitTelemetry.INITIAL;
    private String fault;

    public NativeCockpit(BlockPos pos,BlockState state){super(CockpitContent.CAB_ENTITY.get(),pos,state);}
    public CockpitTuning tuning(){return tuning;}
    public boolean piloted(){return pilot!=null || airplane.piloted();}
    public boolean supportsNavigation(){return tuning.airship();}
    public boolean animationWorking(){
        // Flight input and physics are server-only. A fresh observer has only the display packet.
        if(level!=null && level.isClientSide)return display.working();
        if(tuning.railway())return telemetry().working();
        return mode!=Mode.OFF || airplane.telemetry().controlled()>0;
    }
    public CockpitTelemetry telemetry(){return tuning.railway() && level instanceof ServerLevel ? tuning.rail().telemetry() : display;}
    public boolean addToGoggleTooltip(List<Component> lines,boolean sneaking){return telemetry().append(lines);}
    public String cockpitStatus(){var info=telemetry();return "Horizon "+info.state()+" "+info.controlled()+"/"+info.detected();}
    public void cockpitTick() {}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.saveAdditional(tag,registries);
        tuning.save(tag);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.loadAdditional(tag,registries);
        if(level!=null && level.isClientSide)airplane.surfaces().read(tag,level.getGameTime());
        else airplane.reset();
        tuning.load(tag);
        display=CockpitTelemetry.read(tag);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
        var tag=super.getUpdateTag(registries);
        tuning.mode().save(tag);
        telemetry().write(tag);
        airplane.surfaces().write(tag);
        return tag;
    }
    @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket(){
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    private ServerSubLevel body(){
        tuning.mode().requireAirship();
        if(!(level instanceof ServerLevel server)||!server.getServer().isSameThread()||isRemoved())
            throw new IllegalStateException("sablehorizon.controller.unavailable");
        var sub=NavigationAccess.subAt(server,worldPosition);
        if(sub==null)throw new IllegalStateException("sablehorizon.controller.assemble");
        return sub;
    }
    public void configureNavigation(double v,double a){
        FlightLimits.check(v,a);
        speed=v; acceleration=a;
    }
    public void configureNavigationPid(NavigationPidSettings settings){pid=java.util.Objects.requireNonNull(settings);}
    private void begin(Mode next){
        captureUntil=0;
        mode=next;
        fault=null;
        if(next!=Mode.PILOT)pilot=null;
        deadline=level.getGameTime()+12;
        controller.limits(speed,acceleration);
        controller.pid(tuning.effective(pid));
    }
    public boolean canPilot(UUID id){return tuning.airplane()?airplane.available(this,id):tuning.airship()&&id!=null&&(pilot==null||pilot.equals(id));}
    public void pilot(UUID id,int keys,Direction forward){
        if(!canPilot(id))throw new IllegalStateException("sablehorizon.controller.occupied");
        if(tuning.airplane()){airplane.input(this,id,keys,forward);return;}
        PilotInput.validateMask(keys);
        if(forward==null||!forward.getAxis().isHorizontal())throw new IllegalArgumentException("Invalid forward");
        var sub=body();
        begin(Mode.PILOT);
        pilot=id;
        this.forward=forward;
        controller.manual(keys,forward,sub.logicalPose().orientation());
    }
    public void stopPilot(UUID id){
        if(tuning.airplane()){airplane.release(id);return;}
        if(pilot==null||!pilot.equals(id))return;
        var sub=NavigationAccess.subAt((ServerLevel)level,worldPosition);
        if(sub==null){stopCockpit();return;}
        // Reuse manual release braking before fixing the final hover point.
        controller.manual(0,forward,sub.logicalPose().orientation());
        begin(Mode.HOLD);
        captureUntil=level.getGameTime()+(speed==FlightLimits.UNLIMITED?100:Math.min(100,20+(long)Math.ceil(20*speed/acceleration)));
    }
    public void holdPosition(Vector3dc target,Quaterniondc orientation){
        body();
        controller.hold(target,orientation);
        begin(Mode.HOLD);
    }
    public void navigateTo(Vector3dc target,Quaterniondc orientation){
        var sub=body();
        if(!NavigationData.get(sub.getLevel()).eligible(sub.getLevel(),sub.getUniqueId()))
            throw new IllegalStateException("Invalid route");
        controller.target(target,orientation);
        begin(Mode.ROUTE);
    }
    public void requestWrench(double[] f,double[] t){
        body();
        for(var a:List.of(f,t)){
            if(a.length!=3)throw new IllegalArgumentException("Invalid wrench");
            for(double x:a)if(!Double.isFinite(x)||Math.abs(x)>1e8)throw new IllegalArgumentException("Invalid wrench");
        }
        System.arraycopy(f,0,force,0,3);
        System.arraycopy(t,0,torque,0,3);
        begin(Mode.DIRECT);
    }
    public void stopCockpit(){
        airplane.reset();
        captureUntil=0;
        mode=Mode.OFF;
        pilot=null;
        controller=new HoverController();
        motion.reset();
        brake.reset();
        hints.clear();
        last=null;
        fault=null;
        sampleTick=Long.MIN_VALUE;
    }
    private void publish(String state,int count,int active){
        var next=new CockpitTelemetry(state,count,active,0,hints.visible(),false);
        if(airplane.surfaces().changed() || !next.equals(display)){
            display=next;
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }
    @Override public void sable$physicsTick(ServerSubLevel sub,RigidBodyHandle handle,double dt){
        if(isRemoved())return;
        try {
            if(tuning.airplane()){
                airplane.step(this,sub,handle,dt);
                var next=airplane.telemetry();
                publish(next.state(),next.detected(),next.controlled());
            }else if(tuning.airship())step(sub,handle,dt);
        } catch(RuntimeException ex){
            stopCockpit();
            fault="CONTROL_ERROR";
            com.vicoleagues.sablehorizon.SableHorizon.LOG.warn("Native control stopped at {}",worldPosition,ex);
        }
    }
    private void step(ServerSubLevel sub,RigidBodyHandle handle,double dt){
        var layout=NativeEngine.Layout.read(sub);
        int count=layout.engines().size();
        if(layout.fault()!=null || !worldPosition.equals(layout.cockpit())){
            if(animationWorking())stopCockpit();
            publish(layout.fault()!=null?layout.fault():"ENGINE_LAYOUT_CHANGED",0,0);
            return;
        }
        long now=level.getGameTime();
        if(mode==Mode.PILOT&&now>=deadline)stopPilot(pilot);
        if((mode==Mode.DIRECT||mode==Mode.ROUTE)&&now>=deadline)stopCockpit();
        if(mode==Mode.ROUTE&&!NavigationData.get(sub.getLevel()).eligible(sub.getLevel(),sub.getUniqueId()))stopCockpit();
        if(captureUntil!=0 && (now>=captureUntil || handle.getLinearVelocity(new Vector3d()).length()<.2)){
            holdPosition(NavigationService.cockpitPosition(sub,this),sub.logicalPose().orientation());
        }
        if(mode==Mode.OFF){publish(fault==null?"WAITING":fault,count,0);return;}
        var jets=new ThrustAllocator.Jet[count];
        boolean sampleOutput=sampleTick!=now;
        ShaftThruster.Motor[] motors=sampleOutput?new ShaftThruster.Motor[count]:null;
        int powered=0;
        for(int i=0;i<count;i++){
            var be=NavigationAccess.entity(sub.getLevel(),layout.engines().get(i));
            // A broken nozzle must not silence surviving engines for the rest of this tick.
            if(!(be instanceof NativeEngine engine)||be.isRemoved()||!EngineControlState.enabled(be))continue;
            var nozzle=engine.nozzle(sub);
            if(nozzle.capacity()>0){
                if(sampleOutput&&be instanceof ShaftThruster.Motor motor)motors[powered]=motor;
                jets[powered++]=nozzle;
            }
        }
        if(powered<count)jets=java.util.Arrays.copyOf(jets,powered);
        var mass=sub.getMassTracker();
        if(sampleTick!=now){
            sampleTick=now;
            var point=NavigationService.cockpitPosition(sub,this);
            var omega=handle.getAngularVelocity(new Vector3d());
            var center=sub.logicalPose().transformPosition(new Vector3d(mass.getCenterOfMass()));
            var velocity=omega.cross(new Vector3d(point).sub(center),new Vector3d()).add(handle.getLinearVelocity(new Vector3d()));
            controller.motion(motion.sample(point,sub.logicalPose().orientation(),now,velocity,omega).velocity());
            if(last!=null)hints.sample(getBlockState().getValue(CockpitBlock.FACING),mass.getMass(),mass.getInertiaTensor(),
                    force,last.actualForce(),torque,last.actualTorque());
            publish(powered==0?"NO_ENABLED_ENGINES":mode==Mode.HOLD?"HOLDING":"CONTROLLED",count,powered);
        }
        var gravity=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(
                sub.getLevel(),sub.logicalPose().position());
        double weight=mass.getMass()*gravity.length();
        if(weight>0){
            var up=sub.logicalPose().orientation().transformInverse(new Vector3d(gravity).normalize().negate());
            double lift=0;
            for(var jet:jets){
                double angle=Math.acos(Math.clamp(up.dot(jet.axis()),-1,1));
                lift+=jet.capacity()*Math.max(0,Math.cos(Math.max(0,angle-jet.halfAngle())));
            }
            brake.sample(lift/weight,dt);
        } else brake.reset();
        if(powered==0){last=null;hints.clear();return;}
        if(mode!=Mode.DIRECT)controller.compute(sub,this,handle,dt,force,torque,brake,mode==Mode.HOLD,last);
        var plan=SableActuation.apply(sub,handle,jets,new Vector3d(force),new Vector3d(torque),dt);
        if(sampleOutput)for(int i=0;i<powered;i++)if(motors[i]!=null)motors[i].showForce(plan.commands()[i].length());
        last=new HoverController.Feedback(plan,torque.clone(),array(plan.torque()),array(plan.force()));
    }
    private static double[] array(Vector3dc v){return new double[]{v.x(),v.y(),v.z()};}
}
