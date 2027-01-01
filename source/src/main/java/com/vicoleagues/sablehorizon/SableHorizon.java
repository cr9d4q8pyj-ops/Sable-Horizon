package com.vicoleagues.sablehorizon;

import com.mojang.logging.LogUtils;
import com.vicoleagues.sablehorizon.server.HorizonCommands;
import com.vicoleagues.sablehorizon.server.RetentionManager;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import com.vicoleagues.sablehorizon.navigation.TerrainCache;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

@Mod(SableHorizon.ID)
public final class SableHorizon {
    public static final String ID = "sablehorizon";
    public static final Logger LOG = LogUtils.getLogger();
    public SableHorizon(IEventBus modBus) {
        com.vicoleagues.sablehorizon.cockpit.CockpitContent.register(modBus);
        com.vicoleagues.sablehorizon.crew.Crew.register(modBus);
        com.vicoleagues.sablehorizon.airport.AircraftSeatReturn.register();
        com.vicoleagues.sablehorizon.navigation.NavigationMenus.register(modBus);
        com.vicoleagues.sablehorizon.compat.StationDisplaySources.register(modBus);
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            com.vicoleagues.sablehorizon.compat.StationDisplaySources.attach();
            if (CompatibilityGate.simurailAvailable) {
                var rails = new com.vicoleagues.sablehorizon.compat.simurail.SimurailIntegration();
                rails.register();
                RailIntegration.hooks = rails;
            }
        }));
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH,com.vicoleagues.sablehorizon.cockpit.EngineControlHooks::rightClick);
        NeoForge.EVENT_BUS.addListener(com.vicoleagues.sablehorizon.cockpit.EngineControlHooks::tooltip);
        NeoForge.EVENT_BUS.addListener(HorizonCommands::register);
        NeoForge.EVENT_BUS.addListener(com.vicoleagues.sablehorizon.cockpit.CockpitCommands::register);
        NeoForge.EVENT_BUS.addListener(com.vicoleagues.sablehorizon.navigation.NavigationCommands::register);
        NeoForge.EVENT_BUS.addListener(TerrainCache::loaded);
        NeoForge.EVENT_BUS.addListener(TerrainCache::unloaded);
        NeoForge.EVENT_BUS.addListener(TerrainCache::dispatch);
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
                if (level instanceof com.vicoleagues.sablehorizon.server.RetainedBlockEntityTicks retained) retained.horizon$tickIfIdle();
                com.vicoleagues.sablehorizon.navigation.NavigationService.tick(level);
                RetentionManager.sample(level);
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            RetentionManager.clear(event.getLevel());TerrainCache.clear(event.getLevel());
            com.vicoleagues.sablehorizon.navigation.NavigationService.clear(event.getLevel());
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            RetentionManager.clearAll();TerrainCache.clearAll();com.vicoleagues.sablehorizon.navigation.NavigationService.clearAll();
        });
    }
}
