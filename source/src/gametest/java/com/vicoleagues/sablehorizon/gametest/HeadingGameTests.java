package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.navigation.HeadingGuidance;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.gametest.*;
import java.util.List;

@GameTestHolder("sablehorizon")
@PrefixGameTestTemplate(false)
public final class HeadingGameTests {
    @GameTest(template="empty",timeoutTicks=80,batch="heading")
    public static void markersFollowStructureAndDetectConflict(GameTestHelper h){
        var level=h.getLevel();var a=h.absolutePos(new BlockPos(1,3,1));var b=a.east();
        var state=CockpitContent.LOOK_HERE.get().defaultBlockState().setValue(LookHereBlock.FACING,Direction.NORTH);
        h.assertTrue(state.rotate(Rotation.CLOCKWISE_90).getValue(LookHereBlock.FACING)==Direction.EAST,"structure rotation lost marker direction");
        level.setBlockAndUpdate(a,state);level.setBlockAndUpdate(b,state);
        var sub=SubLevelAssemblyHelper.assembleBlocks(level,a,List.of(a,b),new BoundingBox3i(a.getX(),a.getY(),a.getZ(),b.getX()+1,b.getY()+1,b.getZ()+1));
        var markers=HeadingGuidance.scan(sub);
        h.assertTrue(markers.forward()==Direction.NORTH&&!markers.conflict(),"same-direction marker group rejected");
        var entity=sub.getPlot().getLoadedChunks().stream().flatMap(c->c.getChunk().getBlockEntities().values().stream()).filter(e->e instanceof LookHereBlockEntity).findFirst().orElseThrow();
        level.setBlockAndUpdate(entity.getBlockPos(),state.setValue(LookHereBlock.FACING,Direction.EAST));
        h.assertTrue(HeadingGuidance.scan(sub).conflict(),"opposed markers did not conflict");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=6600,batch="heading_flight")
    public static void markerFacesEachDestination(GameTestHelper h){
        if(!CockpitContent.flightAvailable()){h.succeed();return;}
        NavigationFlightTest.run(h,true);
    }
}
