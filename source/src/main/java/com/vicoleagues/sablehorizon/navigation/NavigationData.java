package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.AirlineFlight;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Quaterniond;

/** World-wide metadata; querying an unloaded station never touches its chunk. */
public final class NavigationData extends SavedData {
    public static final int MAX_STATIONS = 1024, MAX_BINDINGS = 256;
    private static final Factory<NavigationData> FACTORY = new Factory<>(NavigationData::new, NavigationData::load);
    public final Map<UUID, Station> stations = new LinkedHashMap<>();
    public final Map<UUID, Binding> bindings = new LinkedHashMap<>();
    public record Station(UUID id, String dimension, BlockPos pos, String name,StationSettings settings) {
        public Station(UUID id,String dimension,BlockPos pos,String name){this(id,dimension,pos,name,StationSettings.DEFAULT);}
        public Station {
            java.util.Objects.requireNonNull(settings);
            pos = pos.immutable();
            if (name.isBlank() || name.length() > 48 || name.chars().anyMatch(c->Character.isISOControl(c)||c=='§')) throw new IllegalArgumentException("站点名称需为 1–48 字");
            checkDimension(dimension);
        }
        public org.joml.Vector3d target() { return new org.joml.Vector3d(pos.getX()+0.5, pos.getY()+0.5+settings.height(), pos.getZ()+0.5); }
    }
    public static final class Binding {
        public final UUID vehicle, owner, schedule;
        public final String dimension;
        private static final java.util.concurrent.atomic.AtomicInteger REVISION = new java.util.concurrent.atomic.AtomicInteger();
        public NavigationRoute route;
        // A late editor packet must not land on a rebind, including an identical or repeated station.
        int routeRevision = REVISION.incrementAndGet();
        void replaceSettings(NavigationRoute nextRoute) {
            route = nextRoute;
            routeRevision = REVISION.incrementAndGet();
        }
        public int next, waited, stable;
        public AirlineFlight airline;
        public FlightLeg flight=new FlightLeg();
        public final FlightRecovery recovery=new FlightRecovery();
        public boolean paused;
        public UUID berth;
        public long queueSince=Long.MAX_VALUE;
        public int holdingSlot=-1;
        public transient int unavailableTicks;
        public final transient TerrainPilot terrain=new TerrainPilot();
        public double x, y, z, error;
        public transient double speed;
        public transient long sampleTick = Long.MIN_VALUE;
        public final transient Quaterniond actualOrientation = new Quaterniond();
        public String vehicleName = "";
        public String status = "STARTING", fault = "";
        public GlobalSavedSubLevelPointer pointer;
        public Quaterniond orientation = new Quaterniond();
        public transient boolean attemptedRestore;
        public transient double bestError=Double.POSITIVE_INFINITY;
        public transient int stalled;
        public transient boolean outputStopped;
        public final transient PoseMotion arrivalMotion=new PoseMotion();
        public net.minecraft.core.Direction forward;
        public transient long headingScan=Long.MIN_VALUE;
        public transient int headingStop=-1;
        public transient FlightLeg.Phase headingPhase;
        public transient Station destination;
        public transient boolean headingBlocked;
        public Binding(UUID vehicle, UUID owner, UUID schedule, String dimension, NavigationRoute route) {
            checkDimension(dimension);
            this.vehicle=vehicle; this.owner=owner; this.schedule=schedule; this.dimension=dimension; this.route=route;
        }
        public boolean stopped() { return !fault.isEmpty(); }
    }
    private static void checkDimension(String dimension) { if(dimension==null||dimension.length()>128||net.minecraft.resources.ResourceLocation.tryParse(dimension)==null)throw new IllegalArgumentException("无效维度"); }
    public static NavigationData get(ServerLevel level) { return get(level.getServer()); }
    public static NavigationData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "sablehorizon_navigation");
    }
    public boolean valid(String dimension, NavigationRoute route) {
        if(!route.hasTwoStations())return false;
        for(var row:route.stops())if(!row.waypoint()){
            var first=stations.get(row.station());
            if(first!=null && first.settings.mode()==TransportMode.AIRPLANE)
                return AirlineFlight.valid(this,dimension,route);
            break;
        }
        return validAirship(dimension,route);
    }
    boolean validAirship(String dimension,NavigationRoute route) {
        if(!route.hasTwoStations())return false;
        for(int i=0;i<route.stops().size();i++){
            var stop=route.stops().get(i);var station=stations.get(stop.station());
            if(station==null||!station.dimension.equals(dimension)||(!stop.waypoint()&&(station.settings().mode()!=TransportMode.AIRSHIP||route.cruiseHeight(i)<station.target().y)))return false;
        }
        return route.stops().stream().map(stop->stations.get(stop.station()).pos).distinct().limit(2).count()==2;
    }

    public boolean eligible(ServerLevel level, UUID id) {
        Binding b=bindings.get(id);
        return b!=null && !b.stopped() && b.dimension.equals(level.dimension().location().toString()) && (b.airline!=null || validAirship(b.dimension,b.route));
    }
    public void station(Station station) {
        if (!stations.containsKey(station.id) && stations.size() >= MAX_STATIONS) throw new IllegalStateException("站点目录已满");
        if (!station.equals(stations.put(station.id,station))) setDirty();
    }
    public void removeStation(UUID id) { if (stations.remove(id)!=null) setDirty(); }
    public void removeBinding(UUID id) { if (bindings.remove(id)!=null) setDirty(); }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Schema",7); var ss=new ListTag(); var bs=new ListTag();
        for (Station s:stations.values()) {
            var t=new CompoundTag(); t.putUUID("Id",s.id); t.putString("Dimension",s.dimension); t.putLong("Pos",s.pos.asLong()); t.putString("Name",s.name);s.settings.save(t); ss.add(t);
        }
        for (Binding b:bindings.values()) {
            var t=new CompoundTag(); t.putUUID("Vehicle",b.vehicle); t.putUUID("Owner",b.owner); t.putUUID("Schedule",b.schedule);
            t.putString("VehicleName", b.vehicleName);
            t.putString("Dimension",b.dimension); t.put("Route",b.route.save()); t.putInt("Next",b.next); t.putInt("Waited",b.waited);
            t.putBoolean("Paused",b.paused);
            if(b.berth!=null)t.putUUID("Berth",b.berth);
            if(b.queueSince!=Long.MAX_VALUE){t.putLong("QueueSince",b.queueSince);t.putInt("HoldingSlot",b.holdingSlot); }
            t.put("FlightLeg",b.flight.save());
            if(b.airline!=null)t.put("Airline",b.airline.save());
            t.put("Recovery",b.recovery.save());
            if(b.forward!=null)t.putString("Forward",b.forward.getName());
            if(b.destination!=null){
                var destination=new CompoundTag();destination.putUUID("Station",b.destination.id());b.destination.settings().save(destination);t.put("Destination",destination);
            }
            t.putDouble("X",b.x);t.putDouble("Y",b.y);t.putDouble("Z",b.z);t.putString("Fault",b.fault);
            t.putDouble("QX",b.orientation.x);t.putDouble("QY",b.orientation.y);t.putDouble("QZ",b.orientation.z);t.putDouble("QW",b.orientation.w);
            if(b.pointer!=null) { t.putLong("Chunk",b.pointer.chunkPos().toLong());t.putShort("Storage",b.pointer.storageIndex());t.putShort("SubIndex",b.pointer.subLevelIndex()); }
            bs.add(t);
        }
        tag.put("Stations",ss);tag.put("Bindings",bs);return tag;
    }
    public static NavigationData load(CompoundTag root, HolderLookup.Provider registries) {
        var data=new NavigationData();
        var ss=root.getList("Stations",Tag.TAG_COMPOUND);var bs=root.getList("Bindings",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(ss.size(),MAX_STATIONS);i++) try {
            var t=ss.getCompound(i);var s=new Station(t.getUUID("Id"),t.getString("Dimension"),BlockPos.of(t.getLong("Pos")),t.getString("Name"),StationSettings.load(t));data.stations.put(s.id,s);
        } catch(RuntimeException bad) { SableHorizon.LOG.warn("Isolated invalid station entry {}",i); }
        for(int i=0;i<Math.min(bs.size(),MAX_BINDINGS);i++) try {
            var t=bs.getCompound(i);var b=new Binding(t.getUUID("Vehicle"),t.getUUID("Owner"),t.getUUID("Schedule"),t.getString("Dimension"),NavigationRoute.load(t.getCompound("Route")));
            String name = t.getString("VehicleName");
            if (name.length() <= 128 && name.chars().noneMatch(c -> Character.isISOControl(c) || c == '§')) b.vehicleName = name;
            if(!b.route.hasTwoStations()) throw new IllegalArgumentException("invalid route");
            b.next=Math.floorMod(t.getInt("Next"),b.route.stops().size());b.waited=Math.clamp(t.getInt("Waited"),0,NavigationRoute.MAX_WAIT_TICKS);
            b.paused=t.getBoolean("Paused");
            if(t.hasUUID("Berth"))b.berth=t.getUUID("Berth");
            if(t.contains("QueueSince")){
                b.queueSince=t.getLong("QueueSince");
                if(t.contains("HoldingSlot"))b.holdingSlot=Math.clamp(t.getInt("HoldingSlot"),-1,MAX_BINDINGS-1);
            }
            if(t.contains("FlightLeg",Tag.TAG_COMPOUND))b.flight=FlightLeg.load(t.getCompound("FlightLeg"));
            if(t.contains("Airline",Tag.TAG_COMPOUND))b.airline=AirlineFlight.load(t.getCompound("Airline"));
            b.recovery.load(t.getCompound("Recovery"));
            if(t.contains("Forward")){
                var forward=net.minecraft.core.Direction.byName(t.getString("Forward"));
                if(forward!=null&&forward.getAxis()!=net.minecraft.core.Direction.Axis.Y)b.forward=forward;
                else b.flight.restart();
            }
            if(t.contains("Destination",Tag.TAG_COMPOUND)){
                var previous=t.getCompound("Destination");
                if(previous.hasUUID("Station")&&previous.getUUID("Station").equals(b.route.stops().get(b.next).station())){
                    var station=data.stations.get(previous.getUUID("Station"));
                    if(station!=null)try{
                        b.destination=new Station(station.id(),station.dimension(),station.pos(),station.name(),StationSettings.load(previous));
                    }catch(IllegalArgumentException invalidCache){b.flight.restart();}
                }
            }
            b.x=t.getDouble("X");b.y=t.getDouble("Y");b.z=t.getDouble("Z");b.fault=t.getString("Fault");b.status=b.stopped()?"STOPPED":"RESTORING";
            if(b.fault.length()>128)b.fault=b.fault.substring(0,128);
            if(!Double.isFinite(b.x+b.y+b.z)) throw new IllegalArgumentException("invalid position");
            b.orientation.set(t.getDouble("QX"),t.getDouble("QY"),t.getDouble("QZ"),t.getDouble("QW"));
            if(!Double.isFinite(b.orientation.lengthSquared())||b.orientation.lengthSquared()<0.5) b.orientation.identity(); else b.orientation.normalize();
            b.orientation.set(HeadingGuidance.upright(b.orientation));
            if(t.contains("Chunk")) b.pointer=new GlobalSavedSubLevelPointer(new ChunkPos(t.getLong("Chunk")),t.getShort("Storage"),t.getShort("SubIndex"));
            data.bindings.put(b.vehicle,b);
        } catch(RuntimeException bad) { SableHorizon.LOG.warn("Isolated invalid navigation binding {}",i); }
        return data;
    }
}
