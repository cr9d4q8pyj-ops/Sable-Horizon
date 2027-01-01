package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.RailControl;
import com.vicoleagues.sablehorizon.compat.simurail.RailBraking;
import com.vicoleagues.sablehorizon.navigation.*;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon_rail")
@PrefixGameTestTemplate(false)
public final class RailScheduleTests {
    private static NavigationRoute.Stop stop(NavigationData data, int z) {
        var id=UUID.randomUUID();
        var rail=new BlockPos(0,64,z);
        var settings=StationSettings.DEFAULT.withMode(TransportMode.RAIL).withPlatform(new RailPlatform(rail,Direction.NORTH,5));
        data.station(new NavigationData.Station(id,"minecraft:overworld",rail.east(3),"Pine",settings));
        return new NavigationRoute.Stop(id,40);
    }
    @GameTest(template="empty")
    public static void repeatAndReturn(GameTestHelper h) {
        var data=new NavigationData();
        var a=stop(data,0);var b=stop(data,80);var c=stop(data,120);var d=stop(data,240);
        var stops=List.of(a,b,a,c);
        var route=new NavigationRoute(stops);
        h.assertTrue(RailSchedule.valid(data,"minecraft:overworld",route),"repeat");
        h.assertTrue(!RailSchedule.valid(data,"minecraft:the_end",route),"dimension");
        h.assertTrue(!RailSchedule.valid(data,"minecraft:overworld",new NavigationRoute(List.of(a,b,a))),"zero length return");
        var plan=RailSchedule.prepare(data,stops,new CompoundTag());
        var rows=RailSchedule.rows(plan);
        for(int i=0;i<4;i++){
            var tape=new CompoundTag();tape.putInt("id",i);
            rows.getCompound(i).put("Tape",tape);
            rows.getCompound(i).put("Taught",tape.copy());
            rows.getCompound(i).putBoolean("Mapped",true);
            rows.getCompound(i).putInt("LegSpeed",72+i);
        }
        var dwell=RailSchedule.prepare(data,List.of(a,b.withWait(20),a,c),plan);
        for(int i=0;i<4;i++)
            h.assertTrue(RailSchedule.rows(dwell).getCompound(i).getCompound("Tape").getInt("id")==i,"changed recording");
        var edit=RailSchedule.prepare(data,List.of(a,b,a,d),plan);
        for(int i=0;i<4;i++)
            h.assertTrue(RailSchedule.rows(edit).getCompound(i).contains("Tape")==(i==1||i==2),"leg invalidation "+i);
        for(int i=0;i<4;i++) {
            var prior=RailSchedule.rows(dwell).getCompound(i);
            var now=RailSchedule.rows(edit).getCompound(i);
            boolean same=i==1||i==2;
            h.assertTrue(prior.getInt("LegSpeed")==72+i && prior.getBoolean("Mapped")
                    && prior.getCompound("Taught").getInt("id")==i,"retime lost limit or backup");
            h.assertTrue(now.getInt("LegSpeed")==(same?72+i:0) && now.getBoolean("Mapped")==same
                    && now.contains("Taught")==same,"leg controls migrated to different endpoints");
        }
        var saved=new CompoundTag();var rail=new CompoundTag();
        plan.putInt("Next",2);plan.putInt("Passed",1);
        rail.put("Service",plan);saved.put("HorizonRail",rail);
        var cab=new RailControl();cab.load(saved);
        var copy=new CompoundTag();cab.save(copy);
        h.assertTrue(copy.equals(saved),"lost route, target or cursor");
        data.removeStation(a.station());
        h.assertTrue(!RailSchedule.valid(data,"minecraft:overworld",route),"deleted platform");
        SableHorizon.LOG.info("RAIL_SERVICE_TEST last-to-first tape, repeated UUID, retime, editing, save and deletion passed");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void profileAndCurvePhysics(GameTestHelper h) {
        var entry=new CompoundTag();
        h.assertTrue(RailProfile.read(entry).equals(RailProfile.LEGACY),"old save changed");
        for(int n:new int[]{10,58,147,240,241,255,256,640,RailProfile.MAX,RailProfile.UNLIMITED})for(int up=0;up<4;up++)for(int down=0;down<4;down++)
            for(int mode=0;mode<3;mode++)for(int margin:new int[]{50,75,95}){
                var p=new RailProfile(n,up,down,mode,margin);
                h.assertTrue(RailProfile.unpack(p.pack()).equals(p) && RailProfile.read(p.save()).equals(p),"packing lost data");
                h.assertTrue(p.protect(true) && p.protect(false)==(mode==0),"auto protection");
                h.assertTrue(RailBraking.rpm(1000,0,40,p)<=n*.45,"exceeded cruise");
                entry.putInt("LegSpeed",85);
                h.assertTrue(p.legSpeed(entry)==Math.min(n,85)/10.,"segment must only reduce");
            }
        int profile=RailProfile.LEGACY.pack();
        for(int bits:new int[]{-1,0,profile|1<<27,profile|3<<12,profile-49,profile|48<<21,
                profile-(26<<14),profile+(21<<14)}) {
            try{RailProfile.unpack(bits);h.fail("invalid profile "+bits);}
            catch(IllegalStateException expected){h.assertTrue(expected.getMessage().endsWith("input"),"unexpected error");}
        }
        h.assertTrue(RailBraking.critical(1.25,.0125)==10 && RailBraking.critical(1.25,-.0125)==10
                && Double.isInfinite(RailBraking.critical(30,0)) && RailBraking.critical(Double.NaN,.1)==0,"native curvature");
        h.assertTrue(RailBraking.reserve(24)>270 && RailBraking.reserve(24)>RailBraking.reserve(15),"late warning");
        var soft=new RailProfile(240,1,1,0,75);
        var hard=new RailProfile(240,3,3,2,95);
        h.assertTrue(RailBraking.rpm(30,0,24,soft)<RailBraking.rpm(30,0,24,hard)
                && RailBraking.rpm(800,0,24,hard)==108 && RailBraking.rpm(22,20,24,hard)==0,"brake styles");
        var free=new RailProfile(RailProfile.UNLIMITED,0,0,RailProfile.EXPERT,95);
        h.assertTrue(profile==(58|1<<12|75<<14) && (profile|1<<21)==new RailProfile(314,0,0,1,75).pack(),"legacy bits");
        h.assertTrue(RailBraking.rpm(4000,0,64,free)==256 && RailBraking.rpm(4000,0,64,free,.5)==144
                && RailBraking.rpm(4000,0,64,free,0)==0 && RailBraking.rpm(100,50,64,free)==0,"max traction");
        h.assertTrue(RailBraking.rpm(4000,0,8,free)==36 && RailBraking.reserve(64)>1900,"unsafe MAX");
        for(double v:new double[]{10,28,56.7,64,96}){
            double room=v*v/(2*1.85)+50;
            h.assertTrue(RailBraking.bufferDistance(v,true)<room && RailBraking.bufferDistance(v,true)>v*v/4
                    && RailBraking.bufferDistance(v,false)>RailBraking.reserve(v),"unsafe or premature terminal cutout "+v);
        }
        SableHorizon.LOG.info("RAIL_SPEED_TEST 1440 profiles, invalid values, leg caps, native limits, high speed reserve and braking passed");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void approachCurve(GameTestHelper h) {
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-1}){
            h.assertTrue(RailBraking.rpm(invalid,0,4)==0 && RailBraking.rpm(50,invalid,4)==0
                && RailBraking.rpm(50,0,invalid)==0,"invalid data accelerated");
        }
        int last=0;
        for(int i=0;i<400;i++) {
            double distance=i*.05;
            int rpm=RailBraking.rpm(distance,0,8);
            h.assertTrue(rpm>=last && rpm<=26,"non-monotone throttle cap");
            last=rpm;
        }
        h.assertTrue(RailBraking.rpm(.22,0,4)==0 && RailBraking.rpm(.23,0,4)>0,"creep boundary");
        h.assertTrue(RailBraking.rpm(6,5.76,8)==0 && RailBraking.rpm(40,4,1)==0,"overspeed");
        h.assertTrue(RailBraking.lead(6)>RailBraking.lead(3) && RailBraking.lead(3)>RailBraking.lead(0),"brake distance");
        SableHorizon.LOG.info("RAIL_SERVICE_TEST finite guards, creep, braking envelope and platform limit passed");
        h.succeed();
    }
}
