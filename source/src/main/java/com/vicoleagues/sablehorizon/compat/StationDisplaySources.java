package com.vicoleagues.sablehorizon.compat;

import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.registry.CreateRegistries;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.StationArrivals;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Three native Create source choices attached only to vehicle stations. */
public final class StationDisplaySources {
    private static final DeferredRegister<DisplaySource> SOURCES = DeferredRegister.create(CreateRegistries.DISPLAY_SOURCE, SableHorizon.ID);
    private static final List<String> FIELDS = List.of("eta", "stops", "state");

    public static void register(IEventBus bus) {
        for (String field : FIELDS) SOURCES.register("station_" + field, () -> new StationSource(field));
        SOURCES.register(bus);
    }

    public static void attach() {
        for (var source : SOURCES.getEntries()) DisplaySource.BY_BLOCK.add(CockpitContent.STATION.get(), source.get());
    }

    private static final class StationSource extends DisplaySource {
        private final String field;
        private StationSource(String field) { this.field = field; }
        @Override public Component getName() { return Component.translatable("sablehorizon.display." + field); }
        @Override public int getPassiveRefreshTicks() { return 20; }

        @Override public List<MutableComponent> provideText(DisplayLinkContext context, DisplayTargetStats stats) {
            if (!(context.level() instanceof ServerLevel level)) return List.of();
            var entity = NavigationAccess.entity(level, context.getSourcePos());
            if (!(entity instanceof MachineInfoBlockEntity info) || !entity.getBlockState().is(CockpitContent.STATION.get()))
                return List.of();
            List<StationArrivals.Arrival> arrivals;
            try {
                arrivals = StationArrivals.at(NavigationData.get(level), info.station(), level.getGameTime());
            } catch (IllegalArgumentException | IllegalStateException unavailable) {
                return List.of(Component.translatable("sablehorizon.display.unavailable"));
            }
            if (arrivals.isEmpty()) return List.of(Component.translatable("sablehorizon.display.no_flights"));
            var lines = new ArrayList<MutableComponent>();
            for (var arrival : arrivals) {
                if (lines.size() >= stats.maxRows()) break;
                MutableComponent value = switch (field) {
                    case "eta" -> !Double.isFinite(arrival.seconds())
                            ? Component.translatable("sablehorizon.display.unavailable")
                            : arrival.seconds() == 0
                            ? Component.translatable("sablehorizon.display.arrived")
                            : Component.translatable("sablehorizon.display.estimate", time(arrival.seconds()));
                    case "stops" -> Component.translatable("sablehorizon.display.stops_value", arrival.stopsBefore());
                    default -> Component.translatable("sablehorizon.navigation.state." + arrival.state());
                };
                lines.add(Component.literal(arrival.name() + " ").append(value));
            }
            return lines;
        }

        private static String time(double seconds) {
            long total = (long) Math.ceil(seconds);
            return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60);
        }
    }
    private StationDisplaySources() {}
}
