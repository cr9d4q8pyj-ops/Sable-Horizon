package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

/** Optional assembly below an airplane station. A repeater feeds the radar's side,
 * a wall button confirms one departure, and a lever on the back selects direct wiring.
 * No timer, passenger clearance or flight reference is persisted. */
public final class BoardingGate {
    public static final int DELAY=500;
    private long last=Long.MIN_VALUE, confirmed;
    private Direction face;
    private MachineInfoBlockEntity station,source;
    private NavigationData.Binding flight;
    private boolean previous,direct,open;
    private int next;

    private static BlockState read(ServerLevel level,BlockPos pos){
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?null:chunk.getBlockState(pos);
    }
    /** A powered repeater alone can be a saved high level, locked or back-fed.
     * The optional radar assembly accepts a visible straight line from a live
     * platform. Ordinary stations without the assembly retain vanilla wiring. */
    private MachineInfoBlockEntity feed(ServerLevel level,BlockPos pos){
        var input=face.getClockWise();
        var cursor=pos.mutable();
        LevelChunk chunk=null;
        for(int d=1;d<=128;d++){
            cursor.move(input);
            int x=cursor.getX()>>4,z=cursor.getZ()>>4;
            if(chunk==null || chunk.getPos().x!=x || chunk.getPos().z!=z){
                chunk=level.getChunkSource().getChunkNow(x,z);
                if(chunk==null || !level.shouldTickBlocksAt(chunk.getPos().toLong()))return null;
            }
            var state=chunk.getBlockState(cursor);
            if(state.getBlock() instanceof RepeaterBlock){
                if(state.getValue(RepeaterBlock.FACING)!=input || !state.getValue(RepeaterBlock.POWERED)
                        || state.getValue(RepeaterBlock.LOCKED))return null;
            } else if(d==1)return null;
            else if(state.getBlock() instanceof RedStoneWireBlock){
                if(state.getValue(RedStoneWireBlock.POWER)==0)return null;
            } else return state.is(CockpitContent.STATION.get())
                    && chunk.getBlockEntity(cursor) instanceof MachineInfoBlockEntity platform
                    && platform.railSignal()?platform:null;
        }
        return null;
    }
    private boolean selector(ServerLevel level,BlockPos pos){
        var lever=read(level,pos.relative(face.getOpposite()));
        return lever!=null && lever.getBlock() instanceof LeverBlock && lever.getValue(LeverBlock.FACE)==AttachFace.WALL
                && lever.getValue(LeverBlock.FACING)==face.getOpposite() && lever.getValue(LeverBlock.POWERED);
    }
    private boolean eligible(NavigationData.Binding b){
        if(b==null || b.stopped() || b.paused || b.airline==null || b.next<0 || b.next>=b.route.stops().size())return false;
        var stop=b.route.stops().get(b.next);
        return !stop.waypoint() && stop.waitForSignal() && station.identifies(stop.station())
                && switch(b.airline.phase()){
                    case STAND -> station.flagRaised();
                    case TAXI_OUT,ENTRY,LINE_UP -> true;
                    default -> false;
                };
    }
    private void message(ServerLevel level,BlockPos pos,String key,int seconds){
        for(var player:level.players())if(player.distanceToSqr(pos.getCenter())<32*32)
            player.displayClientMessage(Component.translatable("sablehorizon.boarding."+key,seconds),true);
    }
    private void refreshLamp(ServerLevel level,BlockPos pos){
        var side=pos.relative(face.getCounterClockWise());
        if(read(level,side)!=null)level.neighborChanged(side,CockpitContent.RADAR.get(),pos);
    }
    boolean attached(ServerLevel level,BlockPos pos){
        if(!station.isRemoved() && station.transportMode()==TransportMode.AIRPLANE
                && NavigationAccess.entity(level,pos.above())==station)return true;
        open=false;
        refreshLamp(level,pos);
        return false;
    }
    void update(ServerLevel level,BlockPos pos,Direction facing,MachineInfoBlockEntity airport){
        long now=level.getGameTime();
        if(last==now)return;
        boolean fresh=last==Long.MIN_VALUE || now!=last+1 || face!=facing || station!=airport;
        if(face!=null && face!=facing && open){open=false;refreshLamp(level,pos);}
        last=now;face=facing;station=airport;
        var button=read(level,pos.relative(face));
        boolean attached=button!=null && button.getBlock() instanceof ButtonBlock
                && button.getValue(ButtonBlock.FACE)==AttachFace.WALL && button.getValue(ButtonBlock.FACING)==face;
        boolean pushed=attached && button.getValue(ButtonBlock.POWERED);
        boolean edge=pushed && !previous;
        previous=pushed;
        var current=feed(level,pos);
        boolean bypass=selector(level,pos),incoming=current!=null;
        boolean reset=fresh || direct!=bypass || !incoming || !attached || source!=current;
        source=current;
        direct=bypass;
        var data=NavigationData.get(level);
        if(flight!=null && (reset || data.bindings.get(flight.vehicle)!=flight || next!=flight.next || !eligible(flight))){
            boolean departed=flight.airline!=null && flight.airline.phase()==com.vicoleagues.sablehorizon.airport.AirlineFlight.Phase.ROLL;
            flight=null;
            if(!fresh && !departed)message(level,pos,"reset",0);
        }
        if(edge && !fresh && !direct){
            if(!incoming)message(level,pos,"no_input",0);
            else if(!reset && flight==null){
                for(var b:data.bindings.values())if(eligible(b)){
                    if(flight!=null){flight=null;break;}
                    flight=b;
                }
                if(flight!=null){next=flight.next;confirmed=now;}
                else message(level,pos,"no_plane",0);
            }
        }
        long age=now-confirmed;
        if(flight!=null && age<DELAY && age%20==0)message(level,pos,"count",(int)((DELAY-age+19)/20));
        boolean ready=incoming && (direct || flight!=null && age>=DELAY);
        if(ready==open){
            if(fresh)refreshLamp(level,pos);
            return;
        }
        open=ready;
        if(ready)message(level,pos,"ready",0);
        level.playSound(null,pos,ready?SoundEvents.COPPER_BULB_TURN_ON:SoundEvents.COPPER_BULB_TURN_OFF,
                SoundSource.BLOCKS,.55f,ready?1.2f:.83f);
        refreshLamp(level,pos);
    }
    boolean permits(ServerLevel level,BlockPos pos,UUID vehicle,Direction query){
        if(!open || level.getGameTime()<last || level.getGameTime()>last+1 || station.isRemoved()
                || station.transportMode()!=TransportMode.AIRPLANE || NavigationAccess.entity(level,pos.above())!=station
                || query!=Direction.DOWN && query!=face.getClockWise())return false;
        if(source==null || feed(level,pos)!=source || selector(level,pos)!=direct)return false;
        return direct || eligible(flight) && (vehicle==null || vehicle.equals(flight.vehicle))
                && flight.next==next && NavigationData.get(level).bindings.get(flight.vehicle)==flight;
    }
}
