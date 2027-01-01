package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon_placement")
@PrefixGameTestTemplate(false)
public final class WorkshopSoundTests {
    @GameTest(template="empty",batch="workshop_audio")
    public static void blockSounds(GameTestHelper h){
        var world=h.getLevel();
        var pos=h.absolutePos(new BlockPos(1,2,1));
        var stone=SoundType.STONE;
        int total=0,clad=0;
        var voices=new HashSet<SoundType>();
        var places=new HashSet<Object>();
        for(var key:BuiltInRegistries.BLOCK.keySet()) {
            if(!key.getNamespace().equals(SableHorizon.ID))continue;
            var state=BuiltInRegistries.BLOCK.get(key).defaultBlockState();
            world.setBlock(pos,state,2);
            var type=state.getSoundType(world,pos,null);
            // Vanilla METAL uses stone recordings even though the event identifiers differ.
            var metal=SoundType.METAL;
            h.assertTrue(type.getPlaceSound()!=metal.getPlaceSound() && type.getBreakSound()!=metal.getBreakSound()
                    && type.getStepSound()!=metal.getStepSound() && type.getFallSound()!=metal.getFallSound()
                    && type.getHitSound()!=metal.getHitSound(),"metal event maps to stone on "+key);
            total++;
            voices.add(type);
            places.add(type.getPlaceSound());
            h.assertTrue(type.getVolume()>0 && type.getPitch()>0 && type.getBreakSound()!=stone.getBreakSound()
                    && type.getFallSound()!=stone.getFallSound() && type.getStepSound()!=stone.getStepSound()
                    && type.getHitSound()!=stone.getHitSound() && type.getPlaceSound()!=stone.getPlaceSound(),
                    "default stone event on "+key);
            SableHorizon.LOG.info("WORKSHOP_SOUND {} place={} break={} step={} hit={} fall={}",key.getPath(),
                    type.getPlaceSound().getLocation(),type.getBreakSound().getLocation(),type.getStepSound().getLocation(),
                    type.getHitSound().getLocation(),type.getFallSound().getLocation());
            if(state.getBlock() instanceof AirframeBlock frame && frame.copycat){
                var marker=(AirframeBlock.Marker)world.getBlockEntity(pos);
                for(var sample:new net.minecraft.world.level.block.Block[]{Blocks.SPRUCE_PLANKS,Blocks.COPPER_BLOCK}){
                    var finish=new CompoundTag();
                    finish.put("HorizonSkin",NbtUtils.writeBlockState(sample.defaultBlockState()));
                    marker.loadCustomOnly(finish,world.registryAccess());
                    h.assertTrue(state.getSoundType(world,pos,null)==sample.defaultBlockState().getSoundType(world,pos,null),
                            "cladding audio missing "+key);
                }
                marker.loadCustomOnly(new CompoundTag(),world.registryAccess());
                h.assertTrue(state.getSoundType(world,pos,null)==type,"material stuck "+key);
                clad++;
            }
            world.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
        h.assertTrue(total==15 && voices.size()==9 && places.size()>=8 && clad==4,"incomplete workshop audio");
        SableHorizon.LOG.info("WORKSHOP_SOUND_TEST {} blocks x 5 events / {} sound profiles / {} cladding swaps",total,voices.size(),clad);
        h.succeed();
    }
}
