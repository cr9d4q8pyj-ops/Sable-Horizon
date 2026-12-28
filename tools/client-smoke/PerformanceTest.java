package com.vicoleagues.sablehorizon.client;
import com.vicoleagues.sablehorizon.cockpit.*;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.util.*;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.minecraft.network.chat.Component;
import java.lang.management.ManagementFactory;
@EventBusSubscriber(modid="sablehorizon",value=Dist.CLIENT)
public class PerformanceTest {
    static boolean started;
    static volatile int tick;
    static int age;
    // Feed the physical side every server tick even if screenshot capture stalls the renderer.
    @SubscribeEvent public static void load(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if(tick<505||tick>=620)return;
        var level=event.getServer().overworld();
        for(int i=0;i<=1;i++){
            if(level.getBlockEntity(center.offset(i,0,0)) instanceof ShaftThruster.Motor motor)
                motor.showForce(i==0?27.8:256);
        }
    }
    static long last,gc;
    static ArrayList<Long> frames=new ArrayList<>();
    static final BlockPos center=new BlockPos(10,154,10);
    static String capture;
    static float angle;
    static long gcTime(){return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b->Math.max(0,b.getCollectionTime())).sum();}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) throws Exception{
        Minecraft mc=Minecraft.getInstance();
        if(++age>2300){SableHorizon.LOG.error("BENCH timeout {}",mc.screen);mc.stop();return;}
        if(tick>=735&&mc.screen instanceof TitleScreen){mc.stop();return;}
        if(!started&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){
            started=true;mc.createWorldOpenFlows().openWorld("Replay",mc::stop);return;
        }
        if(mc.player==null||mc.level==null||mc.getOverlay()!=null)return;
        var server=mc.getSingleplayerServer();
        if(server==null)return;
        ++tick;
        if(tick==60)server.execute(()->{
            var p=server.getPlayerList().getPlayers().getFirst();
            p.setGameMode(GameType.SPECTATOR);
            p.teleportTo(server.overworld(),8,97,48,170,21);
        });
        if(tick==100)gc=gcTime();
        if(tick==500){
            double avg=frames.stream().mapToLong(Long::longValue).average().orElseThrow()/1e6;
            Collections.sort(frames);
            var times=server.getTickTimesNanos().clone();Arrays.sort(times);
            Runtime rt=Runtime.getRuntime();
            SableHorizon.LOG.info("BENCH frames={} fps={} frameP95Ms={} frameP99Ms={} serverLast100P95Ms={} heapMiB={} gcMs={}",frames.size(),1000/avg,frames.get(frames.size()*95/100)/1e6,frames.get(frames.size()*99/100)/1e6,times[94]/1e6,(rt.totalMemory()-rt.freeMemory())>>20,gcTime()-gc);

            server.execute(()->{
                var level=server.overworld();
                var p=server.getPlayerList().getPlayers().getFirst();
                level.setDayTime(6000);
                for(int i=-4;i<=4;i++)for(int j=-2;j<=2;j++)level.setBlockAndUpdate(center.offset(i,j,-3),Blocks.DEEPSLATE_TILES.defaultBlockState());
                for(int i=-1;i<=1;i++){
                    var pos=center.offset(i,0,0);
                    level.setBlockAndUpdate(pos,CockpitContent.THRUSTER.get().defaultBlockState().setValue(ShaftThruster.FACING,Direction.SOUTH));
                    level.setBlockAndUpdate(pos.north(),AllBlocks.SHAFT.getDefaultState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,Direction.Axis.Z));
                    level.setBlockAndUpdate(pos.north(2),AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(net.minecraft.world.level.block.DirectionalBlock.FACING,Direction.SOUTH));
                    ((com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)level.getBlockEntity(pos.north(2))).generatedSpeed.setValue(i==1?256:128);
                }
                p.teleportTo(level,12.3,153.55,13.45,149,11);
            });
        }
        if(tick==582)server.execute(()->{
            var p=server.getPlayerList().getPlayers().getFirst();
            var level=server.overworld();
            level.setBlockAndUpdate(new BlockPos(13,152,10),Blocks.BARRIER.defaultBlockState());
            p.teleportTo(level,13.6,153,10.09f,90,4);
            p.setGameMode(GameType.CREATIVE);
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.item.ItemStack.EMPTY);
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.item.ItemStack.EMPTY);
        });
        if(tick==599){
            var hit=(net.minecraft.world.phys.BlockHitResult)mc.hitResult;
            if(!mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty()
                    ||!hit.getBlockPos().equals(center.east()))throw new AssertionError("bare targeting");
            var result=mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,hit);
            if(!result.consumesAction())throw new AssertionError("empty hand interaction lost");
            var stack=CockpitContent.THRUSTER_ITEM.get().getDefaultInstance();
            var info=stack.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level),
                    mc.player,net.minecraft.world.item.TooltipFlag.NORMAL).stream().map(Component::getString).toList();
            if(info.stream().noneMatch(str->str.contains("256 N")))throw new AssertionError("item description: "+info);
            SableHorizon.LOG.info("JET bare click={} item={}",result,info);
        }
        if(tick==620)server.execute(()->{
            var p=server.getPlayerList().getPlayers().getFirst();
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,com.simibubi.create.AllItems.GOGGLES.asStack());
        });
        if(tick==580||tick==608||tick==611||tick==650){
            var motor=(ShaftThruster.Motor)mc.level.getBlockEntity(center.east());
            var shaft=(KineticBlockEntity)mc.level.getBlockEntity(center.east().north());
            var axis=Direction.Axis.Z;
            float a=KineticBlockEntityRenderer.getAngleForBe(motor,motor.getBlockPos(),axis);
            float b=KineticBlockEntityRenderer.getAngleForBe(shaft,shaft.getBlockPos(),axis);
            if(Math.abs(a-b)>.0001f||motor.getSpeed()!=shaft.getSpeed()||motor.thrust()!=256||
                    (tick==611 && Math.abs(angle-a)<.001))throw new AssertionError("shaft phase "+a+" "+b);
            angle=a;
            var lines=new ArrayList<Component>();
            if(tick==650)motor.addToGoggleTooltip(lines,false);
            motor.addToTooltip(lines,false);
            var text=lines.stream().map(Component::getString).toList();
            var partial=(ShaftThruster.Motor)mc.level.getBlockEntity(center);
            SableHorizon.LOG.info("JET t={} step={} plume={} angle={} shaft={} hud={} partial={}",tick,
                    motor.step,motor.plume,a,b,text,partial.appliedThrust());
            if(text.stream().filter(str->str.contains("实际推力")).count()!=1 ||
                    motor.appliedThrust()!=(tick==650?0:256)||partial.appliedThrust()!=(tick==650?0:27.8)
                    || Math.abs(motor.step)<1 || !(tick==650?motor.plume<.05:motor.plume>.8))throw new AssertionError("jet display");
            capture="jet-"+tick+".png";
        }
        if(tick==670||tick==700) {
            int rpm=tick==670?-128:0;
            server.execute(()->((com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)
                    server.overworld().getBlockEntity(center.east().north(2))).generatedSpeed.setValue(rpm));
        }
        if(tick==690||tick==725){
            var jet=(ShaftThruster.Motor)mc.level.getBlockEntity(center.east());
            var shaft=(KineticBlockEntity)mc.level.getBlockEntity(center.east().north());
            float a=KineticBlockEntityRenderer.getAngleForBe(jet,jet.getBlockPos(),Direction.Axis.Z);
            float b=KineticBlockEntityRenderer.getAngleForBe(shaft,shaft.getBlockPos(),Direction.Axis.Z);
            if(Math.abs(a-b)>.0001f||jet.getSpeed()!=shaft.getSpeed()||jet.thrust()!=(tick==690?128:0)
                    ||jet.appliedThrust()!=0)throw new AssertionError("reverse / coast failure");
            SableHorizon.LOG.info("JET drive={} rpm={} phase={} shaft={}",tick,jet.getSpeed(),a,b);
        }
        if(tick==735){
            mc.level.disconnect();
            mc.disconnect();
            mc.setScreen(new TitleScreen());
        }
    }
    @SubscribeEvent public static void frame(RenderGuiEvent.Post e) throws Exception {
        long ns=System.nanoTime();
        if(tick>=100&&tick<500&&last!=0)frames.add(ns-last);
        last=ns;
        if(capture!=null){
            e.getGuiGraphics().flush();
            try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){image.writeToFile(new java.io.File(capture));}
            capture=null;
        }
    }
}
