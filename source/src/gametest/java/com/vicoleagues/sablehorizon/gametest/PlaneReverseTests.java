package com.vicoleagues.sablehorizon.gametest;

import ace.flight.api.IFCCThruster;
import ace.flight.block.SmartVectorThrusterBlock;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.compat.flight.FlightCockpit;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.block.propeller.BlockEntitySubLevelPropellerActor;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

import static com.vicoleagues.sablehorizon.control.PilotInput.REVERSE;

@GameTestHolder("sablehorizon_reverse")
@PrefixGameTestTemplate(false)
public final class PlaneReverseTests {
    /** A three-wheel cart on a solid pad. Let Sable settle it before sampling any impulses. */
    private static final class Cart {
        final GameTestHelper h;
        final BlockPos origin, local, motor;
        final FlightCockpit cab;
        final ServerSubLevel body;
        final UUID pilot=UUID.randomUUID();
        final BlockEntitySubLevelActor engine;
        Cart(GameTestHelper h,int x,String type,boolean shaft){
            this.h=h;
            var level=h.getLevel();
            origin=new BlockPos(x,180,19528);
            level.setChunkForced(x>>4,origin.getZ()>>4,true);
            level.getChunkAt(origin);
            for(var p:BlockPos.betweenClosed(origin.offset(-5,-2,-5),origin.offset(5,-2,5)))
                level.setBlock(p,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
            boolean hinged=type.equals("aeronautics:smart_propeller");
            // The smart propeller has a vertical shaft and a self-levelling hinge. Lower the
            // nose wheel by half a block to get a real, nonzero body-axis component on the pad.
            if(hinged)level.setBlockAndUpdate(origin.north(2).below(2),Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            var parts=new ArrayList<BlockPos>();
            for(var p:BlockPos.betweenClosed(origin.offset(-2,0,-2),origin.offset(2,0,1))){
                level.setBlock(p,Blocks.OAK_PLANKS.defaultBlockState(),2);
                parts.add(p.immutable());
            }
            level.setBlockAndUpdate(origin,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.NORTH));
            level.setBlockAndUpdate(origin.south(),CockpitContent.PILOT.get().defaultBlockState());
            for(var p:List.of(origin.north(2).below(),origin.west(2).south().below(),origin.east(2).south().below())){
                level.setBlockAndUpdate(p,CockpitContent.part(AirframeBlock.Kind.GEAR).defaultBlockState()
                        .setValue(AirframeBlock.FACING,Direction.NORTH));
                parts.add(p);
            }
            var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(type)).defaultBlockState();
            var mount=origin.east().south();
            boolean bearing=type.equals("aeronautics:propeller_bearing");
            if(bearing){
                // Two support columns leave room for the four real sails to sweep the deck.
                mount=origin.south().above(3);
                for(int i=1;i<=3;i++)for(var p:List.of(origin.south().above(i),origin.above(i))){
                    parts.add(p);
                    level.setBlockAndUpdate(p,Blocks.OAK_PLANKS.defaultBlockState());
                }
                state=state.setValue(DirectionalBlock.FACING,Direction.SOUTH);
            }else if(hinged){
                mount=mount.above();
                parts.add(mount);
                state=state.setValue(BlockStateProperties.HORIZONTAL_AXIS,Direction.Axis.Z);
            }else if(shaft)state=state.setValue(DirectionalBlock.FACING,Direction.SOUTH);
            else state=state.setValue(SmartVectorThrusterBlock.FACING,Direction.NORTH);
            level.setBlockAndUpdate(mount,state);
            if(shaft)level.setBlockAndUpdate(hinged?mount.below():mount.north(),AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(DirectionalBlock.FACING,hinged?Direction.UP:Direction.SOUTH));
            body=SubLevelAssemblyHelper.assembleBlocks(level,origin,parts,
                    new BoundingBox3i(x-2,179,19526,x+3,bearing?185:182,19530));
            local=body.getPlot().getCenterBlock();
            cab=(FlightCockpit)level.getBlockEntity(local);
            var joint=local.offset(mount.subtract(origin));
            motor=hinged?joint.below():joint.north();
            engine=(BlockEntitySubLevelActor)level.getBlockEntity(joint);
            cab.stopCockpit();
            cab.tuning().mode(TransportMode.AIRPLANE);
            if(shaft)h.runAtTickTime(5,()->((CreativeMotorBlockEntity)level.getBlockEntity(motor))
                    .generatedSpeed.setValue(128));
            if(bearing)h.runAtTickTime(10,()->{
                var axle=(MechanicalBearingBlockEntity)engine;
                var hub=axle.getBlockPos().south();
                level.setBlockAndUpdate(hub,Blocks.OAK_PLANKS.defaultBlockState());
                for(int i:new int[]{-2,-1,1,2})level.setBlockAndUpdate(hub.east(i),
                        AllBlocks.SAIL.getDefaultState().setValue(DirectionalBlock.FACING,Direction.SOUTH));
                level.addFreshEntity(new SuperGlueEntity(level,new AABB(hub.west(2)).minmax(new AABB(hub.east(2)))));
                axle.assemble();
                h.assertTrue(axle.isRunning() && axle.getLastAssemblyException()==null,"four-sail bearing assembly");
            });
        }

