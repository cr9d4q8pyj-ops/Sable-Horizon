package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import static com.vicoleagues.sablehorizon.cockpit.ShaftThruster.*;

/**
 * The whole layout is encoded in a local tile index. No absolute NBT pointer can
 * survive a schematic copy and accidentally connect the new engine to the old one.
 * 0 = single, 1..4 = 2x2, 5..13 = 3x3, row-major in a positive-axis plane.
 */
record ThrusterGroup(BlockPos origin, Direction face, int size) {
    private static Direction u(Direction face){return face.getAxis()==Direction.Axis.X ? Direction.SOUTH:Direction.EAST;}
    private static Direction v(Direction face){return face.getAxis()==Direction.Axis.Y ? Direction.SOUTH:Direction.UP;}
    static int width(int part){return part==0 ? 1:part<=4 ? 2:3;}
    private static int start(int n){return n==1 ? 0:n==2 ? 1:5;}
    static boolean primary(int part){return part==0 || part==1 || part==9;}
    private static BlockPos shift(BlockPos pos,Direction facing,int x,int y){
        return pos.relative(u(facing),x).relative(v(facing),y);
    }
    static ThrusterGroup at(BlockPos pos,BlockState state){
        var face=state.getValue(FACING);
        int part=state.getValue(PART), n=width(part), index=part-start(n);
        return new ThrusterGroup(shift(pos,face,-(index%n),-(index/n)),face,n);
    }
    BlockPos position(int i){return shift(origin,face,i%size,i/size);}
    BlockPos anchor(){return size==3?position(4):origin;}
    Vector3d center(){
        var end=position(size*size-1);
        return new Vector3d((origin.getX()+.5+end.getX()+.5)/2,(origin.getY()+.5+end.getY()+.5)/2,
                (origin.getZ()+.5+end.getZ()+.5)/2);
    }
    // Map each tile about the middle of the square, including mirrors and vertical rotations.
    static BlockState transform(BlockState state,UnaryOperator<Direction> turn){
        var face=state.getValue(FACING);
        var next=turn.apply(face);
        int part=state.getValue(PART), n=width(part), index=part-start(n);
        int x=2*(index%n)-(n-1), y=2*(index/n)-(n-1);
        var offset=BlockPos.ZERO.relative(turn.apply(u(face)),x).relative(turn.apply(v(face)),y);
        int nx=(offset.get(u(next).getAxis())+n-1)/2, ny=(offset.get(v(next).getAxis())+n-1)/2;
        return state.setValue(FACING,next).setValue(PART,start(n)+nx+n*ny);
    }

    static Motor motor(Level level,BlockPos p){
        var be=level instanceof ServerLevel server ? NavigationAccess.entity(server,p):level.getBlockEntity(p);
        return be instanceof Motor m && !m.isRemoved() && m.getBlockState().hasProperty(PART) ? m:null;
    }
    private boolean matches(Motor m,int expected){
        return m!=null && m.getBlockState().getValue(FACING)==face && m.getBlockState().getValue(PART)==expected;
    }
    private boolean loaded(ServerLevel level){
        var container=SubLevelContainer.getContainer(level);
        for(int i=0;i<size*size;i++){
            var p=position(i);
            if(container.inBounds(p)){
                if(container.getChunkHolder(new ChunkPos(p))==null)return false;
            }else if(!level.hasChunkAt(p))return false;
        }
        return true;
    }
    // Defer damage recovery across unloaded chunk borders. Never load chunks on behalf of a motor.
    void checkAfterRemoval(ServerLevel level){
        for(int i=0;i<size*size;i++){
            if(matches(motor(level,position(i)),start(size)+i))continue;
            if(loaded(level))split(level);
            return;
        }
    }
    record Power(double total, double rpm, int running, int connected, int sign, boolean complete) {
        static final Power OFF=new Power(0,0,0,0,1,true);
        static final Power UNKNOWN=new Power(0,0,0,0,1,false);
    }
    // A square is one rotor with parallel input ports. Count theoretical speed for
    // load sharing even while stalled, so an overstressed network cannot oscillate.
    Power power(Level level,BlockPos[] positions){
        if(level==null)return Power.UNKNOWN;
        double sum=0;
        int running=0, connected=0, sign=1;
        for(int i=0;i<positions.length;i++){
            var m=motor(level,positions[i]);
            if(!matches(m,start(size)+i))return Power.UNKNOWN;
            float speed=m.getTheoreticalSpeed();
            if(speed==0 || !Float.isFinite(speed))continue;
            connected++;
            double value=m.shaftPower();
            if(value>0){
                // Inputs are mechanically rectified. Keep the first running port in
                // stable cell order as the reference for the front rotor's handedness.
                if(running++==0)sign=speed<0?-1:1;
                sum+=value;
            }
        }
        if(connected==0)return Power.OFF;
        double effective=sum/connected;
        return new Power(effective*(size==2?5:12),effective/NEWTONS_PER_RPM,running,connected,sign,true);
    }
    void shareLoad(Level level,BlockPos[] positions,int connected){
        float rate=8f*positions.length/Math.max(1,connected);
        for(int i=0;i<positions.length;i++){
            var m=motor(level,positions[i]);
            if(matches(m,start(size)+i))m.loadRate(rate);
        }
    }

