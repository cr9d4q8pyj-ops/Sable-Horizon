package com.vicoleagues.sablehorizon.aero;

import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Vector3d;

/**
 * Read-only telemetry for Offroad 1.3.3. Its actor owns the suspension, drive,
 * steering and braking. Never add a Horizon strut or tyre impulse for this contact.
 */
public final class ExternalWheels {
    private static final String MOUNT="dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity";
    private static final ResourceLocation COMPONENT=ResourceLocation.fromNamespaceAndPath("offroad","tire");
    private static final double TRAVEL=.65;

    /** bottom is a signed height relative to the local bottom of the mount block. */
    public record Contact(Direction.Axis axle,double bottom,boolean grounded){}

    /** Handheld rubber tyres select a size. Other wheel-shaped Create parts remain ordinary items. */
    public static GearSize tire(ItemStack stack){
        if(stack==null || stack.isEmpty())return null;
        var key=BuiltInRegistries.ITEM.getKey(stack.getItem());
        if(!"offroad".equals(key.getNamespace()))return null;
        return switch(key.getPath()){
            case "small_tire" -> GearSize.SMALL;
            case "tire" -> GearSize.MEDIUM;
            case "large_tire","monstrous_tire" -> GearSize.LARGE;
            default -> null;
        };
    }

    // Resolve public accessors once, only after encountering a real Offroad wheel mount.
    // Neither the loader nor the standalone build needs an Offroad API dependency.
    private record Api(DataComponentType<?> tire,MethodHandle held,MethodHandle radius,MethodHandle extension){
        static final Api INSTANCE=resolve();
        private static Api resolve(){
            try{
                var type=BuiltInRegistries.DATA_COMPONENT_TYPE.get(COMPONENT);
                if(type==null)return null;
                var loader=ExternalWheels.class.getClassLoader();
                var cls=Class.forName(MOUNT,false,loader);
                var tire=Class.forName("dev.ryanhcode.offroad.content.components.TireLike",false,loader);
                var lookup=MethodHandles.publicLookup();
                return new Api(type,
                    lookup.findVirtual(cls,"getHeldItem",MethodType.methodType(ItemStack.class))
                        .asType(MethodType.methodType(ItemStack.class,BlockEntity.class)),
                    lookup.findVirtual(tire,"radius",MethodType.methodType(float.class))
                        .asType(MethodType.methodType(float.class,Object.class)),
                    lookup.findVirtual(cls,"getLerpedExtension",MethodType.methodType(double.class,float.class))
                        .asType(MethodType.methodType(double.class,BlockEntity.class,float.class)));
            }catch(ReflectiveOperationException|LinkageError|RuntimeException unavailable){return null;}
        }
    }

    /** Called from the cached layout scan. Empty, incompatible or unassembled mounts contribute nothing. */
    public static Contact inspect(BlockEntity be){
        if(be==null || !MOUNT.equals(be.getClass().getName()) || be.isRemoved()
                || !(be.getLevel() instanceof ServerLevel level))return null;
        var state=be.getBlockState();
        if(!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))return null;
        var api=Api.INSTANCE;
        if(api==null)return null;
        double radius,distance;
        try{
            var stack=(ItemStack)api.held.invokeExact(be);
            if(stack.isEmpty())return null;
            Object tyre=stack.get(api.tire);
            if(tyre==null)return null;
            radius=(float)api.radius.invokeExact(tyre);
            distance=(double)api.extension.invokeExact(be,1f);
        }catch(Throwable unavailable){
            if(unavailable instanceof Error e && !(e instanceof LinkageError))throw e;
            return null;
        }
        if(!(radius>0 && radius<=3) || !Double.isFinite(distance))return null;
        var pos=be.getBlockPos();
        var sub=NavigationAccess.subAt(level,pos);
        if(sub==null || sub.isRemoved())return null;
        var facing=state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        double reach=radius+TRAVEL;
        // On the server getLerpedExtension(1) gives the terrain cast distance.
        // Its airborne fallback (0.65) is also a plausible contact distance.
        // Confirm the collision surface in a loaded column, never trust extension alone.
        if(distance<=.05 || distance>reach)return new Contact(facing.getAxis(),.5-reach,false);
        var pose=sub.logicalPose();
        var point=pose.transformNormal(new Vector3d(0,1,0));
        if(point.y<.6)return new Contact(facing.getAxis(),.5-reach,false);
        var axle=pos.relative(facing);
        var rolling=facing.getClockWise();
        var probe=new BlockPos.MutableBlockPos();
        for(int i=0;i<3;i++){
            int step=i==2?-1:i;
            pose.transformPosition(point.set(axle.getX()+.5+step*rolling.getStepX(),
                    axle.getY()+.5-distance,axle.getZ()+.5+step*rolling.getStepZ()));
            probe.set(point.x,point.y-.105,point.z);
            var chunk=level.getChunkSource().getChunkNow(probe.getX()>>4,probe.getZ()>>4);
            if(chunk==null)continue;
            var shape=chunk.getBlockState(probe).getCollisionShape(chunk,probe);
            if(shape.isEmpty())continue;
            double top=shape.max(Direction.Axis.Y,point.z-probe.getZ(),point.x-probe.getX());
            if(Math.abs(point.y-probe.getY()-top)<=.11)
                return new Contact(facing.getAxis(),.5-distance,true);
        }
        return new Contact(facing.getAxis(),.5-reach,false);
    }
    private ExternalWheels(){}
}
