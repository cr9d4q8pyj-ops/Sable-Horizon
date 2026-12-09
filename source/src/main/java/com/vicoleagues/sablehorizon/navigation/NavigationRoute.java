package com.vicoleagues.sablehorizon.navigation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Immutable, bounded route snapshot. Stations are referenced by UUID, never by name. */
public record NavigationRoute(List<Stop> stops, int cruiseHeight,double maxSpeed,double maxAcceleration,NavigationPidSettings pid) {
    public static final int MAX_STOPS = 32, MAX_WAIT_TICKS = 12000;
    public static final int DEFAULT_CRUISE_HEIGHT=128, MIN_CRUISE_HEIGHT=-2032, MAX_CRUISE_HEIGHT=2031;
    public static final NavigationRoute EMPTY = new NavigationRoute(List.of());
    public NavigationRoute(List<Stop> stops) { this(stops,DEFAULT_CRUISE_HEIGHT); }
    public NavigationRoute(List<Stop> stops,int height){this(stops,height,FlightLimits.DEFAULT_SPEED,FlightLimits.DEFAULT_ACCELERATION);}
    public NavigationRoute(List<Stop> stops,int height,double speed,double acceleration){this(stops,height,speed,acceleration,NavigationPidSettings.DEFAULT);}
    public record Stop(UUID station, int waitTicks, boolean waypoint, boolean waitForSignal, Integer height, Double speed) {
        public Stop(UUID station,int waitTicks){this(station,waitTicks,false,false,null,null);}
        public Stop {
            if(station==null||waitTicks<0||waitTicks>MAX_WAIT_TICKS)throw new IllegalArgumentException("无效停站时间");
            if(height!=null&&(height<MIN_CRUISE_HEIGHT||height>MAX_CRUISE_HEIGHT))throw new IllegalArgumentException("航段高度超出范围");
            if(speed!=null&&(!Double.isFinite(speed)||speed<FlightLimits.MIN_SPEED||speed>FlightLimits.MAX_SPEED))throw new IllegalArgumentException("航段速度超出范围");
            if(waypoint&&(waitForSignal||waitTicks!=0))throw new IllegalArgumentException("途经点不设置停站条件");
        }
        public Stop withWait(int ticks){return new Stop(station,ticks,waypoint,waitForSignal,height,speed);}
        public CompoundTag save(){
            var row=new CompoundTag();row.putUUID("Station",station);row.putInt("Wait",waitTicks);
            row.putBoolean("Waypoint",waypoint);row.putBoolean("WaitForSignal",waitForSignal);
            if(height!=null)row.putInt("Height",height);if(speed!=null)row.putDouble("Speed",speed);
            return row;
        }
        public static Stop load(CompoundTag row){return new Stop(row.getUUID("Station"),row.getInt("Wait"),row.getBoolean("Waypoint"),row.getBoolean("WaitForSignal"),row.contains("Height")?row.getInt("Height"):null,row.contains("Speed")?row.getDouble("Speed"):null);}
    }
    public int cruiseHeight(int index){var height=stops.get(index).height();return height==null?cruiseHeight:height;}
    public double maxSpeed(int index){var speed=stops.get(index).speed();return speed==null?maxSpeed:speed;}
    public NavigationRoute {
        stops = List.copyOf(stops);
        if (stops.size() > MAX_STOPS) throw new IllegalArgumentException("最多 32 条站序");
        if(cruiseHeight<MIN_CRUISE_HEIGHT||cruiseHeight>MAX_CRUISE_HEIGHT)throw new IllegalArgumentException("巡航高度 Y 必须为 -2032–2031");
        FlightLimits.check(maxSpeed,maxAcceleration);
        java.util.Objects.requireNonNull(pid);
    }
    public NavigationRoute withStops(List<Stop> entries){return new NavigationRoute(entries,cruiseHeight,maxSpeed,maxAcceleration,pid);}
    public NavigationRoute withCruiseHeight(int height){return withFlightSettings(height,maxSpeed,maxAcceleration);}
    public NavigationRoute withFlightSettings(int height,double speed,double acceleration){return new NavigationRoute(stops,height,speed,acceleration,pid);}
    public NavigationRoute withPid(NavigationPidSettings settings){return new NavigationRoute(stops,cruiseHeight,maxSpeed,maxAcceleration,settings);}
    public boolean hasTwoStations() { return stops.stream().map(Stop::station).distinct().limit(2).count() == 2; }
    public CompoundTag save() {
        var tag = new CompoundTag(); var entries = new ListTag();
        for (Stop stop : stops) entries.add(stop.save());
        tag.putInt("Schema", 5); tag.putInt("CruiseY",cruiseHeight);tag.putDouble("MaxSpeed",maxSpeed);tag.putDouble("MaxAcceleration",maxAcceleration);tag.put("Pid",pid.save());tag.put("Stops", entries); return tag;
    }
    public static NavigationRoute load(CompoundTag tag) {
        var rows = tag.getList("Stops", Tag.TAG_COMPOUND);
        if (rows.size() > MAX_STOPS) throw new IllegalArgumentException("时刻表超过容量上限");
        var stops = new ArrayList<Stop>();
        for (int i = 0; i < rows.size(); i++) stops.add(Stop.load(rows.getCompound(i)));
        return new NavigationRoute(stops,tag.contains("CruiseY",Tag.TAG_INT)?tag.getInt("CruiseY"):DEFAULT_CRUISE_HEIGHT,
                tag.contains("MaxSpeed")?tag.getDouble("MaxSpeed"):FlightLimits.DEFAULT_SPEED,
                tag.contains("MaxAcceleration")?tag.getDouble("MaxAcceleration"):FlightLimits.DEFAULT_ACCELERATION,
                NavigationPidSettings.load(tag.getCompound("Pid")));
    }
    public static NavigationRoute fromItem(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        try { return load(data.getCompound("HorizonRoute")); } catch (RuntimeException invalid) { return EMPTY; }
    }
    public static void toItem(ItemStack stack, NavigationRoute route) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        data.put("HorizonRoute", route.save());
        if (!data.hasUUID("HorizonSchedule")) data.putUUID("HorizonSchedule", UUID.randomUUID());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
    }
    public static UUID itemId(ItemStack stack) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.hasUUID("HorizonSchedule") ? tag.getUUID("HorizonSchedule") : null;
    }
}
