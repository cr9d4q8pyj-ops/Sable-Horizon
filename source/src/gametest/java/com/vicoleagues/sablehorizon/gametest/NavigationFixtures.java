package com.vicoleagues.sablehorizon.gametest;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute;
import com.vicoleagues.sablehorizon.navigation.NavigationService;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

/** Old physics fixtures now obtain real station-backed route eligibility, never a bypass flag. */
final class NavigationFixtures {
    static int bind(GameTestHelper helper,ServerSubLevel sub) {
        var level=helper.getLevel();var ids=new java.util.ArrayList<UUID>();
        for(int z=0;z<2;z++) {
            BlockPos pos=helper.absolutePos(new BlockPos(0,1,z));
            level.setBlockAndUpdate(pos,CockpitContent.STATION.get().defaultBlockState());
            ids.add(((MachineInfoBlockEntity)level.getBlockEntity(pos)).station().id());
        }
        int cruiseY=Math.max(128,helper.absolutePos(new BlockPos(0,1,0)).getY()+20);
        var route=new NavigationRoute(List.of(new NavigationRoute.Stop(ids.get(0),100),new NavigationRoute.Stop(ids.get(1),100)),cruiseY);
        NavigationService.bind(level,sub,new UUID(0,0),UUID.randomUUID(),route);
        NavigationService.pause(level,sub.getUniqueId(),true);
        return RetentionManager.entries(level).stream().filter(entry->entry.id.equals(sub.getUniqueId())).findFirst().orElseThrow().group.size();
    }
}
