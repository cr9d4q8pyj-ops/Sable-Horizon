package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.equipment.goggles.GogglesItem;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.Runway;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.control.PilotMenu;
import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.lang.ref.WeakReference;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import static com.vicoleagues.sablehorizon.client.RunwayMarkings.*;

/** Only the local player's last survey or station edit. No block queries or
 * entity scans, and never used as evidence that a surface is safe to use. */
@EventBusSubscriber(modid=SableHorizon.ID,value=Dist.CLIENT)
public final class RunwayOverlay {
    private static RunwayOverlay current;
    private final WeakReference<ClientLevel> level;
    private final BlockPos station,first;
    private final Runway field;
    private final RunwayMarkings markings;
    private final Component title,litTitle;
    private final boolean saved;
    private long until,lastCheck=Long.MIN_VALUE;
    private boolean goggles,visible,lit;
    private CompoundTag report;
    private BlockPos issue,cursor;
    private int issueColor,tint;
    private String details="";

    private RunwayOverlay(ClientLevel world,BlockPos station,BlockPos first,Runway field,boolean saved){
        level=new WeakReference<>(world);
        this.station=station;
        this.first=first;
        this.field=field;
        this.saved=saved;
        if(field==null){
            markings=null;
            title=Component.translatable("sablehorizon.airport."+(first==null?"select":"continue"));
            until=world.getGameTime()+12000;
            target(null);
        }else{
            markings=new RunwayMarkings(field);
            String id=field.designator();
            if(field.layout()==Runway.RECIPROCAL)id+="/"+field.alternate().designator();
            title=Component.translatable("sablehorizon.airport."+(saved?"preview":"preview_draft"),id);
            until=world.getGameTime()+3600;
            tint=saved?PAD:A;
            details=field.length()+" × "+field.width()+"   ·   A  "+field.pad().toShortString();
            if(field.layout()!=Runway.SINGLE)details+="   B  "+field.alternate().pad().toShortString();
        }
        litTitle=title.copy().withStyle(net.minecraft.ChatFormatting.BOLD);
    }

    /** Client thread callback for accepted marks, saves and cancellation. */
    public static void survey(BlockPos station,BlockPos first,Runway field,boolean saved){
        var world=Minecraft.getInstance().level;
        if(world==null || station==null){
            current=null;
            return;
        }
        var next=new RunwayOverlay(world,station,first,field,saved);
        if(first!=null && current!=null && world==current.level.get() && station.equals(current.station)
                && current.field==null && current.first==null)next.until=current.until;
        current=next;
    }

    private static boolean preview(ClientLevel world,NavigationScreen screen){
        var menu=screen.getMenu();
        if(menu.kind!=NavigationMenu.STATION)return false;
        var tag=menu.display;
        boolean same=current!=null && current.station.equals(menu.pos);
        if(!TransportMode.AIRPLANE.id.equals(tag.getString(TransportMode.KEY))){
            if(same)current=null;
            return false;
        }
        var field=screen.previewRunway();
        if(field==null){
            if(tag.getBoolean("Surveying") && !tag.contains("Draft")){
                var first=tag.contains("Threshold")?BlockPos.of(tag.getLong("Threshold")):null;
                if(!same || current.field!=null || !Objects.equals(first,current.first))
                    survey(menu.pos,first,null,false);
            }else if(same && !tag.contains("Runway") && !tag.contains("Draft"))current=null;
            return false;
        }
        if(!same || !field.equals(current.field) || tag!=current.report){
            boolean saved=!tag.getBoolean("Surveying") && tag.contains("Runway")
                    && field.equals(Runway.load(tag.getCompound("Runway")));
            if(!same || !field.equals(current.field) || current.saved!=saved)
                survey(menu.pos,null,field,saved);
            current.report=tag;
            current.issue=saved && tag.contains("RunwayIssue")?BlockPos.of(tag.getLong("RunwayIssue")):null;
            current.issueColor=tag.getString("Pavement").equals("BLOCKED")?WARNING:A;
        }
        current.until=world.getGameTime()+3600;
        return true;
    }

    private boolean equipped(Minecraft mc){
        lit=false;
        if(mc.screen!=null || mc.player.isPassenger() || mc.player.containerMenu instanceof PilotMenu)return false;
        if(mc.player.getMainHandItem().is(CockpitContent.SCHEDULE.get())
                || mc.player.getOffhandItem().is(CockpitContent.SCHEDULE.get())){
            lit=true;
            return true;
        }
        if(field==null)return false;
        long now=mc.level.getGameTime();
        if(now!=lastCheck){
            goggles=GogglesItem.isWearingGoggles(mc.player);
            lastCheck=now;
        }
        return goggles;
    }