        // Actor forces can be queued in Sable without changing the rigid handle yet.
        // A velocity-only check would miss a second impulse and the resulting yaw.
        void actorStep(RigidBodyHandle handle,double dt,boolean held){
            var queue=body.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get()).getForceTotal();
            var linear=new Vector3d(queue.getLocalForce());
            var torque=new Vector3d(queue.getLocalTorque());
            engine.sable$physicsTick(body,handle,dt);
            if(!(engine instanceof BlockEntitySubLevelPropellerActor))return;
            double added=linear.distance(queue.getLocalForce()),spin=torque.distance(queue.getLocalTorque());
            if(held)h.assertTrue(added<1e-8 && spin<1e-8,"propeller pushed twice "+added+" / "+spin);
            else h.assertTrue(added>.01 && spin>.01,"released propeller missing native point force");
        }

        double rotor(){
            if(engine instanceof MechanicalBearingBlockEntity axle)return axle.getAngularSpeed();
            // Aeronautics is a runtime-only dependency. Read its public animation value directly.
            try{return engine.getClass().getField("rotationSpeed").getFloat(engine);}
            catch(ReflectiveOperationException e){throw new AssertionError("missing small propeller animation field",e);}
        }

        // A smart propeller refreshes its hinge axis during every actor step, including
        // the neutral step. Read the current vector before each cockpit substep.
        double projected(Direction nose,boolean reverse){
            var prop=(IFCCThruster)engine;
            var axis=reverse?prop.getFCCReverseForceDirection():prop.getFCCForceDirection();
            double dot=nose.getStepX()*axis[0]+nose.getStepZ()*axis[2];
            return reverse?-dot*prop.getFCCReverseMaxThrust():dot*prop.getFCCMaxThrust();
        }

