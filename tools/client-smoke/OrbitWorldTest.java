package com.vicoleagues.sablehorizon.client;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import com.vicoleagues.sablehorizon.navigation.*;
@EventBusSubscriber(modid="sablehorizon",value=Dist.CLIENT)
public class OrbitWorldTest {
    static boolean started; static int tick;
    static volatile BlockPos cab;
    static String capture;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(!started && mc.screen instanceof TitleScreen title && mc.getOverlay()==null){
            started=true;
            var config=new LevelSettings("Orbit",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("Orbit"+System.currentTimeMillis(),config,new WorldOptions(123,false,false),
                r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),title);
            return;
        }
        if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return;
        var server=mc.getSingleplayerServer();
        if(++tick==10)server.execute(()->{
            var level=server.overworld();
            var p=server.getPlayerList().getPlayers().getFirst();
            for(int x=1;x<=15;x++)for(int z=1;z<=15;z++)level.setBlockAndUpdate(new BlockPos(x,99,z),Blocks.SMOOTH_STONE.defaultBlockState());
            var center=new BlockPos(8,100,7);
            var blocks=new java.util.ArrayList<BlockPos>();
            for(int i=-2;i<=2;i++){
                var pos=center.offset(i,0,0);
                blocks.add(pos);
                level.setBlockAndUpdate(pos,i==0?CockpitContent.CAB.get().defaultBlockState().setValue(CockpitBlock.FACING,Direction.SOUTH):
                      CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH));
            }
            var sub=SubLevelAssemblyHelper.assembleBlocks(level,center,blocks,new BoundingBox3i(6,100,7,11,101,8));
            cab=NavigationService.cockpit(sub).getBlockPos();
            p.teleportTo(level,8.5,100,11.3,180f,16f);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(CockpitContent.LINKER.get()));
            p.inventoryMenu.broadcastChanges();
            SableHorizon.LOG.info("ORBIT TEST world assembled {}",cab);
        });
        if(tick%20==0)SableHorizon.LOG.info("ORBIT TEST tick={} pos={} hit={} tool={} data={}",tick,mc.player.position(),
            mc.hitResult instanceof BlockHitResult bh?bh.getBlockPos():null,mc.player.getMainHandItem(),EngineLinker.preview(mc.player.getMainHandItem()));
        if(tick==80)mc.options.keyShift.setDown(true);
        if(tick==124)mc.options.keyShift.setDown(false);
        if(tick==80||tick==102||tick==130){
            int dx=tick==80?1:tick==102?-1:0;
            mc.player.setYRot(180+(float)Math.toDegrees(Math.atan2(dx,3.8)));
            mc.player.setXRot(dx==0?16:13);
        }
        if(tick==92||tick==117||tick==165){
            KeyMapping.click(mc.options.keyUse.getKey());
            SableHorizon.LOG.info("ORBIT TEST right-click, shift={}",mc.player.isShiftKeyDown());
        }
        if(tick==111||tick==119||tick==148||tick==168||tick==180)capture="box"+tick+".png";
        if(tick==195)server.execute(()->{
            for(int x:new int[]{-2,-1,1,2})SableHorizon.LOG.info("ORBIT TEST enabled {} {}",x,EngineControlState.enabled(NavigationAccess.entity(server.overworld(),cab.offset(x,0,0))));
        });
        if(tick==205)mc.stop();
    }
    @SubscribeEvent public static void shot(RenderGuiEvent.Post e) throws java.io.IOException {
        if(capture==null)return;
        e.getGuiGraphics().flush();
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            image.writeToFile(new java.io.File(capture));
        }
        capture=null;
    }
}
