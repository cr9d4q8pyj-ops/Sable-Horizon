package com.vicoleagues.sablehorizon.airport;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

/** Sable restores a player's place on the moving body. Create's seat entity
 * may no longer exist. Recover only the physical seat the passenger left. */
public final class AircraftSeatReturn {
    private record Seat(ResourceKey<Level> dimension, UUID aircraft, UUID schedule, BlockPos pos, Block block, int left) {}
    private record Arrival(ServerPlayer player, Seat seat, int joined) {}
    private final Map<UUID,Seat> departed=new HashMap<>();
    private final Map<UUID,Arrival> arriving=new HashMap<>();
    private static final int MAX_ABSENCE=600, SYNC_WINDOW=20;

    public static void register(){
        var service=new AircraftSeatReturn();
        var bus=NeoForge.EVENT_BUS;
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
            if(e.getEntity() instanceof ServerPlayer p)service.leave(p,p.serverLevel().getServer().getTickCount());
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e)->{
            if(e.getEntity() instanceof ServerPlayer p)service.join(p,p.serverLevel().getServer().getTickCount());
        });
        bus.addListener((ServerTickEvent.Post e)->service.tick(e.getServer().getTickCount()));
        bus.addListener((ServerStoppedEvent e)->{
            service.departed.clear();
            service.arriving.clear();
        });
    }

    public void leave(ServerPlayer player,int now){
        var id=player.getUUID();
        arriving.remove(id);
        departed.remove(id);
        if(!(player.getVehicle() instanceof SeatEntity seat) || !player.isAlive() || player.isSpectator())return;
        var level=player.serverLevel();
        var pos=seat.blockPosition().immutable();
        var sub=NavigationAccess.subAt(level,pos);
        if(sub==null || sub.isRemoved() || !(level.getBlockState(pos).getBlock() instanceof SeatBlock block))return;
        var b=NavigationData.get(level).bindings.get(sub.getUniqueId());
        if(b==null || b.airline==null || b.stopped())return;
        departed.put(id,new Seat(level.dimension(),sub.getUniqueId(),b.schedule,pos,block,now));
    }

    public void join(ServerPlayer player,int now){
        var seat=departed.remove(player.getUUID());
        if(seat==null || now-seat.left>MAX_ABSENCE)return;
        var plane=available(player,seat);
        if(plane==null)return;
        // Sable can restore the body reference before its first floor contact.
        if(Sable.HELPER.getTrackingSubLevel(player)!=plane
                && !AircraftOccupants.aboard(player.serverLevel(),plane,player))return;
        arriving.put(player.getUUID(),new Arrival(player,seat,now));
    }

    private static ServerSubLevel available(ServerPlayer player,Seat seat){
        if(!player.isAlive() || player.isRemoved() || player.isPassenger() || player.isSpectator()
                || player.isSleeping() || player.isShiftKeyDown() || player.getAbilities().flying)return null;
        var level=player.serverLevel();
        if(level.dimension()!=seat.dimension)return null;
        var sub=NavigationAccess.subAt(level,seat.pos);
        if(sub==null || sub.isRemoved() || !seat.aircraft.equals(sub.getUniqueId()))return null;
        var tracked=Sable.HELPER.getTrackingSubLevel(player);
        if(tracked!=null && tracked!=sub)return null;
        var b=NavigationData.get(level).bindings.get(seat.aircraft);
        return b!=null && b.airline!=null && !b.stopped() && seat.schedule.equals(b.schedule)
                && level.getBlockState(seat.pos).is(seat.block) && !SeatBlock.isSeatOccupied(level,seat.pos)
                ? sub : null;
    }

    public void tick(int now){
        if(!departed.isEmpty() && now%20==0)departed.values().removeIf(s->now-s.left>MAX_ABSENCE);
        if(arriving.isEmpty())return;
        var it=arriving.values().iterator();
        while(it.hasNext()){
            var arrival=it.next();
            var p=arrival.player;
            var seat=arrival.seat;
            int age=now-arrival.joined;
            var sub=available(p,seat);
            if(age>SYNC_WINDOW || sub==null){
                it.remove();
                continue;
            }
            // During a real reconnect the passenger and the moving body can
            // disagree for several ticks. No position is written by this code.
            if(age<4)continue;
            var level=p.serverLevel();
            var feet=sub.logicalPose().transformPosition(new Vector3d(seat.pos.getX()+.5,seat.pos.getY()+.375,seat.pos.getZ()+.5));
            // Same underfoot radius as the controller. Never chase the aircraft,
            // take anyone else's seat or open the pilot menu on reconnect.
            if(!(p.distanceToSqr(feet.x,feet.y,feet.z)<.36) || !AircraftOccupants.aboard(level,sub,p))continue;
            it.remove();
            SeatBlock.sitDown(level,seat.pos,p);
        }
    }
}
