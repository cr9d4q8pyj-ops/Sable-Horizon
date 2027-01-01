package com.vicoleagues.sablehorizon.cockpit;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import java.util.UUID;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import com.vicoleagues.sablehorizon.navigation.StationSettings;
import com.vicoleagues.sablehorizon.navigation.PlatformBerth;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import com.vicoleagues.sablehorizon.compat.CompatibilityGate;
import com.vicoleagues.sablehorizon.compat.RailIntegration;

public final class MachineInfoBlockEntity extends BlockEntity implements IHaveGoggleInformation {
    private UUID stationId=UUID.randomUUID();
    private String stationName="";
    private StationSettings settings=StationSettings.DEFAULT;
    private final PlatformBerth berth = new PlatformBerth();
    private int platformRevision;
    private BoardingGate boarding;
    public boolean departure(ServerLevel level,UUID vehicle,net.minecraft.core.Direction query){
        return boarding!=null && boarding.permits(level,worldPosition,vehicle,query);
    }
    private void updateBoarding(ServerLevel level){
        if(settings.mode()!=TransportMode.AIRPLANE)return;
        if(NavigationAccess.entity(level,worldPosition.below()) instanceof MachineInfoBlockEntity radar
                && radar.getBlockState().is(CockpitContent.RADAR.get())){
            if(radar.boarding==null)radar.boarding=new BoardingGate();
            radar.boarding.update(level,radar.worldPosition,radar.getBlockState().getValue(InformationalBlock.FACING),this);
        }
    }
    private String registrationError="";
    private boolean flagRaised;
    private long flagChanged=Long.MIN_VALUE;
    public MachineInfoBlockEntity(BlockPos pos, BlockState state) { super(CockpitContent.INFO_ENTITY.get(), pos, state); }
    public NavigationData.Station station() {
        if(!(level instanceof ServerLevel server)||!getBlockState().is(CockpitContent.STATION.get()))throw new IllegalStateException("不是载具站点");
        if(NavigationAccess.subAt(server,worldPosition)!=null)throw new IllegalStateException("站点需放置在静止地形上");
        UUID previousId=stationId;String previousName=stationName;var previousSettings=settings;
        var data=NavigationData.get(server);String dimension=server.dimension().location().toString();
        var existing=data.stations.get(stationId);
        if(existing!=null&&(!existing.pos().equals(worldPosition)||!existing.dimension().equals(dimension))) { stationId=UUID.randomUUID();existing=null;settings=settings.withRunway(null).withPlatform(null);berth.clear();platformRevision++; }
        if(existing!=null){stationName=existing.name();settings=existing.settings();}
        if(stationName.isBlank())stationName="站点 "+stationId.toString().substring(0,8);
        var station=new NavigationData.Station(stationId,dimension,worldPosition,stationName,settings);
        data.station(station);
        if(!stationId.equals(previousId)||!stationName.equals(previousName)||!settings.equals(previousSettings)){
            setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
        return station;
    }
    public void rename(String name) {
        name=name.trim();
        if(name.isEmpty()||name.length()>48||name.chars().anyMatch(c->Character.isISOControl(c)||c=='§'))throw new IllegalArgumentException("站点名称需为 1–48 字，不能含控制字符");
        var old=station();stationName=name;
        NavigationData.get((ServerLevel)level).station(new NavigationData.Station(old.id(),old.dimension(),old.pos(),name,old.settings()));
        setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public void configureStation(int height,double yaw){
        configureStation(new StationSettings(height,yaw));
    }
    public void changeMode(String id) {
        var old=station();
        var mode=com.vicoleagues.sablehorizon.navigation.TransportMode.selection(id);
        if (mode==old.settings().mode()) return;
        var data=NavigationData.get((ServerLevel)level);
        com.vicoleagues.sablehorizon.navigation.ModeRules.checkStation(data,old.id());
        if (getBlockState().getValue(VehicleStationBlock.POWERED)) throw new IllegalStateException("站点仍有载具停靠");
        if(mode==com.vicoleagues.sablehorizon.navigation.TransportMode.AIRPLANE && old.settings().runway()!=null)
            com.vicoleagues.sablehorizon.airport.RunwayTraffic.checkLayout((ServerLevel)level,old,old.settings().runway());
        if (old.settings().mode() == TransportMode.RAIL) {
            requireClear(old.settings().platform());
            clearRailVisit();
        } else if (mode == TransportMode.RAIL && old.settings().platform() != null) {
            checkPlatform(old, old.settings().platform());
        }
        platformRevision++;
        settings=old.settings().withMode(mode);
        data.station(new NavigationData.Station(old.id(),old.dimension(),old.pos(),old.name(),settings));
        setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public boolean identifies(UUID id){return stationId.equals(id)&&getBlockState().is(CockpitContent.STATION.get());}
    public void configureRunway(com.vicoleagues.sablehorizon.airport.Runway field){
        var old=station();
        var data=NavigationData.get((ServerLevel)level);
        if(!old.settings().mode().equals(com.vicoleagues.sablehorizon.navigation.TransportMode.AIRPLANE))
            throw new IllegalStateException("请先切换为飞机站点");
        com.vicoleagues.sablehorizon.navigation.ModeRules.checkStation(data,old.id());
        com.vicoleagues.sablehorizon.airport.RunwayTraffic.checkLayout((ServerLevel)level,old,field);
        settings=old.settings().withRunway(field);
        data.station(new NavigationData.Station(old.id(),old.dimension(),old.pos(),old.name(),settings));
        setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public void configureStation(StationSettings next){
        var old=station();
        old.settings().mode().requireAirship();
        next.mode().requireAirship();
        next=next.withRunway(old.settings().runway()).withPlatform(old.settings().platform());
        var changed=new NavigationData.Station(old.id(),old.dimension(),old.pos(),old.name(),next);
        var data=NavigationData.get((ServerLevel)level);
        for(var binding:data.bindings.values())if(!binding.stopped()&&binding.dimension.equals(old.dimension())
                &&java.util.stream.IntStream.range(0,binding.route.stops().size()).anyMatch(i->!binding.route.stops().get(i).waypoint()
                    &&binding.route.stops().get(i).station().equals(old.id())&&binding.route.cruiseHeight(i)<changed.target().y()))
            throw new IllegalArgumentException("停靠点高于已有航线巡航高度，请先提高巡航高度并重新绑定");
        data.station(changed);settings=next;setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public int platformRevision() { return platformRevision; }
    public PlatformBerth berth() { return berth; }
    public RailPlatform platform() { return settings.platform(); }
    private void requireClear(RailPlatform mark) {
        if (mark == null || !(level instanceof ServerLevel server)) return;
        if (berth.current(server.getGameTime()) || CompatibilityGate.simurailAvailable
                && RailIntegration.hooks.platformBlocked(server, mark.track(), mark.direction()))
            throw new IllegalStateException("sablehorizon.rail.mark_busy");
    }
    private void checkPlatform(NavigationData.Station station, RailPlatform mark) {
        if (!(level instanceof ServerLevel server) || !CompatibilityGate.simurailAvailable || mark == null
                || station.pos().distSqr(mark.track()) > 64 * 64 || !mark.intact(server)
                || !server.getWorldBorder().isWithinBounds(mark.track()) || NavigationAccess.subAt(server, mark.track()) != null)
            throw new IllegalStateException("sablehorizon.rail.mark_track");
        var data = NavigationData.get(server);
        for (var other : data.stations.values())
            if (!other.id().equals(station.id()) && other.dimension().equals(station.dimension())
                    && other.settings().mode() == TransportMode.RAIL && other.settings().platform() != null
                    && other.settings().platform().overlaps(mark))
                throw new IllegalStateException("sablehorizon.rail.mark_overlap");
        requireClear(mark);
    }
    public void configurePlatform(RailPlatform mark) {
        var old = station();
        if (old.settings().mode() != TransportMode.RAIL) throw new IllegalStateException("sablehorizon.rail.mark_missing");
        var data = NavigationData.get((ServerLevel) level);
        com.vicoleagues.sablehorizon.navigation.ModeRules.checkStation(data, old.id());
        checkPlatform(old, mark);
        if (!mark.equals(platform())) requireClear(platform());
        clearRailVisit();
        settings = old.settings().withPlatform(mark);
        platformRevision++;
        data.station(new NavigationData.Station(old.id(), old.dimension(), old.pos(), old.name(), settings));
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    public void clearRailVisit() {
        boolean saved = berth.proven();
        berth.clear();
        if (saved) setChanged();
        syncRailSignal();
    }
    public boolean railSignal() {
        return level instanceof ServerLevel server && !isRemoved() && CompatibilityGate.simurailAvailable
                && settings.mode() == TransportMode.RAIL && platform() != null && berth.raised(server.getGameTime());
    }
    public void syncRailSignal() {
        if (level instanceof ServerLevel server && settings.mode() == TransportMode.RAIL && !isRemoved()) {
            boolean raised = railSignal();
            setFlag(raised);
            VehicleStationBlock.power(server, worldPosition, raised);
        }
    }
    public void serverTick() {
        if(!(level instanceof ServerLevel server))return;
        if(!getBlockState().is(CockpitContent.STATION.get())){
            if(boarding!=null && !boarding.attached(server,worldPosition))boarding=null;
            return;
        }
        if (settings.mode() == TransportMode.RAIL) {
            if (berth.expired(server.getGameTime()) || berth.current(server.getGameTime())
                    && (platform() == null || !platform().intact(server) || !CompatibilityGate.simurailAvailable))
                clearRailVisit();
            else syncRailSignal();
        } else {
            boolean docked = NavigationData.get(server).bindings.values().stream().anyMatch(b -> !b.stopped()
                && b.dimension.equals(server.dimension().location().toString())
                && (b.airline!=null || b.flight.phase() == com.vicoleagues.sablehorizon.navigation.FlightLeg.Phase.HOLDING)
                && com.vicoleagues.sablehorizon.navigation.NavigationService.isDocked(server, b, stationId));
            setFlag(docked);
            VehicleStationBlock.power(server, worldPosition, docked);
            updateBoarding(server);
        }
        if((level.getGameTime()+worldPosition.asLong())%20!=0)return;
        try { station();registrationError=""; }
        catch(IllegalArgumentException|IllegalStateException failure) { registrationError=failure.getMessage(); }
    }
    public void vehicleArrived(UUID expectedStation) {
        if(!(level instanceof ServerLevel server)||!getBlockState().is(CockpitContent.STATION.get())||!stationId.equals(expectedStation))return;
        setFlag(true);
    }
    private void setFlag(boolean raised) {
        if(flagRaised==raised)return;
        flagRaised=raised;flagChanged=level.getGameTime();setChanged();
        // The arm moves on the rising and falling edge. A long dwell is silent.
        if(level instanceof ServerLevel server)server.playSound(null,worldPosition,
                raised?net.minecraft.sounds.SoundEvents.COPPER_BULB_TURN_ON:net.minecraft.sounds.SoundEvents.COPPER_BULB_TURN_OFF,
                net.minecraft.sounds.SoundSource.BLOCKS,.55f,raised?1.14f:.87f);
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    public com.vicoleagues.sablehorizon.navigation.TransportMode transportMode(){return settings.mode();}
    public boolean flagRaised(){return flagRaised;}
    public long flagChanged(){return flagChanged;}
    public void removeStation() {
        berth.clear();
        if(level instanceof ServerLevel server&&getBlockState().is(CockpitContent.STATION.get())) {
            var data = NavigationData.get(server);
            var registered = data.stations.get(stationId);
            if (registered != null && registered.pos().equals(worldPosition)
                    && registered.dimension().equals(server.dimension().location().toString()))
                data.removeStation(stationId);
        }
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.saveAdditional(tag,registries);tag.putUUID("HorizonStation",stationId);tag.putString("StationName",stationName);
        settings.save(tag);
        if (settings.mode() == TransportMode.RAIL) berth.save(tag);
        else { tag.putBoolean("FlagRaised",flagRaised);tag.putLong("FlagChanged",flagChanged); }
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.loadAdditional(tag,registries);if(tag.hasUUID("HorizonStation"))stationId=tag.getUUID("HorizonStation");
        stationName=tag.getString("StationName");
        try{settings=StationSettings.load(tag);}catch(IllegalArgumentException invalid){settings=StationSettings.DEFAULT;}
        if(stationName.length()>48||stationName.chars().anyMatch(c->Character.isISOControl(c)||c=='§'))stationName="";
        berth.load(tag);
        boarding=null;
        flagRaised=tag.getBoolean("FlagRaised");flagChanged=tag.contains("FlagChanged")?tag.getLong("FlagChanged"):Long.MIN_VALUE;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = saveWithoutMetadata(registries);
        if (settings.mode() == TransportMode.RAIL) {
            tag.remove("RailArrival");
            tag.putBoolean("FlagRaised", flagRaised);
            tag.putLong("FlagChanged", flagChanged);
        }
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        GoggleTooltip.add(tooltip,Component.translatable(getBlockState().getBlock().getDescriptionId()).withStyle(ChatFormatting.GOLD));
        if(getBlockState().is(CockpitContent.STATION.get())) {
            GoggleTooltip.add(tooltip,Component.literal(stationName.isBlank()?"未命名站点":stationName).withStyle(ChatFormatting.GRAY));
            GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.mode."+settings.mode().id).withStyle(ChatFormatting.AQUA));
            if(settings.mode()==com.vicoleagues.sablehorizon.navigation.TransportMode.AIRSHIP) {
                GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.station.dock_height",settings.height()).withStyle(ChatFormatting.GRAY));
                GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.station.dock_heading",settings.yaw()).withStyle(ChatFormatting.GRAY));
            } else if(settings.mode()==com.vicoleagues.sablehorizon.navigation.TransportMode.AIRPLANE){
                var r=settings.runway();
                if(r==null)GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.airport.setup").withStyle(ChatFormatting.YELLOW));
                else{
                    GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.airport.title",r.designator(),
                            Component.translatable("sablehorizon.direction."+r.direction().getName()),r.length()).withStyle(ChatFormatting.GOLD));
                    GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.airport.pad",r.pad().toShortString()).withStyle(ChatFormatting.GRAY));
                }
            } else if (platform() == null) {
                GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.rail.mark_missing").withStyle(ChatFormatting.YELLOW));
            } else {
                GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.rail.mark_position", platform().track().toShortString(),
                        Component.translatable("sablehorizon.direction." + platform().direction().getName())).withStyle(ChatFormatting.GOLD));
                GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.rail.mark_limit", platform().limit()).withStyle(ChatFormatting.GRAY));
            }
            if(!registrationError.isEmpty())GoggleTooltip.add(tooltip,Component.literal(registrationError).withStyle(ChatFormatting.RED));
        } else GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.radar.usage").withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove").withStyle(ChatFormatting.GRAY));
        return true;
    }
}
