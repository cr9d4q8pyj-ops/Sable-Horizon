package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.*;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.*;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_gear")
@PrefixGameTestTemplate(false)
public final class LandingGearTests {
    @GameTest(template="empty",timeoutTicks=20)
    public static void noseWheelSteering(GameTestHelper h){
        var cab=new BlockPos(-712396,123,138150);
        for(var nose:Direction.Plane.HORIZONTAL)for(int key:new int[]{6,7}){
            var server=new SurfaceMotion();
            var client=new SurfaceMotion();
            var center=cab.relative(nose,-4);
            var com=new Vector3d(center.getX()+.5,center.getY(),center.getZ()+.5);
            var front=cab.relative(nose,-1);
            var main=cab.relative(nose,-5);
            var tag=new net.minecraft.nbt.CompoundTag();
            server.command(1<<key,nose,com,cab);
            server.write(tag);
            h.assertTrue(server.changed() && !server.changed(),"duplicate updates");
            client.read(tag,100);
            double low=client.steering(nose,front,cab,120,0);
            double fast=client.steering(nose,front,cab,120,32);
            h.assertTrue(Math.abs(low-(key==7?-.42:.42))<.00001 && low*fast>0 && Math.abs(fast)<.04,
                    "steering sense or speed attenuation "+nose+" "+low+" "+fast);
            h.assertTrue(client.steering(nose,main,cab,120,0)==0 && client.steering(nose,center,cab,120,0)==0
                    && client.steering(nose.getOpposite(),front,cab,120,0)==0,"main/wrong wheel steered");
            server.neutral();
            var blank=new net.minecraft.nbt.CompoundTag();
            server.write(blank);
            client.read(blank,121);
            h.assertTrue(blank.isEmpty() && client.steering(nose,front,cab,123,0)*low>0
                    && client.steering(nose,main,cab,123,0)==0 && client.steering(nose,front,cab,140,0)==0,
                    "bad steering return");
        }
        SableHorizon.LOG.info("GEAR steering four headings, both signs, main fixed, speed attenuation and neutral");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void sizesAndStroke(GameTestHelper h){
        var l=h.getLevel();
        var sample=h.absolutePos(new BlockPos(2,2,2));
        var gear=CockpitContent.part(AirframeBlock.Kind.GEAR);
        var state=gear.defaultBlockState();
        h.assertTrue(state.getValue(LandingGearBlock.SIZE)==GearSize.MEDIUM,"old save default");
        var p=new FakePlayer(l,new GameProfile(UUID.randomUUID(),"Fitter"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(sample.getCenter().add(0,0,2));
        l.setBlockAndUpdate(sample,state);
        var hit=new BlockHitResult(sample.getCenter(),Direction.UP,sample,false);
        for(var size:List.of(GearSize.LARGE,GearSize.SMALL,GearSize.MEDIUM)){
            l.getBlockState(sample).useWithoutItem(l,p,hit);
            var sized=l.getBlockState(sample);
            h.assertTrue(sized.getValue(LandingGearBlock.SIZE)==size && ((AirframeBlock.Marker)l.getBlockEntity(sample)).section().size()==size,"selection failed");
            h.assertTrue(sized.rotate(Rotation.CLOCKWISE_90).getValue(LandingGearBlock.SIZE)==size,"rotation lost size");
            var restored=net.minecraft.nbt.NbtUtils.readBlockState(l.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                    net.minecraft.nbt.NbtUtils.writeBlockState(sized));
            h.assertTrue(sized==restored,"lost size on reload");
            for(double dt:new double[]{.01,.025,.05,.1})for(double v:new double[]{-50,-3,-1,0,1}){
                double load=size.support(size.travel()*.5,v,9.81,dt);
                h.assertTrue(load>=0 && load<=39.24 && (v<0)==(load>0),"suspension sign/limit");
                h.assertTrue(size.support(0,v,9.81,dt)==0 && size.support(size.travel(),v,9.81,dt)==0,"hard stop or free extension");
            }
        }
        var o=new BlockPos(11368,174,11840);
        var chunks=new HashSet<net.minecraft.world.level.ChunkPos>();
        for(var pos:BlockPos.betweenClosed(o.offset(-13,-3,-13),o.offset(13,-3,13))){
            var chunk=new net.minecraft.world.level.ChunkPos(pos);
            if(chunks.add(chunk)){l.setChunkForced(chunk.x,chunk.z,true);l.getChunk(chunk.x,chunk.z);}
            l.setBlock(pos,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
        }
        var plane=Trainer.assemble(l,o,Direction.NORTH,null);
        var cab=NavigationService.cockpit(plane);
        var d=((CockpitControl)cab).airplane().dynamics();
        var handle=RigidBodyHandle.of(plane);
        h.runAtTickTime(20,()->{
            h.assertTrue(d.nativeContacts()==3 && d.speed()<.05,"unstable at rest");
            var base=new Vector3d(plane.logicalPose().position());
            var orientation=new Quaterniond(plane.logicalPose().orientation());
            var placements=NativeEngine.Layout.read(plane).parts().stream().filter(it->it.kind()==AirframeBlock.Kind.GEAR).map(AirframeBlock.Section::pos).toList();
            h.assertTrue(placements.size()==3,"expected tricycle");
            for(var size:GearSize.values()){
                for(var pos:placements)l.setBlockAndUpdate(pos,l.getBlockState(pos).setValue(LandingGearBlock.SIZE,size));
                NativeEngine.Layout.invalidate(plane);
                for(var section:NativeEngine.Layout.read(plane).parts())if(section.kind()==AirframeBlock.Kind.GEAR)
                    h.assertTrue(section.size()==size,"stale wheel cache");
                for(double gap:new double[]{size.travel()+.08,size.travel()*.5}){
                    handle.teleport(new Vector3d(base).add(0,gap,0),orientation);
                    SubLevelContainer.getContainer(l).physicsSystem().updatePose(plane);
                    plane.updateLastPose();
                    var v=new Vector3d(0,-2,0);
                    handle.addLinearAndAngularVelocity(handle.getLinearVelocity(new Vector3d()).negate().add(v),
                            handle.getAngularVelocity(new Vector3d()).negate());
                    ((BlockEntitySubLevelActor)cab).sable$physicsTick(plane,handle,.025);
                    double delta=handle.getLinearVelocity(new Vector3d()).y+2;
                    if(gap>size.travel())h.assertTrue(d.nativeContacts()==0 && d.compression()==0 && Math.abs(delta)<.02,"airborne forces "+delta);
                    else{
                        h.assertTrue(d.nativeContacts()==3 && Math.abs(d.compression()-.5)<.06 && delta>.25 && delta<1.01,
                                "bad stroke "+size+" load="+delta+" stroke="+d.compression()+" contacts="+d.nativeContacts());
                        SableHorizon.LOG.info("GEAR {} travel={} compression={} deltaV={}",size,size.travel(),d.compression(),delta);
                    }
                }
            }
        });
        h.runAtTickTime(65,()->{
            h.assertTrue(d.contacts()==3 && d.speed()<.05,"persistent bounce");
            SableHorizon.LOG.info("GEAR sizes=3 travel=2/3/4 selection=ok reload=ok rest={}",d.speed());
            for(var chunk:chunks)l.setChunkForced(chunk.x,chunk.z,false);
            h.succeed();
        });
    }
}
