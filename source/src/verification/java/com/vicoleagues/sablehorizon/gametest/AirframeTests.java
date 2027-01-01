package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.mojang.authlib.GameProfile;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_training")
@PrefixGameTestTemplate(false)
public final class AirframeTests {
    private static final double DT=.025;
    private static BlockPos pad(GameTestHelper h,int x){
        var origin=new BlockPos(x,174,11000);
        chunks(h.getLevel(),origin,true);
        for(var p:BlockPos.betweenClosed(origin.offset(-13,-3,-30),origin.offset(13,-3,12)))
            h.getLevel().setBlock(p,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
        return origin;
    }
    private static void chunks(ServerLevel level,BlockPos origin,boolean load){
        for(int x=(origin.getX()-14)>>4;x<=(origin.getX()+14)>>4;x++)
            for(int z=(origin.getZ()-32)>>4;z<=(origin.getZ()+15)>>4;z++){
                level.setChunkForced(x,z,load);
                if(load)level.getChunk(x,z);
            }
    }
    private record Measurement(double mass,double lift,double rotate,Vector3d force,Vector3d spin){}
    private static final class Rig {
        final BlockPos origin,local;
        final CockpitControl cab;
        final ServerSubLevel sub;
        final ServerLevel level;
        final UUID pilot=UUID.randomUUID();
        final AirplaneDrive drive;
        final AirframeDynamics d;
        Rig(GameTestHelper h,int x){
            level=h.getLevel();
            origin=pad(h,x);
            sub=Trainer.assemble(level,origin,Direction.NORTH,null);
            var be=NavigationService.cockpit(sub);
            local=be.getBlockPos().subtract(Trainer.CAB);
            cab=(CockpitControl)be;
            drive=cab.airplane();
            d=drive.dynamics();
        }
        // Controlled initial conditions for an isolated substep, never used by the circuit or taxi tests.
        void airborne(){
            RigidBodyHandle.of(sub).teleport(new Vector3d(origin.getX(),200,origin.getZ()),new Quaterniond());
            SubLevelContainer.getContainer(level).physicsSystem().updatePose(sub);
            sub.updateLastPose();
        }
        Measurement sample(int mask,double forward,double vertical){
            if(mask>=0)cab.pilot(pilot,mask,Direction.NORTH);
            else cab.stopPilot(pilot);
            var handle=RigidBodyHandle.of(sub);
            var v=new Vector3d(0,vertical,-forward);
            var target=new Vector3d();var omega=new Vector3d();
            // Let the spring-loaded control surfaces settle without integrating body motion.
            for(int i=0;i<80;i++){
                handle.addLinearAndAngularVelocity(handle.getLinearVelocity(target).negate().add(v),
                        handle.getAngularVelocity(omega).negate());
                ((BlockEntitySubLevelActor)cab).sable$physicsTick(sub,handle,DT);
            }
            var mass=sub.getMassTracker().getMass();
            return new Measurement(mass,d.lift(),d.rotateSpeed(),handle.getLinearVelocity(target).sub(v).mul(mass/DT),
                    handle.getAngularVelocity(omega));
        }
        void close(){cab.stopCockpit();chunks(level,origin,false);}
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void surfacesAndGlide(GameTestHelper h){
        var r=new Rig(h,11000);
        h.runAtTickTime(12,()->{
            r.airborne();
            var rest=r.sample(0,0,0);
            h.assertTrue(rest.force.length()<.001 && rest.spin.length()<1e-5 && r.d.contacts()==0,"Phantom lift at rest");
            var straight=r.sample(0,15,0);
            h.assertTrue(straight.lift>0&&straight.force.y>0&&straight.force.z>0&&Math.abs(straight.spin.z)<1e-4,"Asymmetric trim or thrust");
            var left=r.sample(4,15,0);var right=r.sample(8,15,0);
            var up=r.sample(32,15,0);var down=r.sample(16,15,0);
            var q=r.sample(64,15,0);var e=r.sample(128,15,0);
            SableHorizon.LOG.info("AIRTEST controls neutral={} A={} D={} Space={} Ctrl={} Q={} E={}",
                    straight.spin,left.spin.z,right.spin.z,up.spin.x,down.spin.x,q.spin.y,e.spin.y);
            h.assertTrue(left.spin.z>.001 && right.spin.z<-.001 && Math.abs(left.spin.z+right.spin.z)<.0001,"Aileron direction or symmetry");
            h.assertTrue(up.spin.x>straight.spin.x+.001 && down.spin.x<straight.spin.x-.001,"Elevator direction");
            h.assertTrue(q.spin.y>.001 && e.spin.y<-.001 && Math.abs(q.spin.y+e.spin.y)<.0001,"Rudder direction or symmetry");
            var power=r.sample(1,15,0);
            var off=r.sample(-1,15,0);
            var brake=r.sample(3,15,0);
            h.assertTrue(Math.abs(power.force.z-straight.force.z+400)<.05 && off.force.distance(straight.force)<.05 &&
                    brake.force.distance(off.force)<.05 && !r.drive.powered(),"Unpiloted glide, brake in air or combined W/S");
            r.sample(0,12,-4);
            h.assertTrue(r.d.stalled() && r.d.alpha()>WingSection.STALL,"No stall indication");
            r.sample(0,12,-.5);
            h.assertTrue(!r.d.stalled() && r.d.contacts()==0,"Stall warning locked");
            r.cab.stopCockpit();
            r.cab.tuning().mode(TransportMode.AIRSHIP);
            var mode=r.sample(-1,15,0);
            h.assertTrue(mode.force.length()<.05&&mode.spin.length()<.0001,"Wings active in airship mode");
            SableHorizon.LOG.info("AIRTEST glide={} brakeInAir={} airship={} stallRecovered=true",off.force,brake.force,mode.force);
            r.close();h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=110)
    public static void finishesPreserveFlight(GameTestHelper h){
        var r=new Rig(h,14360);
        int[] inputs={0,1,8|32|128,4|16|64,2};
        var base=new Measurement[inputs.length];
        h.runAtTickTime(12,()->{
            r.airborne();
            for(int i=0;i<inputs.length;i++)base[i]=r.sample(inputs[i],15,-.5);
            int n=0;
            for(var offset:Trainer.blueprint().keySet()){
                var at=r.local.offset(offset);
                var state=r.level.getBlockState(at);
                if(!(state.getBlock() instanceof AirframeBlock part) || part.kind==AirframeBlock.Kind.GEAR)continue;
                var next=CockpitContent.copycat(part.kind).defaultBlockState().setValue(AirframeBlock.FACING,state.getValue(AirframeBlock.FACING));
                var material=switch(part.kind){
                    case WING -> com.simibubi.create.AllBlocks.ANDESITE_CASING.get();
                    case AILERON -> Blocks.SPRUCE_PLANKS;
                    case ELEVATOR -> Blocks.WAXED_CUT_COPPER;
                    case RUDDER -> Blocks.LIGHT_BLUE_STAINED_GLASS;
                    default -> throw new IllegalArgumentException();
                };
                r.level.setBlockAndUpdate(at,next);
                var tag=new net.minecraft.nbt.CompoundTag();
                tag.put("HorizonSkin",net.minecraft.nbt.NbtUtils.writeBlockState(material.defaultBlockState()));
                var marker=(AirframeBlock.Marker)r.level.getBlockEntity(at);
                marker.loadCustomOnly(tag,r.level.registryAccess());
                h.assertTrue(marker.skin()!=null && marker.skin().is(material),"Incorrect camouflaged panel");
                n++;
            }
            h.assertTrue(n==48,"Expected the whole trainer to be resurfaced");
        });
        h.runAtTickTime(18,()->{
            r.airborne();
            double maxForce=0,maxSpin=0,maxLift=0;
            for(int i=0;i<inputs.length;i++){
                var current=r.sample(inputs[i],15,-.5);
                var expected=base[i];
                h.assertTrue(Math.abs(current.mass-expected.mass)<1e-8 && Math.abs(current.rotate-expected.rotate)<1e-6,
                        "Cosmetic weight or airfoil area changed");
                maxLift=Math.max(maxLift,Math.abs(current.lift-expected.lift));
                maxForce=Math.max(maxForce,current.force.distance(expected.force));
                maxSpin=Math.max(maxSpin,current.spin.distance(expected.spin));
            }
            SableHorizon.LOG.info("WINGTEST converted=48 inputs=5 mass={} rotate={} deltaLift={} deltaForce={} deltaOmega={}",
                    base[0].mass,base[0].rotate,maxLift,maxForce,maxSpin);
            h.assertTrue(maxLift<.01 && maxForce<.02 && maxSpin<1e-5,"Flow or torques changed after repainting");
            h.assertTrue(r.d.wings()==22 && r.d.ailerons()==16 && r.d.elevators()==6 && r.d.rudders()==4 && r.d.gear()==3,
                    "Lost panel after upgrade");
            r.close();h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void rebuildInFlight(GameTestHelper h){
        var r=new Rig(h,11128);
        var m=new Measurement[4];
        var cargo=r.local.offset(0,2,0);
        var wing=CockpitContent.part(AirframeBlock.Kind.WING).defaultBlockState();
        var tip=r.local.offset(9,0,2);
        var marker=CockpitContent.LOOK_HERE.get().defaultBlockState();
        h.runAtTickTime(10,()->{
            r.airborne();
            m[0]=r.sample(0,14,0);
            h.assertTrue(r.d.wings()==22 && r.d.ailerons()==16 && r.d.elevators()==6 && r.d.rudders()==4 && r.d.gear()==3,"Base geometry");
            for(int i=0;i<5;i++)r.level.setBlockAndUpdate(cargo.south(i),Blocks.IRON_BLOCK.defaultBlockState());
        });
        h.runAtTickTime(13,()->{
            r.airborne();m[1]=r.sample(0,14,0);
            for(int i=0;i<5;i++)r.level.removeBlock(cargo.south(i),false);
            r.level.setBlockAndUpdate(tip,wing);r.level.setBlockAndUpdate(tip.west(18),wing);
        });
        h.runAtTickTime(16,()->{
            r.airborne();m[2]=r.sample(0,14,0);
            h.assertTrue(r.d.wings()==24,"Added wings not counted");
            r.level.removeBlock(tip,false);r.level.removeBlock(tip.west(18),false);
            for(int x=6;x<=8;x++)for(int z=1;z<=3;z++)r.level.removeBlock(r.local.offset(x,0,z),false);
            r.level.removeBlock(r.local.offset(8,1,2),false);
        });
        h.runAtTickTime(20,()->{
            r.airborne();m[3]=r.sample(0,14,0);
            for(int i=0;i<m.length;i++)SableHorizon.LOG.info(String.format(Locale.ROOT,
                    "AIRTEST variant=%s mass=%.3f rotate=%.3f lift=%.3f rollRate=%.6f",List.of("base","cargo","wider","broken").get(i),
                    m[i].mass,m[i].rotate,m[i].lift,m[i].spin.z));
            h.assertTrue(m[1].mass>m[0].mass && m[1].rotate>m[0].rotate && Math.abs(m[1].lift-m[0].lift)<.1,"Payload did not raise rotation speed");
            h.assertTrue(m[2].rotate<m[0].rotate && m[2].lift>m[0].lift && Math.abs(m[2].spin.z)<.0001,"Extra wings ineffective or asymmetric");
            h.assertTrue(r.d.wings()==19 && r.d.ailerons()==10 && m[3].lift<m[0].lift && m[3].spin.z<-.001,"Starboard wing loss did not cause right bank");
            r.level.setBlockAndUpdate(tip.west(18),wing.setValue(AirframeBlock.FACING,Direction.EAST));
            r.sample(0,14,0);
            h.assertTrue(r.d.misaligned()==1,"Wrong-way part ignored");
            r.level.setBlockAndUpdate(tip.west(18),wing);
            r.sample(0,14,0);
            h.assertTrue(r.d.misaligned()==0,"Rotation left stale geometry");
            r.level.setBlockAndUpdate(cargo,marker.setValue(LookHereBlock.FACING,Direction.WEST));
            r.sample(-1,14,0);
            h.assertTrue(r.d.wings()==0 && r.d.misaligned()>30,"Direction marker did not set unpiloted reference");
            r.level.setBlockAndUpdate(cargo.south(),marker);
            h.assertTrue(NativeEngine.Layout.read(r.sub).markers().conflict(),"Direction conflict missed");
            r.level.removeBlock(cargo,false);
            h.assertTrue(!NativeEngine.Layout.read(r.sub).markers().conflict(),"Stale marker");
            r.close();h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=85)
    public static void controllerLease(GameTestHelper h){
        var r=new Rig(h,12152);
        // FakePlayer normally discards all menus. Let the real provider construct the
        // server menu here. Its actual network opening is tested in the jar client.
        var p=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"FlightTester")){
            @Override public OptionalInt openMenu(net.minecraft.world.MenuProvider provider,
                    java.util.function.Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer){
                this.containerMenu=provider.createMenu(38,getInventory(),this);
                return OptionalInt.of(38);
            }
        };
        var guest=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"FlightGuest"));
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(r.origin.getX()+.5,r.origin.getY()+1,r.origin.getZ());
        var controller=r.local.north(2);
        h.runAtTickTime(12,()->{
            PilotMenu.open(p,controller,false);
            h.assertTrue(p.containerMenu instanceof PilotMenu,"Failed to open pilot controller");
            var menu=(PilotMenu)p.containerMenu;
            menu.action(guest,PilotMenu.INPUT,"",1,100);
            h.assertTrue(!r.drive.piloted(),"Guest stole controller");
            menu.action(p,PilotMenu.INPUT,"",1|32,75);
            h.assertTrue(r.drive.powered() && r.drive.keys()==33 && r.drive.limit()==75,"Pilot keys or throttle lost");
            menu.action(p,PilotMenu.INPUT,"",0,75);
            h.assertTrue(!r.drive.powered() && r.drive.keys()==0,"Same-tick release dropped");
            menu.action(p,PilotMenu.INPUT,"",1,101);
            h.assertTrue(!r.drive.piloted() && !menu.display.getString("Error").isEmpty(),"Invalid throttle retained control");
        });
        h.runAtTickTime(13,()->{
            var menu=(PilotMenu)p.containerMenu;
            menu.action(p,PilotMenu.INPUT,"",1,60);
            h.assertTrue(r.drive.powered() && r.drive.limit()==60,"Cannot re-engage");
        });
        h.runAtTickTime(27,()->{
            h.assertTrue(!r.drive.piloted() && !r.drive.powered() && r.drive.left()+r.drive.right()==0,"Heartbeat timeout did not cut thrust");
            var menu=(PilotMenu)p.containerMenu;
            menu.action(p,PilotMenu.INPUT,"",1,30);
            p.setPos(0,180,0);
            menu.broadcastChanges();
            h.assertTrue(!menu.stillValid(p) && !r.drive.piloted(),"Lost reach did not revoke controller");
            SableHorizon.LOG.info("AIRTEST controller guest=blocked release=immediate limit=checked timeout=off reach=off");
            p.closeContainer();r.close();h.succeed();
        });
    }

    @GameTest(template="empty",timeoutTicks=165)
    public static void steeringAndBraking(GameTestHelper h){
        var left=new Rig(h,11256);var right=new Rig(h,11384);
        h.onEachTick(()->{
            int t=(int)h.getTick();
            if(t<10)return;
            if(t%2==0)for(var r:List.of(left,right)){
                int mask=t<52?1:2;
                if(t>=21 && t<52)mask|=(r==left?64:128);
                r.cab.pilot(r.pilot,mask,Direction.NORTH);
                r.drive.setPowerLimit(r.pilot,60);
            }
            if(t==51){
                double a=Math.toDegrees(left.d.heading()),b=Math.toDegrees(right.d.heading());
                SableHorizon.LOG.info("AIRTEST steering left={} right={} speed={} thrust={}",a,b,left.d.speed(),left.drive.left()+left.drive.right());
                h.assertTrue(a<-4 && b>4 && Math.abs(a+b)<.6 && left.d.contacts()==3 && right.d.contacts()==3,"Taxi response/symmetry");
                h.assertTrue(left.d.speed()>2 && left.drive.left()==120 && left.drive.right()==120,"Throttle limit");
            }
            if(t==95){
                SableHorizon.LOG.info("AIRTEST braking left={} right={}",left.d.speed(),right.d.speed());
                for(var r:List.of(left,right)){
                    h.assertTrue(r.d.contacts()==3 && r.d.speed()<.05 && !r.drive.powered(),"Ground brake ineffective");
                    r.close();
                }
                h.succeed();
            }
        });
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void buildSafetyAndRotation(GameTestHelper h){
        var level=h.getLevel();
        var start=pad(h,11512);
        var corner=start.offset(7,-2,8);
        var gap=start.offset(6,-3,-4);
        for(int i=0;i<2;i++){
            if(i==0)level.setBlockAndUpdate(corner,Blocks.DIAMOND_BLOCK.defaultBlockState());
            else level.removeBlock(gap,false);
            boolean rejected=false;
            try{Trainer.assemble(level,start,Direction.NORTH,null);}
            catch(IllegalStateException expected){rejected=true;}
            h.assertTrue(rejected && level.getBlockState(start.offset(Trainer.CAB)).isAir(),"Obstructed or unsupported trainer built");
            if(i==0)h.assertTrue(level.getBlockState(corner).is(Blocks.DIAMOND_BLOCK),"Obstruction overwritten");
            level.removeBlock(corner,false);
            level.setBlockAndUpdate(gap,Blocks.GRAY_CONCRETE.defaultBlockState());
        }
        Trainer.blueprint().forEach((p,b)->SableHorizon.LOG.info("LARK|{}|{}|{}|{}",p.getX(),p.getY(),p.getZ(),BuiltInRegistries.BLOCK.getKey(b.getBlock())));
        var planes=new LinkedHashMap<Direction,ServerSubLevel>();
        for(var dir:Direction.Plane.HORIZONTAL){
            int x=11512+planes.size()*128;
            var p=planes.isEmpty()?start:pad(h,x);
            planes.put(dir,Trainer.assemble(level,p,dir,null));
            boolean refused=false;
            try{Trainer.assemble(level,p,dir,null);}
            catch(IllegalStateException occupied){refused=true;}
            h.assertTrue(refused,"Overlapped a moving sublevel");
        }
        var pilot=UUID.randomUUID();
        h.runAtTickTime(10,()->{
            for(var pair:planes.entrySet()){
                var be=NavigationService.cockpit(pair.getValue());
                var c=(CockpitControl)be;var d=c.airplane().dynamics();
                h.assertTrue(be.getBlockState().getValue(CockpitBlock.FACING)==pair.getKey() && d.misaligned()==0 && d.contacts()==3 &&
                        d.wings()==22 && NativeEngine.Layout.read(pair.getValue()).engines().size()==2,"Orientation or merge "+pair.getKey());
                c.pilot(pilot,1,pair.getKey());
            }
        });
        h.runAtTickTime(15,()->{
            for(var pair:planes.entrySet()){
                var c=(CockpitControl)NavigationService.cockpit(pair.getValue());
                var d=c.airplane();
                h.assertTrue(d.left()>0 && d.left()<150 && d.left()==d.right(),"Ground thrust did not ramp symmetrically");
                c.pilot(pilot,1,pair.getKey());
            }
        });
        h.runAtTickTime(21,()->{
            for(var pair:planes.entrySet())((CockpitControl)NavigationService.cockpit(pair.getValue())).pilot(pilot,1,pair.getKey());
        });
        h.runAtTickTime(27,()->{
            int i=0;
            for(var pair:planes.entrySet()){
                var c=(CockpitControl)NavigationService.cockpit(pair.getValue());
                var v=RigidBodyHandle.of(pair.getValue()).getLinearVelocity(new Vector3d());
                var dir=pair.getKey();
                h.assertTrue(c.airplane().left()==200 && c.airplane().right()==200 &&
                        v.x*dir.getStepX()+v.z*dir.getStepZ()>.3,"Wrong engine direction "+pair.getKey());
                c.stopCockpit();
                chunks(level,start.east(128*i++),false);
            }
            SableHorizon.LOG.info("AIRTEST deployment directions=4 obstruction=protected gap=rejected overlap=rejected parts={}",Trainer.blueprint().size());
            h.succeed();
        });
    }
}