    private void target(BlockPos pos){
        cursor=pos;
        tint=B;
        details=pos==null?"":pos.toShortString();
        if(first==null)return;
        if(pos==null){
            details=first.toShortString()+"   ·   224–512";
            return;
        }
        int dx=pos.getX()-first.getX(),dy=pos.getY()-first.getY(),dz=pos.getZ()-first.getZ();
        int length=Math.max(Math.abs(dx),Math.abs(dz));
        boolean aligned=(dx==0 || dz==0) && dy==0;
        tint=aligned && length>=224 && length<=512 && station.closerThan(pos,640)?PAD:WARNING;
        details=(aligned?Integer.toString(length):"ΔX "+dx+"   ΔY "+dy+"   ΔZ "+dz)+"   /   224–512";
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)return;
        var mc=Minecraft.getInstance();
        if(current!=null){
            current.visible=false;
            if(mc.level==null || mc.level!=current.level.get() || mc.level.getGameTime()>current.until)current=null;
        }
        if(mc.level==null || mc.player==null || mc.options.hideGui)return;
        boolean menu=mc.screen instanceof NavigationScreen screen && preview(mc.level,screen);
        if(current==null || !menu && !current.equipped(mc))return;
        var view=current;
        view.visible=true;
        var matrices=event.getPoseStack();
        var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();
        boolean lit=!menu && view.lit;
        var type=lit?RunwayLights.lines():RenderType.lines();
        var lines=buffers.getBuffer(type);
        if(view.markings!=null){
            view.markings.render(matrices,lines,camera,event.getFrustum(),lit);
            // The last probe is a temporary locator. It is not a live warning after menu close.
            if(view.issue!=null && view.until-mc.level.getGameTime()>=3000)
                pin(matrices,lines,camera,view.issue,view.issueColor,12);
        }else{
            var pos=mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
                    ?hit.getBlockPos():null;
            if(!Objects.equals(pos,view.cursor))view.target(pos);
            if(view.first!=null)view.axes(matrices,lines,camera);
            if(pos!=null)pin(matrices,lines,camera,pos,view.tint,2);
        }
        if(!menu)pin(matrices,lines,camera,view.station,A,5);
        buffers.endBatch(type);
    }

    private void axes(PoseStack poses,VertexConsumer lines,Vec3 camera){
        pin(poses,lines,camera,first,WHITE,5);
        poses.pushPose();
        poses.translate(first.getX()+.5-camera.x,first.getY()+1.095-camera.y,first.getZ()+.5-camera.z);
        var pose=poses.last();
        for(int k=0;k<4;k++){
            int dx=k==0?1:k==1?-1:0,dz=k==2?1:k==3?-1:0;
            for(int i=0;i<224;i+=16){
                lines.addVertex(pose,dx*i,0,dz*i).setColor(B).setNormal(pose,dx,0,dz);
                lines.addVertex(pose,dx*(i+8),0,dz*(i+8)).setColor(B).setNormal(pose,dx,0,dz);
            }
            lines.addVertex(pose,dx*224,0,dz*224).setColor(PAD).setNormal(pose,dx,0,dz);
            lines.addVertex(pose,dx*512,0,dz*512).setColor(PAD).setNormal(pose,dx,0,dz);
            for(int i=224;i<=512;i+=32){
                lines.addVertex(pose,dx*i-dz,0,dz*i+dx).setColor(PAD).setNormal(pose,dz,0,-dx);
                lines.addVertex(pose,dx*i+dz,0,dz*i-dx).setColor(PAD).setNormal(pose,dz,0,-dx);
            }
        }
        poses.popPose();
    }

    private static final AABB BOX=new AABB(-.055,-.055,-.055,1.055,1.055,1.055);
    private static void pin(PoseStack poses,VertexConsumer lines,Vec3 camera,BlockPos pos,int color,int height){
        poses.pushPose();
        poses.translate(pos.getX()-camera.x,pos.getY()-camera.y,pos.getZ()-camera.z);
        LevelRenderer.renderLineBox(poses,lines,BOX,(color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,1);
        var pose=poses.last();
        lines.addVertex(pose,.5f,1,.5f).setColor(color).setNormal(pose,0,1,0);
        lines.addVertex(pose,.5f,height,.5f).setColor(color).setNormal(pose,0,1,0);
        poses.popPose();
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event){
        var view=current;
        if(view==null || !view.visible)return;
        var mc=Minecraft.getInstance();
        if(mc.screen!=null || mc.options.hideGui || mc.level!=view.level.get())return;
        var gui=event.getGuiGraphics();
        int cx=gui.guiWidth()/2;
        var title=view.lit?view.litTitle:view.title;
        int half=Math.min(cx-4,Math.max(mc.font.width(title),mc.font.width(view.details))/2+7);
        gui.fill(cx-half,6,cx+half,32,0xc009161c);
        gui.fill(cx-half,6,cx+half,7,view.tint);
        gui.drawCenteredString(mc.font,title,cx,10,WHITE);
        gui.drawCenteredString(mc.font,mc.font.plainSubstrByWidth(view.details,2*half-6),cx,21,view.tint);
    }
}