    private boolean ordinarySquare(ServerLevel level){
        var sub=NavigationAccess.subAt(level,origin);
        for(int i=0;i<size*size;i++){
            var p=position(i);
            if(!matches(motor(level,p),0)||NavigationAccess.subAt(level,p)!=sub)return false;
        }
        return true;
    }
    enum Result { MERGED, SPLIT, INCOMPLETE, AMBIGUOUS, LOCKED, MIXED, UNLOADED }
    static Result toggle(Motor clicked, ServerPlayer player){
        if(!(clicked.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || clicked.isRemoved())return Result.LOCKED;
        var pos=clicked.getBlockPos();
        var sub=NavigationAccess.subAt(level,pos);
        if(player!=null){
            if(!player.getAbilities().mayBuild || player.isSpectator() || !NavigationAccess.inReach(player,level,pos))
                return Result.LOCKED;
            if(sub!=null){
                var binding=NavigationData.get(level).bindings.get(sub.getUniqueId());
                if(binding!=null && !binding.owner.equals(player.getUUID()) && !player.hasPermissions(2))
                    return Result.LOCKED;
            }
        }
        var here=at(pos,clicked.getBlockState());
        if(here.size>1)return here.change(level,player,false);
        for(int n=3;n>=2;n--){
            ThrusterGroup candidate=null;
            int count=0;
            for(int i=0;i<n*n;i++){
                var origin=shift(pos,here.face,-(i%n),-(i/n));
                var square=new ThrusterGroup(origin,here.face,n);
                if(!square.ordinarySquare(level))continue;
                if(n==3 && i==4)return square.change(level,player,true);
                count++;
                candidate=square;
            }
            if(count>1)return Result.AMBIGUOUS;
            if(candidate!=null)return candidate.change(level,player,true);
        }
        return Result.INCOMPLETE;
    }
    private Result change(ServerLevel level,ServerPlayer player,boolean merge){
        if(!loaded(level))return Result.UNLOADED;
        var sub=NavigationAccess.subAt(level,origin);
        var first=motor(level,anchor());
        if(first==null)return Result.INCOMPLETE;
        boolean enabled=EngineControlState.enabled(first);
        for(int i=0;i<size*size;i++){
            var p=position(i);
            var m=motor(level,p);
            if(!matches(m,merge?0:start(size)+i) || NavigationAccess.subAt(level,p)!=sub)return Result.INCOMPLETE;
            if(player!=null && !level.mayInteract(player,p))return Result.LOCKED;
            if(!m.availableToAirplane())return Result.LOCKED;
            if(merge && EngineControlState.enabled(m)!=enabled)return Result.MIXED;
        }
        if(sub!=null){
            var layout=NativeEngine.Layout.read(sub);
            if(layout.cockpit()!=null && NavigationAccess.entity(level,layout.cockpit()) instanceof CockpitControl c
                    && (c.piloted() || c.animationWorking()))return Result.LOCKED;
        }
        if(!merge){split(level);return Result.SPLIT;}
        for(int i=0;i<size*size;i++){
            if(!setPart(level,position(i),start(size)+i)){
                split(level);
                return Result.INCOMPLETE;
            }
        }
        NativeEngine.Layout.invalidate(sub);
        return Result.MERGED;
    }
    private static boolean setPart(ServerLevel level,BlockPos pos,int part){
        var current=level.getBlockState(pos);
        if(!current.hasProperty(PART))return false;
        boolean ok=level.setBlock(pos,current.setValue(PART,part),Block.UPDATE_CLIENTS);
        var m=motor(level,pos); if(ok && m!=null)m.resetOutput();
        return ok;
    }
    private void split(ServerLevel level){
        for(int i=0;i<size*size;i++){
            var p=position(i);
            if(matches(motor(level,p),start(size)+i))setPart(level,p,0);
        }
        NativeEngine.Layout.invalidate(NavigationAccess.subAt(level,origin));
    }
}
