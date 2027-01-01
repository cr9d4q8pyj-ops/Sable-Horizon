package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.Trainer;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import com.vicoleagues.sablehorizon.control.PilotInput;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;

@GameTestHolder("sablehorizon_reverse")
@PrefixGameTestTemplate(false)
public final class ReverseTests {
    @GameTest(template="empty",timeoutTicks=150)
    public static void groundReverse(GameTestHelper h){
        var l=h.getLevel();
        final int r=PilotInput.REVERSE;
        PilotInput.validatePlaneMask(r|255);
        try { PilotInput.validateMask(r); h.fail("plane bit accepted on airship"); }
        catch(IllegalArgumentException expected){}
        try { PilotInput.validatePlaneMask(512); h.fail("invalid plane bit"); }
        catch(IllegalArgumentException expected){}
        var o=new BlockPos(12168,174,12736);
        var chunks=new HashSet<ChunkPos>();
        for(var p:BlockPos.betweenClosed(o.offset(-13,-3,-19),o.offset(13,-3,13))){
            var c=new ChunkPos(p);
            if(chunks.add(c)){l.setChunkForced(c.x,c.z,true);l.getChunk(c.x,c.z);}
            l.setBlock(p,Blocks.GRAY_CONCRETE.defaultBlockState(),2);
        }
        var sub=Trainer.assemble(l,o,Direction.NORTH,null);
        var cab=(CockpitControl)NavigationService.cockpit(sub);
        var drive=cab.airplane();
        var d=drive.dynamics();
        var pilot=UUID.randomUUID();
        h.runAtTickTime(20,()->cab.pilot(pilot,r,Direction.NORTH));
        h.runAtTickTime(24,()->{
            h.assertTrue(d.nativeContacts()==3 && drive.reversing() && drive.left()+drive.right()==0
                    && "NO_ENABLED_ENGINES".equals(drive.telemetry().state()) && d.speed()<.05,"one-way jet reversed");
            // Change the declared nose to exercise a real aft-directed jet. No velocity or engine data injected.
            cab.pilot(pilot,r,Direction.SOUTH);
        });
        for(int i=28;i<90;i+=4)h.runAtTickTime(i,()->{
            h.assertTrue(d.nativeContacts()>=2 && drive.reversing() && d.forwardSpeed()<0 && d.forwardSpeed()>-2.53
                    && drive.director().damage()==0,"reverse envelope "+d.forwardSpeed());
            cab.pilot(pilot,r,Direction.SOUTH);
        });
        h.runAtTickTime(90,()->{
            SableHorizon.LOG.info("REVERSE signed speed={} contacts={} power={}",d.forwardSpeed(),d.nativeContacts(),drive.power());
            h.assertTrue(d.forwardSpeed()<-2.35,"insufficient sustained reverse "+d.forwardSpeed());
            cab.pilot(pilot,0,Direction.SOUTH);
        });
        h.runAtTickTime(92,()->{
            h.assertTrue(!drive.reversing() && !drive.powered() && d.forwardSpeed()<-2,"release did not coast");
            cab.pilot(pilot,r|2,Direction.SOUTH);
        });
        h.runAtTickTime(98,()->{
            h.assertTrue(!drive.reversing() && !drive.powered() && d.braking() && d.speed()<1,"brakes did not override R");
            cab.pilot(pilot,r,Direction.SOUTH);
        });
        h.runAtTickTime(112,()->{
            h.assertTrue(!drive.piloted() && !drive.reversing() && !drive.powered(),"stale reverse lease");
            var handle=RigidBodyHandle.of(sub);
            handle.addLinearAndAngularVelocity(new Vector3d(0,0,4),new Vector3d());
            cab.pilot(pilot,r,Direction.SOUTH);
        });
        h.runAtTickTime(115,()->{
            h.assertTrue(!drive.reversing() && !drive.powered() && d.forwardSpeed()>1,"reverse while rolling forward");
            cab.stopCockpit();
            for(var c:chunks)l.setChunkForced(c.x,c.z,false);
            h.succeed();
        });
    }
}
