package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.LandingGearBlock;
import com.vicoleagues.sablehorizon.aero.ExternalWheels;
import com.vicoleagues.sablehorizon.aero.GearSize;
import com.vicoleagues.sablehorizon.cockpit.CockpitBlock;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_wheels")
@PrefixGameTestTemplate(false)
public final class ExternalWheelTests {
    private static ItemStack item(String id){
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow().getDefaultInstance();
    }
    private static void mount(BlockEntity be,ItemStack wheel){
        try{
            var inventory=be.getClass().getMethod("getInventory").invoke(be);
            inventory.getClass().getMethod("setItem",int.class,ItemStack.class).invoke(inventory,0,wheel);
        }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }

    @GameTest(template="empty",timeoutTicks=260)
    public static void wheelMount(GameTestHelper h){
        var l=h.getLevel();
        int x=3304,z=5480,y=170;
        l.setChunkForced(x>>4,z>>4,true);l.getChunk(x>>4,z>>4);
        var center=new BlockPos(x,y+5,z);
        var mount=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("offroad:wheel_mount")).orElseThrow();
        h.assertTrue(ExternalWheels.inspect(null)==null && ExternalWheels.tire(ItemStack.EMPTY)==null,"empty inputs");
        var tires=List.of("offroad:small_tire","offroad:tire","offroad:large_tire","offroad:monstrous_tire",
                "create:flywheel","create:water_wheel","create:large_water_wheel","create:crushing_wheel",
                "create:mechanical_roller","offroad:rockcutting_wheel");
        double[] radius={.75,.96875,1.25,2,1.375,1,2.4375,1,.7,.8};
        var sizes=List.of(GearSize.SMALL,GearSize.MEDIUM,GearSize.LARGE,GearSize.LARGE);
        // A held rubber tyre is a reusable sizing reference on Horizon struts.
        var sample=center.west(5);
        l.setBlockAndUpdate(sample,CockpitContent.part(AirframeBlock.Kind.GEAR).defaultBlockState());
        var player=new FakePlayer(l,new GameProfile(UUID.randomUUID(),"WheelTester"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(sample.getCenter().add(0,0,2));
        var hit=new BlockHitResult(sample.getCenter(),Direction.SOUTH,sample,false);
        for(int i=0;i<sizes.size();i++){
            var stack=item(tires.get(i));
            player.setItemInHand(InteractionHand.MAIN_HAND,stack);
            h.assertTrue(l.getBlockState(sample).useItemOn(stack,l,player,InteractionHand.MAIN_HAND,hit).consumesAction()
                    && stack.getCount()==1 && l.getBlockState(sample).getValue(LandingGearBlock.SIZE)==sizes.get(i),
                    "non-destructive size sample "+tires.get(i));
        }
        l.removeBlock(sample,false);
        var parts=new ArrayList<BlockPos>();
        for(int a=-7;a<=7;a++)for(int b=-7;b<=7;b++)
            l.setBlock(new BlockPos(x+a,y,z+b),Blocks.STONE.defaultBlockState(),2);
        for(int a=-1;a<=1;a++)for(int b=-2;b<=2;b++){
            var p=center.offset(a,0,b);
            if(Math.abs(a)==1 && Math.abs(b)==2){
                l.setBlockAndUpdate(p,mount.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,a>0?Direction.EAST:Direction.WEST));
                var be=l.getBlockEntity(p);
                mount(be,item("offroad:tire"));
                h.assertTrue(ExternalWheels.inspect(be)==null,"stationary mount counted");
            }else if(p.equals(center)){
                l.setBlockAndUpdate(p,CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.NORTH));
            }else l.setBlockAndUpdate(p,Blocks.OAK_PLANKS.defaultBlockState());
            parts.add(p);
        }
        var sub=SubLevelAssemblyHelper.assembleBlocks(l,center,parts,new BoundingBox3i(
                center.getX()-1,center.getY(),center.getZ()-2,center.getX()+2,center.getY()+1,center.getZ()+3));
        var wheels=new ArrayList<BlockEntity>();
        for(var holder:sub.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
            if(be.getBlockState().is(mount))wheels.add(be);
        h.assertTrue(wheels.size()==4,"no mounted assembly");
        var cab=(CockpitControl)NavigationService.cockpit(sub);
        cab.tuning().mode(TransportMode.AIRPLANE);
        var d=cab.airplane().dynamics();
        var test=wheels.getFirst();
        mount(test,ItemStack.EMPTY);
        h.assertTrue(ExternalWheels.inspect(test)==null,"empty mount");
        var noTire=item("offroad:tire");
        noTire.remove(BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("offroad:tire")));
        mount(test,noTire);
        h.assertTrue(ExternalWheels.inspect(test)==null,"missing tyre data");
        for(int i=0;i<tires.size();i++){
            var stack=item(tires.get(i));
            h.assertTrue(ExternalWheels.tire(stack)==(i<4?sizes.get(i):null),"wrong size "+tires.get(i));
            mount(test,stack);
            var contact=ExternalWheels.inspect(test);
            h.assertTrue(contact!=null && contact.axle()==Direction.Axis.X && !contact.grounded()
                    && Math.abs(contact.bottom()-(.5-radius[i]-.65))<1e-6,"wrong radius "+tires.get(i)+" "+contact);
        }
        var original=test.getBlockState();
        l.setBlockAndUpdate(test.getBlockPos(),original.setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));
        h.assertTrue(ExternalWheels.inspect(test).axle()==Direction.Axis.Z,"north/south axle");
        l.setBlockAndUpdate(test.getBlockPos(),original);
        for(var be:wheels)mount(be,item("create:flywheel"));
        var body=RigidBodyHandle.of(sub);
        double[] travel={Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,0};
        boolean[] events=new boolean[3];
        h.onEachTick(()->{
            int t=(int)h.getTick();
            int count=0;
            for(var wheel:wheels){
                var contact=ExternalWheels.inspect(wheel);
                h.assertTrue(contact!=null,"mount disappeared");
                if(!contact.grounded())continue;
                count++;
                travel[0]=Math.min(travel[0],contact.bottom());
                travel[1]=Math.max(travel[1],contact.bottom());
            }
            var pos=sub.logicalPose().position();
            if(t==65||t==95||t==100||t==180)
                SableHorizon.LOG.info("WHEELS t={} contacts={} y={} z={} hud={} native={} misaligned={}",t,count,pos.y(),pos.z(),
                        d.contacts(),d.nativeContacts(),d.misaligned());
            if(t==65){
                h.assertTrue(count==4 && d.gear()==4 && d.contacts()==4 && d.misaligned()==0,"did not settle on four wheels");
                h.assertTrue(d.nativeGear()==0 && d.nativeContacts()==0,"foreign wheel would receive duplicate impulses");
                travel[2]=pos.z();
                body.addLinearAndAngularVelocity(new Vector3d(0,0,1.6),new Vector3d());
            }
            if(t==95){
                events[0]=count==4 && pos.z()>travel[2]+.3;
                body.addLinearAndAngularVelocity(new Vector3d(0,4.6,0),new Vector3d());
            }
            if(t>95 && count==0 && d.contacts()==0)events[1]=true;
            if(t>130 && count==4 && d.contacts()==4)events[2]=true;
            if(t==180){
                h.assertTrue(events[0] && events[1] && events[2] && count==4 && travel[1]-travel[0]>.1,
                        "roll, unloading, landing or suspension not observed");
                l.setChunkForced(x>>4,z>>4,false);
                SableHorizon.LOG.info("WHEELS validated Offroad sizes=4 Create parts=5 installed=10 loaded=4 rolling lift landing travel={}",travel[1]-travel[0]);
                h.succeed();
            }
        });
    }
}
