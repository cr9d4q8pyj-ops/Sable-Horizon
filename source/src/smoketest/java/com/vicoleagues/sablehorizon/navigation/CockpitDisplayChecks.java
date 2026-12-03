package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitTuning;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Persistence and forecast checks only. No world, physics engine, game or server. */
public final class CockpitDisplayChecks {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var tuning = new CockpitTuning();
        var routePid = NavigationPidSettings.parse("1,2,3,4,5,6,7,8");
        var localPid = NavigationPidSettings.parse("8,7,6,5,4,3,2,1");
        check(tuning.effective(routePid).equals(routePid), "Unset cockpit override hides schedule settings");
        tuning.set(localPid);
        var stored = new CompoundTag();
        tuning.save(stored);
        var restoredTuning = new CockpitTuning();
        restoredTuning.load(stored);
        check(restoredTuning.effective(routePid).equals(localPid), "Cockpit tuning did not persist");
        restoredTuning.load(new CompoundTag());
        check(restoredTuning.effective(routePid).equals(routePid), "Legacy cockpit did not follow schedule");
        check(NavigationPidSettings.load(routePid.save()).equals(routePid), "Route PD changed while tuning cockpit");

        var data = new NavigationData();
        var a = new NavigationData.Station(UUID.randomUUID(), "minecraft:overworld", new BlockPos(0, 64, 0), "A");
        var b = new NavigationData.Station(UUID.randomUUID(), a.dimension(), new BlockPos(100, 64, 0), "B");
        var c = new NavigationData.Station(UUID.randomUUID(), a.dimension(), new BlockPos(200, 64, 100), "C");
        data.station(a); data.station(b); data.station(c);
        var route = new NavigationRoute(List.of(new NavigationRoute.Stop(a.id(), 100),
                new NavigationRoute.Stop(b.id(), 200), new NavigationRoute.Stop(a.id(), 300),
                new NavigationRoute.Stop(c.id(), 400)));
        var binding = new NavigationData.Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), a.dimension(), route);
        binding.vehicleName = "测试飞艇";
        binding.status = "CLIMBING";
        binding.sampleTick = 100;
        binding.x = 0.5; binding.y = 74.5; binding.z = -19.5;
        data.bindings.put(binding.vehicle, binding);
        var before = data.save(new CompoundTag(), null);
        check(StationArrivals.at(data, a, 100).getFirst().stopsBefore() == 0, "Immediate destination must be zero stops away");
        var cArrival = StationArrivals.at(data, c, 100).getFirst();
        check(cArrival.stopsBefore() == 3 && Double.isFinite(cArrival.seconds()), "Intermediate stops or ETA missing");
        check(data.save(new CompoundTag(), null).equals(before), "Display prediction changed flight state");
        check(cArrival.seconds() > StationArrivals.at(data, a, 100).getFirst().seconds() + 30,
                "ETA omitted intermediate station waits");
        binding.next = 3;
        check(StationArrivals.at(data, b, 100).getFirst().stopsBefore() == 2, "Cyclic station count is wrong");
        binding.next = 0;
        binding.paused = true;
        check(Double.isNaN(StationArrivals.at(data, a, 100).getFirst().seconds()), "Paused flight has a numeric ETA");
        binding.paused = false;
        binding.fault = "NO_THRUST";
        check(StationArrivals.at(data, a, 100).getFirst().state().equals("STOPPED"), "Fault state was hidden");
        binding.fault = "";
        binding.status = "UNLOADED";
        check(Double.isNaN(StationArrivals.at(data, a, 100).getFirst().seconds()), "Unloaded flight has a numeric ETA");
        binding.status = "CLIMBING";
        check(Double.isNaN(StationArrivals.at(data, a, 141).getFirst().seconds()), "Stale position has a numeric ETA");

        var holding = new CompoundTag();
        holding.putInt("Schema", 2); holding.putString("Phase", "HOLDING");
        holding.putDouble("DepartureX", .5); holding.putDouble("DepartureZ", -.5);
        holding.putInt("Waited", 40);
        binding.flight = FlightLeg.load(holding);
        binding.waited = 40;
        binding.status = "AT_STATION";
        check(StationArrivals.at(data, a, 100).getFirst().seconds() == 0, "Docked vehicle is not reported as arrived");
        var loaded = NavigationData.load(data.save(new CompoundTag(), null), null).bindings.get(binding.vehicle);
        check(loaded.vehicleName.equals(binding.vehicleName) && loaded.next == binding.next
                && loaded.flight.waited() == 40 && loaded.route.equals(route), "Name save disturbed flight progress");
        System.out.println("COCKPIT_DISPLAY_DATA passed: cockpit PD persistence/fallback, route isolation, vehicle name, cyclic/repeated stops, waits, arrival, paused/fault/unloaded/stale estimates, read-only forecast.");
    }
}
