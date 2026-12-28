package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.PonderTooltipHandler;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.util.ArrayList;

@EventBusSubscriber(modid="sablehorizon", value=Dist.CLIENT)
public final class PonderTest {
    private static boolean started;
    private static int tick, phase, page;
    private static String capture;
    private static final java.util.List<net.createmod.ponder.foundation.PonderScene> lessons=new ArrayList<>();
    private static class SingleLesson extends PonderUI {
        SingleLesson(net.createmod.ponder.foundation.PonderScene scene){super(new ArrayList<>(java.util.List.of(scene)));}
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(!started && mc.screen instanceof TitleScreen title && mc.getOverlay()==null){
            started=true;
            var config=new LevelSettings("Ponder",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("Ponder"+System.currentTimeMillis(),config,new WorldOptions(123,false,false),
                r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),title);
            return;
        }
        if(mc.player==null || mc.level==null || mc.getOverlay()!=null)return;
        if(++tick==35){
            var seen=new java.util.HashSet<String>();
            for(var item : java.util.List.of(CockpitContent.LINKER.getId(),CockpitContent.CAB_ITEM.getId(),
                  CockpitContent.THRUSTER_ITEM.getId(),CockpitContent.LOOK_ITEM.getId(),CockpitContent.PILOT_ITEM.getId(),
                  CockpitContent.STATION_ITEM.getId(),CockpitContent.SCHEDULE.getId(),CockpitContent.RADAR_ITEM.getId())){
                var scenes=PonderIndex.getSceneAccess().compile(item);
                if(scenes.isEmpty())throw new AssertionError(item);
                var tip=new ArrayList<Component>();
                PonderTooltipHandler.addToTooltip(tip,new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(item)));
                if(tip.isEmpty())throw new AssertionError("no tooltip");
                SableHorizon.LOG.info("LESSON item={} hint={}",item,tip.stream().map(Component::getString).toList());
                for(var scene:scenes){
                    var key=scene.getId().getPath();
                    if(!seen.add(key))continue;
                    if(scene.getKeyframeCount()<4||!scene.getTitle().equals(net.minecraft.client.resources.language.I18n.get("sablehorizon.ponder."+key+".header")))throw new AssertionError("lesson "+key);
                    lessons.add(scene);
                    SableHorizon.LOG.info("LESSON id={} title={} duration={}",key,scene.getTitle(),scene.getTotalTime());
                }
            }
            if(seen.size()!=11)throw new AssertionError(seen);
        }
        if(tick>1000){mc.stop();return;}
        if(tick<40||capture!=null)return;
        if(page==lessons.size()){SableHorizon.LOG.info("LESSON passed");mc.stop();return;}
        var lesson=lessons.get(page);
        int duration=lesson.getTotalTime();
        if(phase==0){
            var ui=new SingleLesson(lesson);
            mc.setScreen(ui);
            ui.setComfyReadingEnabled(false);
        }
        if(mc.screen instanceof PonderUI ui){
            if(phase==8)ui.seekToTime(duration/2);
            if(phase==14){
                var name=lesson.getId().getPath();
                var world=lesson.getWorld();
                var pos=switch(name){
                    case "engine_group" -> new BlockPos(3,1,3);
                    case "schedule","route","radar","dispatch" -> new BlockPos(1,1,4);
                    default -> new BlockPos(4,2,4);
                };
                if(world.getBlockState(pos).isAir())throw new AssertionError("missing model "+name);
                capture=name;
            }
            if(phase==16)ui.seekToTime(duration-30);
            if(phase==20)ui.seekToTime(65);
            if(phase==24){
                if(ui.getActiveScene().getCurrentTime()>90)throw new AssertionError("rewind");
                page++;phase=0;return;
            }
            phase++;
        }
    }

    @SubscribeEvent public static void shot(ScreenEvent.Render.Post e) throws java.io.IOException {
        if(capture==null || !(e.getScreen() instanceof PonderUI))return;
        e.getGuiGraphics().flush();
        try(var img=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            img.writeToFile(new java.io.File("scene-"+capture+".png"));
        }
        capture=null;
    }
}
