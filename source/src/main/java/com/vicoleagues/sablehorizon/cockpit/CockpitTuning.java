package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.compat.RailControl;
import com.vicoleagues.sablehorizon.compat.RailIntegration;
import com.vicoleagues.sablehorizon.navigation.FlightLimits;
import com.vicoleagues.sablehorizon.navigation.NavigationPidSettings;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute;
import com.vicoleagues.sablehorizon.navigation.NavigationRoute.Stop;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Flight settings belong to this cockpit. A binding keeps an immutable snapshot for offline use. */
public final class CockpitTuning {
    private record Profile(NavigationRoute settings, boolean automaticHeight) {}
    private static final NavigationRoute PLANE = new NavigationRoute(List.of(),
            NavigationRoute.DEFAULT_CRUISE_HEIGHT, 16, FlightLimits.DEFAULT_ACCELERATION);
    private final EnumMap<TransportMode,Profile> profiles = new EnumMap<>(TransportMode.class);
    private NavigationPidSettings override;
    private TransportMode mode = TransportMode.AIRSHIP;
    public TransportMode mode() { return mode; }
    public void mode(TransportMode value) { mode = Objects.requireNonNull(value); }
    private RailControl rail;
    public RailControl rail() {
        if (rail == null) rail = RailIntegration.hooks.controller();
        return rail;
    }
    public boolean railway() { return mode == TransportMode.RAIL; }
    public boolean airplane() { return mode == TransportMode.AIRPLANE; }
    public boolean airship() { return mode == TransportMode.AIRSHIP; }
    public boolean configured() { return profiles.containsKey(mode); }
    public boolean automaticHeight() {
        return airplane() && (!configured() || profiles.get(mode).automaticHeight());
    }

    public NavigationRoute settings() {
        var route = configured() ? profiles.get(mode).settings() : airplane() ? PLANE : NavigationRoute.EMPTY;
        return airship() && override != null ? route.withPid(override) : route;
    }

    /** Keep only destinations and overrides. Null entries preserve the occurrence of a repeated stop. */
    public void remember(NavigationRoute route, boolean automaticHeight) {
        var legs = route.stops().stream()
                .map(s -> new Stop(s.station(), 0, false, false, s.height(), s.speed())).toList();
        profiles.put(mode, new Profile(route.withStops(legs), airplane() && automaticHeight));
        if (airship() && override == null && !route.pid().equals(NavigationPidSettings.DEFAULT)) set(route.pid());
    }

    /** Once configured, even legacy timetables contribute only the operational stop fields. */
    public NavigationRoute resolve(NavigationRoute schedule, int automaticHeight) {
        if (!configured()) return airship() ? schedule.withPid(effective(schedule.pid())) : schedule;
        var profile = settings();
        var saved = new HashMap<UUID,java.util.ArrayDeque<Stop>>();
        for (var leg : profile.stops())
            saved.computeIfAbsent(leg.station(), id -> new java.util.ArrayDeque<>()).add(leg);
        var legs = new ArrayList<Stop>();
        for (var entry : schedule.stops()) {
            var matches = saved.get(entry.station());
            var local = matches == null ? null : matches.poll();
            legs.add(new Stop(entry.station(),entry.waitTicks(),entry.waypoint(),entry.waitForSignal(),
                    local == null ? null : local.height(),local == null ? null : local.speed()));
        }
        var resolved = profile.withStops(legs);
        return automaticHeight() ? resolved.withCruiseHeight(automaticHeight) : resolved;
    }

    public NavigationPidSettings effective(NavigationPidSettings routeSettings) {
        return override == null ? routeSettings : override;
    }

    public String source(boolean bound) {
        return override!=null?"cockpit":bound?"schedule":"default";
    }

    public void set(NavigationPidSettings settings) {
        override = Objects.requireNonNull(settings);
    }

    public void save(CompoundTag tag) {
        mode.save(tag);
        if (rail != null) rail.save(tag);
        if (override != null) tag.put("HorizonCockpitPD", override.save());
        if (profiles.isEmpty()) return;
        var saved = new CompoundTag();
        profiles.forEach((type,profile) -> {
            var t = profile.settings().save();
            t.remove("Pid"); // HorizonCockpitPD remains the sole airship PD value.
            t.putBoolean("AutomaticHeight",profile.automaticHeight());
            saved.put(type.id,t);
        });
        tag.put("HorizonFlight",saved);
    }

    public void load(CompoundTag tag) {
        mode=TransportMode.load(tag);
        if (rail != null || tag.contains("HorizonRail")) rail().load(tag);
        override = null;
        profiles.clear();
        if (tag.contains("HorizonCockpitPD", Tag.TAG_COMPOUND)) try {
            override = NavigationPidSettings.load(tag.getCompound("HorizonCockpitPD"));
        } catch (IllegalArgumentException invalid) {
            SableHorizon.LOG.warn("Ignored invalid cockpit PD settings");
        }
        var saved = tag.getCompound("HorizonFlight");
        for (var type : List.of(TransportMode.AIRSHIP,TransportMode.AIRPLANE)) {
            var t = saved.getCompound(type.id);
            if (!t.contains("CruiseY",Tag.TAG_INT) || !t.contains("MaxSpeed",Tag.TAG_ANY_NUMERIC)
                    || !t.contains("MaxAcceleration",Tag.TAG_ANY_NUMERIC)) continue;
            try {
                profiles.put(type,new Profile(NavigationRoute.load(t),t.getBoolean("AutomaticHeight")));
            } catch (RuntimeException invalid) {
                SableHorizon.LOG.warn("Ignored invalid cockpit flight settings for {}",type.id);
            }
        }
    }
}
