package com.vicoleagues.sablehorizon.client.ponder;

import com.vicoleagues.sablehorizon.SableHorizon;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.PonderStoryBoard;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Consumer;
import static com.vicoleagues.sablehorizon.cockpit.CockpitContent.*;

public final class HorizonPonderPlugin implements PonderPlugin {
    @Override public String getModId() { return SableHorizon.ID; }
    private static PonderStoryBoard lesson(Consumer<FlightSchool> page){
        return (s,u)->{page.accept(new FlightSchool(s,u));s.markAsFinished();};
    }
    @Override public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> scenes) {
        scenes.addStoryBoard(THRUSTER_ITEM.getId(),"propulsion",lesson(FlightSchool::power));
        scenes.forComponents(CAB_ITEM.getId(),LOOK_ITEM.getId()).addStoryBoard("bridge",lesson(FlightSchool::bridge));
        scenes.forComponents(LINKER.getId(),CAB_ITEM.getId(),THRUSTER_ITEM.getId()).addStoryBoard("engine_group",EngineGroupScene::group);
        scenes.addStoryBoard(LINKER.getId(),"bridge",lesson(FlightSchool::edit));
        scenes.forComponents(PILOT_ITEM.getId(),CAB_ITEM.getId()).addStoryBoard("bridge",lesson(FlightSchool::pilot));
        scenes.forComponents(STATION_ITEM.getId(),SCHEDULE.getId()).addStoryBoard("airfield",lesson(FlightSchool::schedule))
                .addStoryBoard("airfield",lesson(FlightSchool::route));
        scenes.addStoryBoard(RADAR_ITEM.getId(),"airfield",lesson(FlightSchool::radar));
        scenes.forComponents(STATION_ITEM.getId(),RADAR_ITEM.getId()).addStoryBoard("airfield",lesson(FlightSchool::dispatch));
        scenes.forComponents(STATION_ITEM.getId(),RADAR_ITEM.getId()).addStoryBoard("interchange",lesson(FlightSchool::interchange));
        scenes.forComponents(CAB_ITEM.getId(),PILOT_ITEM.getId(),SCHEDULE.getId()).addStoryBoard("bridge",lesson(FlightSchool::limits));
        scenes.forComponents(THRUSTER_ITEM.getId(),CAB_ITEM.getId()).addStoryBoard("bridge",lesson(FlightSchool::damage));
        scenes.forComponents(CAB_ITEM.getId(),SCHEDULE.getId()).addStoryBoard("bridge",lesson(FlightSchool::tuning));
    }
}
