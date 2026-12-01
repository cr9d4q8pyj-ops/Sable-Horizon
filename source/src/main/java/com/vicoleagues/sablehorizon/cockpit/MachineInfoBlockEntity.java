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

public final class MachineInfoBlockEntity extends BlockEntity implements IHaveGoggleInformation {
    private UUID stationId=UUID.randomUUID();
    private String stationName="";
    private StationSettings settings=StationSettings.DEFAULT;
    private String registrationError="";
    private boolean flagRaised;
    private long flagChanged=Long.MIN_VALUE,pulseUntil=Long.MIN_VALUE,flagHoldUntil=Long.MIN_VALUE;
    public MachineInfoBlockEntity(BlockPos pos, BlockState state) { super(CockpitContent.INFO_ENTITY.get(), pos, state); }
    public NavigationData.Station station() {
        if(!(level instanceof ServerLevel server)||!getBlockState().is(CockpitContent.STATION.get()))throw new IllegalStateException("不是载具站点");
        if(NavigationAccess.subAt(server,worldPosition)!=null)throw new IllegalStateException("站点需放置在静止地形上");
        UUID previousId=stationId;String previousName=stationName;var previousSettings=settings;
        var data=NavigationData.get(server);String dimension=server.dimension().location().toString();
        var existing=data.stations.get(stationId);
        if(existing!=null&&(!existing.pos().equals(worldPosition)||!existing.dimension().equals(dimension))) { stationId=UUID.randomUUID();existing=null; }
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
        var next=new StationSettings(height,yaw);var old=station();
        var changed=new NavigationData.Station(old.id(),old.dimension(),old.pos(),old.name(),next);
        var data=NavigationData.get((ServerLevel)level);
        for(var binding:data.bindings.values())if(!binding.stopped()&&binding.dimension.equals(old.dimension())
                &&binding.route.stops().stream().anyMatch(stop->stop.station().equals(old.id()))
                &&binding.route.cruiseHeight()<changed.target().y())
            throw new IllegalArgumentException("停靠点高于已有航线巡航高度，请先提高巡航高度并重新绑定");
        data.station(changed);settings=next;setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public void serverTick() {
        if(!(level instanceof ServerLevel server)||!getBlockState().is(CockpitContent.STATION.get()))return;
        if(getBlockState().getValue(VehicleStationBlock.POWERED)&&level.getGameTime()>=pulseUntil)VehicleStationBlock.power(server,worldPosition,false);
        if((level.getGameTime()+worldPosition.asLong())%5==0) {
            boolean docked=NavigationData.get(server).bindings.values().stream().anyMatch(b->!b.paused&&!b.stopped()
                    &&b.dimension.equals(server.dimension().location().toString())&&b.status.equals("AT_STATION")
                    &&b.route.stops().get(b.next).station().equals(stationId));
            setFlag(docked||level.getGameTime()<flagHoldUntil);
        }
        if((level.getGameTime()+worldPosition.asLong())%20!=0)return;
        try { station();registrationError=""; }
        catch(IllegalArgumentException|IllegalStateException failure) { registrationError=failure.getMessage(); }
    }
    public void vehicleArrived(UUID expectedStation) {
        if(!(level instanceof ServerLevel server)||!getBlockState().is(CockpitContent.STATION.get())||!stationId.equals(expectedStation))return;
        flagHoldUntil=level.getGameTime()+20;setFlag(true);setChanged();
        if(!getBlockState().getValue(VehicleStationBlock.POWERED)) {
            pulseUntil=level.getGameTime()+VehicleStationBlock.PULSE_TICKS;
            VehicleStationBlock.power(server,worldPosition,true);setChanged();
        }
    }
    private void setFlag(boolean raised) {
        if(flagRaised==raised)return;
        flagRaised=raised;flagChanged=level.getGameTime();setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    public boolean flagRaised(){return flagRaised;}
    public long flagChanged(){return flagChanged;}
    public void removeStation() {
        if(level instanceof ServerLevel server&&getBlockState().is(CockpitContent.STATION.get()))NavigationData.get(server).removeStation(stationId);
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.saveAdditional(tag,registries);tag.putUUID("HorizonStation",stationId);tag.putString("StationName",stationName);
        settings.save(tag);
        tag.putBoolean("FlagRaised",flagRaised);tag.putLong("FlagChanged",flagChanged);tag.putLong("PulseUntil",pulseUntil);tag.putLong("FlagHoldUntil",flagHoldUntil);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.loadAdditional(tag,registries);if(tag.hasUUID("HorizonStation"))stationId=tag.getUUID("HorizonStation");
        stationName=tag.getString("StationName");
        try{settings=StationSettings.load(tag);}catch(IllegalArgumentException invalid){settings=StationSettings.DEFAULT;}
        if(stationName.length()>48||stationName.chars().anyMatch(c->Character.isISOControl(c)||c=='§'))stationName="";
        flagRaised=tag.getBoolean("FlagRaised");flagChanged=tag.contains("FlagChanged")?tag.getLong("FlagChanged"):Long.MIN_VALUE;
        pulseUntil=tag.contains("PulseUntil")?tag.getLong("PulseUntil"):Long.MIN_VALUE;
        flagHoldUntil=tag.contains("FlagHoldUntil")?tag.getLong("FlagHoldUntil"):Long.MIN_VALUE;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        GoggleTooltip.add(tooltip,Component.translatable(getBlockState().getBlock().getDescriptionId()).withStyle(ChatFormatting.GOLD));
        if(getBlockState().is(CockpitContent.STATION.get())) {
            GoggleTooltip.add(tooltip,Component.literal(stationName.isBlank()?"未命名站点":stationName).withStyle(ChatFormatting.GRAY));
            GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.station.dock_height",settings.height()).withStyle(ChatFormatting.GRAY));
            GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.station.dock_heading",settings.yaw()).withStyle(ChatFormatting.GRAY));
            if(!registrationError.isEmpty())GoggleTooltip.add(tooltip,Component.literal(registrationError).withStyle(ChatFormatting.RED));
        } else GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.radar.usage").withStyle(ChatFormatting.GRAY));
        GoggleTooltip.add(tooltip,Component.translatable("sablehorizon.goggles.wrench_remove").withStyle(ChatFormatting.GRAY));
        return true;
    }
}
