package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.SableHorizon;
import net.minecraft.nbt.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;

@GameTestHolder("sablehorizon_restart")
@PrefixGameTestTemplate(false)
public class UpgradeTest {
    @GameTest(template="empty",timeoutTicks=200)
    public static void upgrade(GameTestHelper h) throws Exception {
        var level=h.getLevel();
        var old=NbtIo.readCompressed(Path.of("before.dat"),NbtAccounter.unlimitedHeap()).getCompound("data");
        var stations=old.getList("Stations",Tag.TAG_COMPOUND);
        var bindings=old.getList("Bindings",Tag.TAG_COMPOUND);
        var live=NavigationData.get(level);
        if(stations.isEmpty())throw new AssertionError("empty fixture");
        for(int i=0;i<stations.size();i++){
            var entry=stations.getCompound(i);
            var station=live.stations.get(entry.getUUID("Id"));
            if(station==null||station.pos().asLong()!=entry.getLong("Pos")||!station.name().equals(entry.getString("Name")))
                throw new AssertionError("station lost "+i);
        }
        for(int i=0;i<bindings.size();i++){
            var entry=bindings.getCompound(i);
            var b=live.bindings.get(entry.getUUID("Vehicle"));
            if(b==null||!b.owner.equals(entry.getUUID("Owner"))||!b.schedule.equals(entry.getUUID("Schedule")))
                throw new AssertionError("binding lost "+i);
        }
        var fixture=live.bindings.get(new java.util.UUID(77,1));
        if(bindings.isEmpty()||fixture==null||!fixture.paused||fixture.next!=1||fixture.route.stops().size()!=3||fixture.route.cruiseHeight()!=171)
            throw new AssertionError("lost legacy schedule");
        live.setDirty();
        SableHorizon.LOG.info("UPGRADE passed stations={} bindings={}",stations.size(),bindings.size());
        h.succeed();
    }
}
