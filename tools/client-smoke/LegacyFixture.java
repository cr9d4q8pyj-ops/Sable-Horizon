package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

@GameTestHolder("sablehorizon_restart")
@PrefixGameTestTemplate(false)
public class LegacyFixture {
    @GameTest(template="empty",timeoutTicks=200)
    public static void prepare(GameTestHelper h) {
        var data=NavigationData.get(h.getLevel());
        var stops=data.stations.keySet().stream().limit(3).map(s->new NavigationRoute.Stop(s,45)).toList();
        var vehicle=new UUID(77,1);
        var b=new NavigationData.Binding(vehicle,new UUID(77,2),new UUID(77,3),"minecraft:overworld",new NavigationRoute(stops,171));
        b.paused=true;
        b.next=1;
        data.bindings.put(vehicle,b);
        data.setDirty();
        h.succeed();
    }
}