        // Reset velocities only. Wheel loads and contacts come from the actual runway and suspension.
        // At rest the three tyres have no longitudinal slip, so an isolated substep measures pure thrust.
        double sample(Direction nose,int input,double speed,int contacts,boolean reverse,double capacity){
            var handle=RigidBodyHandle.of(body);
            var drive=cab.airplane();
            var q=body.logicalPose().orientation();
            var front=new Vector3d(nose.getStepX(),0,nose.getStepZ());
            var initial=q.transform(new Vector3d(front).mul(speed));
            handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate().add(initial),
                    handle.getAngularVelocity(new Vector3d()).negate());
            cab.pilot(pilot,input,nose);
            double dt=.025;
            cab.sable$physicsTick(body,handle,dt);
            actorStep(handle,dt,true);
            h.assertTrue(drive.dynamics().nativeContacts()==contacts && drive.reversing()==reverse,
                    "reverse interlock: contacts="+drive.dynamics().nativeContacts()+" reverse="+drive.reversing()+" speed="+speed);
            double mass=body.getMassTracker().getMass();
            double expected=reverse?Math.min(.5*capacity,1.6*mass):capacity;
            double delivered=drive.left()+drive.right();
            h.assertTrue(Math.abs(delivered-expected)<.01,"axial force "+delivered+" expected "+expected);
            if(engine instanceof FlightCockpit.DrivenPropeller){
                var prop=(IFCCThruster)engine;
                h.assertTrue(Math.abs(prop.getFCCDebugAllocatedForceMagnitude()-delivered)<.01,"stale FC propeller allocation");
                h.assertTrue((Math.abs(rotor())>.001)==(delivered>.001),"rotor speed disagrees with thrust");
            }
            if(speed==0){
                var force=q.transformInverse(handle.getLinearVelocity(new Vector3d())).mul(mass/dt);
                double axial=force.dot(front);
                h.assertTrue(force.distance(front.mul(reverse?-expected:expected))<.02,"missing or duplicate force "+force);
                h.assertTrue(handle.getAngularVelocity(new Vector3d()).length()<1e-5,"off-centre engine added torque");
                return axial;
            }
            return 0; // At speed, rolling resistance also contributes to the measured impulse.
        }
        void close(){
            cab.stopCockpit();
            h.getLevel().setChunkForced(origin.getX()>>4,origin.getZ()>>4,false);
            h.succeed();
        }
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void reversiblePropeller(GameTestHelper h){
        propeller(h,11848,"aeronautics:wooden_propeller");
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void reversibleAndesite(GameTestHelper h){
        propeller(h,11944,"aeronautics:andesite_propeller");
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void reversibleSmartPropeller(GameTestHelper h){
        propeller(h,11976,"aeronautics:smart_propeller");
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void assembledBearing(GameTestHelper h){
        var r=new Cart(h,12008,"aeronautics:propeller_bearing",true);
        var prop=(IFCCThruster)r.engine;
        var axle=(MechanicalBearingBlockEntity)r.engine;
        var angle=new float[1];
        h.runAtTickTime(32,()->{
            h.assertTrue(prop.isFCCLinked() && Math.abs(axle.getSpeed())==128 && r.rotor()==0,"idle four-sail bearing");
            prop.setFCCReverseAllowed(true);
            var nose=prop.getFCCForceDirection()[2]>0?Direction.SOUTH:Direction.NORTH;
            double push=r.sample(nose,1,0,3,false,r.projected(nose,false));
            double full=r.rotor();
            double pull=r.sample(nose,REVERSE,0,3,true,r.projected(nose,true));
            double back=r.rotor();
            h.assertTrue(push>0 && pull<0 && Math.abs(full-38.4)<.01 && back<0 && -back<full,
                    "bearing forward/reverse angular speed "+full+" / "+back);
            prop.setFCCReverseAllowed(false);
            r.sample(nose,REVERSE,0,3,true,0);
            r.sample(nose,1,0,3,false,r.projected(nose,false));
            angle[0]=axle.getInterpolatedAngle(1);
            SableHorizon.LOG.info("PLANE bearing 4 sails 128 RPM W={} R={} deg/t={}/{} no extra point force",push,pull,full,back);
        });
        h.runAtTickTime(36,()->{
            h.assertTrue(Math.abs(axle.getInterpolatedAngle(1)-angle[0])>5,"bearing angle stayed frozen under power");
            r.cab.stopPilot(r.pilot);
        });
        h.runAtTickTime(40,()->{
            h.assertTrue(prop.isFCCLinked() && r.rotor()==0 && prop.getFCCDebugAllocatedForceMagnitude()==0,"release held rotation");
            EngineControlState.enabled(axle,false);
        });
        h.runAtTickTime(56,()->{
            h.assertTrue(!prop.isFCCLinked() && r.rotor()!=0,"unbound bearing still controlled");
            r.actorStep(RigidBodyHandle.of(r.body),.025,false);
            EngineControlState.enabled(axle,true);
        });
        h.runAtTickTime(62,()->{
            h.assertTrue(prop.isFCCLinked() && r.rotor()==0,"reclaimed bearing not at rest");
            h.getLevel().removeBlock(r.motor,false);
        });
        h.runAtTickTime(76,()->{
            h.assertTrue(!prop.isFCCActive() && prop.getFCCMaxThrust()==0 && r.rotor()==0,"shaft loss retained bearing power");
            SableHorizon.LOG.info("PLANE bearing angle advanced, unbound native force, rebind and shaft loss passed");
            r.close();
        });
    }

    private static void propeller(GameTestHelper h,int xPos,String type){
        var r=new Cart(h,xPos,type,true);
        h.assertTrue(r.engine instanceof FlightCockpit.DrivenPropeller,type+" rotation adapter missing");
        h.runAtTickTime(24,()->{
            var prop=(IFCCThruster)r.engine;
            h.assertTrue(r.local.equals(prop.getFCCLinkedComputerPos()) && prop.supportsFCCReverseConfig(),type+" link");
            var nose=prop.getFCCForceDirection()[2]>0?Direction.SOUTH:Direction.NORTH;
            prop.setFCCReverseAllowed(true);
            double forward=r.projected(nose,false);
            h.assertTrue(prop.isFCCActive() && prop.isFCCReversible() && forward>0,type+" missing forward power");
            double push=r.sample(nose,1,0,3,false,forward);
            double frontRpm=r.rotor();
            double capacity=r.projected(nose,true);
            h.assertTrue(capacity>0,type+" missing reverse power");
            double pull=r.sample(nose,REVERSE,0,3,true,capacity);
            h.assertTrue(push>0 && pull<0,type+" failed direction change");
            h.assertTrue(frontRpm*r.rotor()<0,type+" rotor failed to reverse");
            SableHorizon.LOG.info("PLANE rotor {} W={} R={} no extra point force",type,frontRpm,r.rotor());
            SableHorizon.LOG.info("PLANE signed {} W={} R={} reverse capacity={}",type,push,pull,capacity);
            prop.setFCCReverseAllowed(false);
            r.sample(nose,REVERSE,0,3,true,0);
            r.sample(nose,1,0,3,false,r.projected(nose,false));
            prop.setFCCReverseAllowed(true);
            r.sample(nose,REVERSE|2,0,3,false,0);
            r.sample(nose,REVERSE,1.2,3,false,0);
            r.sample(nose,REVERSE,-2.65,3,true,0);
            r.sample(nose,REVERSE,0,3,true,r.projected(nose,true));
            // Remove one supporting patch at a time in the same tick to catch stale contact data.
            var level=h.getLevel();
            var nosePad=level.getBlockState(r.origin.north(2).below(2));
            for(int x:new int[]{-2,2,0}){
                var p=r.origin.offset(x,-2,x==0?-2:1);
                level.removeBlock(p,false);
                int contacts=x==-2?2:x==2?1:0;
                r.sample(nose,REVERSE,0,contacts,contacts>=2,contacts>=2?r.projected(nose,true):0);
            }
            for(int x:new int[]{-2,2,0})
                level.setBlockAndUpdate(r.origin.offset(x,-2,x==0?-2:1),x==0?nosePad:Blocks.GRAY_CONCRETE.defaultBlockState());
            r.cab.stopPilot(r.pilot);
            level.removeBlock(r.motor,false);
        });
        h.runAtTickTime(34,()->{
            var prop=(IFCCThruster)r.engine;
            h.assertTrue(!prop.isFCCActive() && prop.getFCCReverseMaxThrust()==0,"removed shaft still powered");
            r.sample(Direction.NORTH,REVERSE,0,3,true,0);
            SableHorizon.LOG.info("PLANE reverse propeller {}: permission, brake, speed, 3/2/1/0 contacts, shaft loss",type);
            r.close();
        });
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void fixedFanDirection(GameTestHelper h){
        var r=new Cart(h,11880,"create:encased_fan",true);
        h.runAtTickTime(24,()->{
            var fan=(IFCCThruster)r.engine;
            var axis=fan.getFCCNozzleDir().getOpposite();
            h.assertTrue(!fan.isFCCReversible() && fan.getFCCMaxThrust()>0,"missing one-way fan");
            r.sample(axis,REVERSE,0,3,true,0);
            r.sample(axis.getOpposite(),REVERSE,0,3,true,fan.getFCCMaxThrust());
            r.sample(axis.getOpposite(),0,0,3,false,0);
            h.assertTrue(fan.isFCCLinked() && fan.getFCCDebugAppliedForceMagnitude()==0,"native fan takeover");
            SableHorizon.LOG.info("PLANE reverse fan: actual direction only, neutral on release");
            r.close();
        });
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void reverseSmartAndTelemetry(GameTestHelper h){
        var r=new Cart(h,11912,"create_flight_control:creative_smart_vector_thruster",false);
        var player=new FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"ReverseTester")){
            @Override public OptionalInt openMenu(net.minecraft.world.MenuProvider provider,
                    java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer){
                containerMenu=provider.createMenu(44,getInventory(),this);
                return OptionalInt.of(44);
            }
        };
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        h.runAtTickTime(24,()->{
            var smart=(SmartVectorThrusterBlockEntity)r.engine;
            smart.active=true;
            double rating=smart.getEffectiveMaxThrustForComputer();
            h.assertTrue(rating>0 && smart.isLinkedTo(r.local),"missing linked Smart nozzle");
            r.sample(Direction.SOUTH,REVERSE,0,3,true,0);
            r.sample(Direction.NORTH,REVERSE,0,3,true,rating);
            double delivered=r.cab.airplane().left()+r.cab.airplane().right();
            h.assertTrue(new Vector3d(smart.allocatedForce).distance(new Vector3d(0,0,delivered))<.01,
                    "Smart allocation differs from delivered force");
            r.sample(Direction.NORTH,2,0,3,false,0);
            h.assertTrue(new Vector3d(smart.allocatedForce).length()==0,"brake retained allocation");
            r.cab.stopPilot(r.pilot);
            player.setPos(r.origin.getX()+.5,r.origin.getY()+1,r.origin.getZ()+1.5);
            PilotMenu.open(player,r.local.south(),false);
            h.assertTrue(player.containerMenu instanceof PilotMenu,"controller did not open");
            ((PilotMenu)player.containerMenu).action(player,PilotMenu.INPUT,"",REVERSE,100);
        });
        h.runAtTickTime(30,()->{
            var menu=(PilotMenu)player.containerMenu;
            menu.broadcastChanges();
            double speed=menu.display.getDouble("Longitudinal");
            h.assertTrue(menu.display.getBoolean("Reverse") && speed<-.01,"no sustained reverse motion "+menu.display);
            menu.action(player,PilotMenu.INPUT,"",2,100);
            SableHorizon.LOG.info("PLANE reverse Smart: allocation, brake, controller, longitudinal={}",speed);
            r.close();
        });
    }
}
