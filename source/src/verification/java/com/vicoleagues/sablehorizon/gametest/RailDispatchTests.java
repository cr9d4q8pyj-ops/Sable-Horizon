package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.*;
import com.vicoleagues.sablehorizon.navigation.DispatchQueue.Request;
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
public final class RailDispatchTests {
    @GameTest(template="empty")
    public static void dispatchOrder(GameTestHelper h) {
        var cmp=DispatchQueue.order(3600);
        var early=new Request(false,false,0,3500,300,1);
        var second=new Request(false,false,0,3500,300,2);
        var closer=new Request(false,false,0,3500,250,3);
        var fast=new Request(false,false,3,3500,280,4);
        var longWait=new Request(false,false,0,400,410,5);
        var operator=new Request(false,true,3,3500,400,6);
        var lock=new Request(true,false,0,3500,400,7);
        var list=List.of(lock,operator,longWait,fast,closer,early,second);
        for(int i=0;i<list.size();i++)for(int j=i+1;j<list.size();j++)
            h.assertTrue(cmp.compare(list.get(i),list.get(j))<0,"order "+i+" before "+j);
        SableHorizon.LOG.info("RAIL_DISPATCH_TEST non-preemption, explicit first, aging, priority, ETA and FIFO passed");
        h.succeed();
    }

    @GameTest(template="empty")
    public static void assignment(GameTestHelper h) {
        var a=new RailPlatform(BlockPos.ZERO,Direction.NORTH,6);
        var b=a.grouping("松溪",52);
        var c=new RailPlatform(BlockPos.ZERO.east(10),Direction.NORTH,6,"松溪",60);
        h.assertTrue(RailPlatform.load(a.save()).equals(a) && RailPlatform.load(c.save()).equals(c),"platform save");
        h.assertTrue(!a.save().contains("Group") && !a.save().contains("Length"),"legacy platform");
        h.assertTrue(!DispatchQueue.compatible(a,c,52) && DispatchQueue.compatible(b,c,52)
                && !DispatchQueue.compatible(c,b,53) && !DispatchQueue.compatible(c,b.grouping("Other",52),52)
                && !DispatchQueue.compatible(c,new RailPlatform(BlockPos.ZERO,Direction.SOUTH,6,"松溪",60),52),"unsafe allocation");
        var data=new NavigationData();
        var stop=new NavigationRoute.Stop(UUID.randomUUID(),30);
        data.station(new NavigationData.Station(stop.station(),"minecraft:overworld",BlockPos.ZERO.east(4),"Pine",
                StationSettings.DEFAULT.withMode(TransportMode.RAIL).withPlatform(b)));
        var tag=RailSchedule.prepare(data,List.of(stop),new CompoundTag());
        tag.putInt("Priority",2);
        tag.putUUID("Assigned",UUID.randomUUID());
        RailSchedule.rows(tag).getCompound(0).putBoolean("AutoPlatform",true);
        var saved=RailSchedule.prepare(data,List.of(new NavigationRoute.Stop(stop.station(),90)),tag);
        h.assertTrue(saved.getInt("Priority")==2 && RailSchedule.rows(saved).getCompound(0).getBoolean("AutoPlatform")
                && !saved.contains("Assigned"),"retiming persisted authority or lost preference");
        SableHorizon.LOG.info("RAIL_DISPATCH_TEST length, group, direction, legacy marks, retiming and transient allocation passed");
        h.succeed();
    }
}
