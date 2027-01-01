package com.vicoleagues.sablehorizon.airport;

import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** An operator may walk out of reach while surveying. Only the active station menu
 * can commit the two verified world positions. Clients never send raw coordinates. */
public final class RunwaySurvey {
    private static final Map<ServerPlayer,RunwaySurvey> ACTIVE=new WeakHashMap<>();
    private final UUID station;
    private final String dimension;
    private final long expiry;
    private BlockPos start;
    private Runway draft;
    private RunwaySurvey(NavigationData.Station station,long now){
        this.station=station.id();dimension=station.dimension();expiry=now+12000;
    }
    private static void preview(ServerPlayer player,BlockPos desk,BlockPos first,Runway field,boolean saved){
        var tag=new CompoundTag();
        if(desk!=null)tag.putLong("Station",desk.asLong());
        if(first!=null)tag.putLong("First",first.asLong());
        if(field!=null)tag.put("Runway",field.save());
        tag.putBoolean("Saved",saved);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new NavigationNetwork.SurveyPreview(tag));
    }
    private static RunwaySurvey current(ServerPlayer p){
        var survey=ACTIVE.get(p);
        if(survey==null)return null;
        if(survey.expiry<p.serverLevel().getGameTime() || !survey.dimension.equals(p.level().dimension().location().toString())){
            cancel(p);
            return null;
        }
        return survey;
    }
    public static void start(ServerPlayer p,MachineInfoBlockEntity info){
        var record=info.station();
        if(record.settings().mode()!=TransportMode.AIRPLANE || !p.getAbilities().mayBuild || p.isSpectator()
                || !NavigationAccess.inReach(p,p.serverLevel(),record.pos()))throw new IllegalStateException("无法测量此站跑道");
        ModeRules.checkStation(NavigationData.get(p.serverLevel()),record.id());
        ACTIVE.put(p,new RunwaySurvey(record,p.serverLevel().getGameTime()));
        preview(p,record.pos(),null,null,false);
        p.displayClientMessage(Component.translatable("sablehorizon.airport.first"),false);
    }
    public static void cancel(ServerPlayer player){ACTIVE.remove(player);preview(player,null,null,null,false);}
    public static boolean mark(ServerPlayer p,BlockPos pos){
        var survey=current(p);
        if(survey==null || survey.draft!=null)return false;
        var l=p.serverLevel();
        var station=NavigationData.get(l).stations.get(survey.station);
        if(station==null || station.settings().mode()!=TransportMode.AIRPLANE){
            cancel(p);throw new IllegalStateException("测量已取消，请重新选择飞机站点");
        }
        var chunk=l.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(p.isSpectator() || !p.getAbilities().mayBuild || !NavigationAccess.inReach(p,l,pos)
                || NavigationAccess.subAt(l,pos)!=null || chunk==null || !l.mayInteract(p,pos)
                || !l.getWorldBorder().isWithinBounds(pos) || !station.pos().closerThan(pos,640)
                || !chunk.getBlockState(pos).isCollisionShapeFullBlock(l,pos))
            throw new IllegalArgumentException("请用时刻表右击静止、完整的跑道路面");
        if(survey.start==null){
            survey.start=pos.immutable();
            preview(p,station.pos(),survey.start,null,false);
            p.displayClientMessage(Component.translatable("sablehorizon.airport.second",pos.toShortString()),false);
        }else{
            survey.draft=new Runway(survey.start,pos);
            preview(p,station.pos(),null,survey.draft,false);
            p.displayClientMessage(Component.translatable("sablehorizon.airport.return",
                    survey.draft.designator(),survey.draft.length(),station.name()),false);
        }
        return true;
    }
    public static void describe(ServerPlayer p,NavigationData.Station station,CompoundTag tag){
        var survey=current(p);
        if(survey!=null && survey.station.equals(station.id())){
            tag.putBoolean("Surveying",true);
            if(survey.draft!=null)tag.put("Draft",survey.draft.save());
            else if(survey.start!=null)tag.putLong("Threshold",survey.start.asLong());
        }
    }
    public static void save(ServerPlayer p,MachineInfoBlockEntity info,String text){
        var station=info.station();
        var survey=current(p);
        var field=station.settings().runway();
        if(survey!=null && survey.station.equals(station.id()))field=survey.draft;
        if(field==null)throw new IllegalArgumentException("请先标记跑道入口和末端");
        var configured=Runway.parse(field.start(),field.end(),text);
        info.configureRunway(configured);
        ACTIVE.remove(p);
        preview(p,station.pos(),null,configured,true);
    }
}
