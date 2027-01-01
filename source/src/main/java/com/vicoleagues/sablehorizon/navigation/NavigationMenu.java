package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import com.vicoleagues.sablehorizon.airport.RunwaySurvey;
import com.vicoleagues.sablehorizon.airport.RunwayTraffic;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

public final class NavigationMenu extends AbstractContainerMenu {
    public static final int RADAR=0,STATION=1,SCHEDULE=2,COCKPIT=3,PAGE_SIZE=6;
    public static final int RENAME=1,ADD=2,REMOVE=3,UP=4,DOWN=5,WAIT=6,PAGE=7,CRUISE_HEIGHT=8,FLIGHT_SETTINGS=9,PID_SETTINGS=10,STATION_SETTINGS=11;
    public static final int SELECT_RECALL=12,RECALL=13,BACK_RECALL=14,STOP_SETTINGS=15,MODE=16,SURVEY=17,RUNWAY=18,CANCEL_SURVEY=19;
    public static final int PLATFORM_MARK=40,PLATFORM_FLIP=41,PLATFORM_SAVE=42,PLATFORM_CANCEL=43;
    public static final int RAIL_DRIVE=26,RAIL_SERVICE=27,RAIL_CONFIG=28;
    public static final int DISPATCH_OPEN=44,DISPATCH_CLOSE=45,DISPATCH=46;
    public static final int RADAR_FILTER=29, PLAN_OPEN=30, PLAN_EDIT=31, PLAN_CLOSE=32;
    private RailPlan plan;
    private int filter;
    private String focus="";
    private boolean dispatch;
    private final net.minecraft.world.level.block.entity.BlockEntity openedCab;
    public final int kind;
    public final BlockPos pos;
    public final InteractionHand hand;
    private final UUID item;
    private final Player viewer;
    private final net.minecraft.world.level.Level openedLevel;
    private int page;
    private UUID recallVehicle;
    private boolean braked;
    private long lastAction=Long.MIN_VALUE,lastBroadcast=Long.MIN_VALUE;
    private String error="";
    private String notice="";
    private com.vicoleagues.sablehorizon.airport.RunwayTraffic.Survey surface;
    public CompoundTag display=new CompoundTag();
    public NavigationMenu(int id,Inventory inventory,RegistryFriendlyByteBuf buffer) {
        this(id,inventory,buffer.readVarInt(),buffer.readBlockPos(),buffer.readEnum(InteractionHand.class),buffer.readUUID());
        var initial=buffer.readNbt(NbtAccounter.create(65536));display=initial instanceof CompoundTag compound?compound:new CompoundTag();
    }
    public NavigationMenu(int id,Inventory inventory,int kind,BlockPos pos,InteractionHand hand,UUID item) {
        super(NavigationMenus.MENU.get(),id);this.kind=kind;this.pos=pos.immutable();this.hand=hand;this.item=item;viewer=inventory.player;openedLevel=viewer.level();
        openedCab=(kind==COCKPIT || kind==STATION || kind==RADAR) && viewer instanceof ServerPlayer p ? NavigationAccess.entity(p.serverLevel(),pos) : null;
    }
    @Override public boolean stillValid(Player player) {
        if(!(player instanceof ServerPlayer server))return true;
        if(player.level()!=openedLevel)return false;
        if(kind==SCHEDULE)return item!=null&&player.getItemInHand(hand).is(CockpitContent.SCHEDULE.get())&&item.equals(NavigationRoute.itemId(player.getItemInHand(hand)));
        if(!NavigationAccess.inReach(server,server.serverLevel(),pos))return false;
        var entity=NavigationAccess.entity(server.serverLevel(),pos);
        if(kind==COCKPIT)return entity==openedCab && player.isAlive() && entity instanceof com.vicoleagues.sablehorizon.cockpit.CockpitControl
                &&entity.getBlockState().is(CockpitContent.CAB.get());
        return entity==openedCab && entity instanceof MachineInfoBlockEntity&&entity.getBlockState().is(kind==RADAR?CockpitContent.RADAR.get():CockpitContent.STATION.get());
    }
    @Override public void removed(Player player) {
        if (openedCab instanceof com.vicoleagues.sablehorizon.cockpit.CockpitControl control && control.tuning().railway())
            control.tuning().rail().release(this);
        super.removed(player);
    }
    @Override public ItemStack quickMoveStack(Player player,int slot) { return ItemStack.EMPTY; }
    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if(!(viewer instanceof ServerPlayer player)||!stillValid(player))return;
        long time=player.level().getGameTime();
        if(plan!=null)return;
        int interval = dispatch ? 6 : kind==COCKPIT && TransportMode.load(display)==TransportMode.RAIL ? 4 : 20;
        if(lastBroadcast!=Long.MIN_VALUE&&time-lastBroadcast<interval)return;
        refresh(player);lastBroadcast=time;
    }
    private void refresh(ServerPlayer player) {
        if(plan!=null){
            var snapshot=new CompoundTag();
            snapshot.put("Plan",plan.snapshot());snapshot.putString("Error",error);snapshot.putString("Notice",notice);
            snapshot.putBoolean("RailAvailable",true);TransportMode.RAIL.save(snapshot);
            display=snapshot;
            PacketDistributor.sendToPlayer(player,new NavigationNetwork.Snapshot(containerId,snapshot));
            return;
        }
        CompoundTag next;
        try { next=kind==RADAR&&recallVehicle!=null?recallSnapshot(player)
                :dispatch && kind==RADAR ? new CompoundTag() : snapshot(player,kind,pos,hand,page,error,filter); }
        catch(IllegalArgumentException|IllegalStateException failure) { next=new CompoundTag();next.putString("Error","界面数据暂不可用，请重新打开"); }
        if(kind==STATION && next.contains("Runway") && !next.getBoolean("Surveying") && TransportMode.load(next)==TransportMode.AIRPLANE){
            if(surface==null)surface=new com.vicoleagues.sablehorizon.airport.RunwayTraffic.Survey();
            surface.report(player.serverLevel(),next);
        }
        if(dispatch && kind==RADAR) {
            next.putString("Error",error);
            next.putString("Focus",focus);
            next.putBoolean("RailAvailable",com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable);
            TransportMode.RAIL.save(next);
        }
        next.putString("Notice",notice);
        if(dispatch && next.getBoolean("RailAvailable") && TransportMode.load(next)==TransportMode.RAIL) {
            try { com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.board(player,openedCab,next); }
            catch(IllegalArgumentException|IllegalStateException e) { next.putString("Error","sablehorizon.rail.stale"); }
        }
        if(!next.equals(display)) { display=next;PacketDistributor.sendToPlayer(player,new NavigationNetwork.Snapshot(containerId,next)); }
    }
    public void action(ServerPlayer player,int action,String text,int value,int row) {
        if(player!=viewer||!stillValid(player))return;
        boolean brakeCommand=kind==COCKPIT && (action==RAIL_DRIVE && value==0 || action==RAIL_SERVICE && value==RailSchedule.PAUSE);
        long tick=player.level().getGameTime();if(tick==lastAction && !(brakeCommand && !braked))return;
        if(tick!=lastAction)braked=false;
        if(brakeCommand)braked=true;
        lastAction=tick;
        try {
            error="";notice="";
            if(action==PLAN_OPEN) {
                if(plan!=null || dispatch || recallVehicle!=null || !display.getBoolean("RailAvailable")
                        || kind!=COCKPIT && kind!=RADAR)throw new IllegalStateException("sablehorizon.rail.stale");
                if(kind==RADAR) {
                    var list=display.getList("Rows",Tag.TAG_COMPOUND);
                    if(row<0 || row>=list.size() || text.isEmpty() || !text.equals(list.getCompound(row).getString("Vehicle"))
                            || TransportMode.load(list.getCompound(row))!=TransportMode.RAIL
                            || !list.getCompound(row).getBoolean("RailClaimed"))throw new IllegalStateException("sablehorizon.rail.stale");
                } else if(!text.isEmpty() || !display.getBoolean("RailMaster"))throw new IllegalStateException("sablehorizon.rail.standby");
                plan=com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.planner(player,openedCab,text);
                refresh(player);return;
            }
            if(plan!=null){
                if(action==PLAN_CLOSE || brakeCommand)plan=null;
                else if(action==PLAN_EDIT) {
                    if(plan.edit(player,text,value,row)){notice="sablehorizon.rail.plan_saved";plan=null;}
                    else if(value==RailPlan.COPY)notice="sablehorizon.rail.copied";
                }else throw new IllegalStateException("sablehorizon.rail.stale");
                if(!brakeCommand){refresh(player);return;}
            }
            if(action==DISPATCH_OPEN || action==DISPATCH_CLOSE || action==DISPATCH) {
                if(kind!=STATION && kind!=COCKPIT && kind!=RADAR || !player.isAlive() || player.isSpectator()
                        || !com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable)
                    throw new IllegalStateException("sablehorizon.rail.owner");
                if(action==DISPATCH) {
                    if(!dispatch || !display.contains("Dispatch") || !player.getAbilities().mayBuild
                            || !player.serverLevel().mayInteract(player,pos))throw new IllegalStateException("sablehorizon.rail.owner");
                    com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.order(player,openedCab,value,text,row,display.getCompound("Dispatch"));
                    notice="sablehorizon.rail.order_saved";
                } else {
                    if(kind==RADAR && action==DISPATCH_OPEN){
                        if(dispatch || recallVehicle!=null || !display.getBoolean("RailAvailable"))throw new IllegalStateException("sablehorizon.rail.stale");
                        focus="";
                        if(!text.isEmpty()){
                            var rows=display.getList("Rows",Tag.TAG_COMPOUND);
                            if(row<0 || row>=rows.size() || !rows.getCompound(row).getString("Vehicle").equals(text)
                                    || TransportMode.load(rows.getCompound(row))!=TransportMode.RAIL
                                    || !rows.getCompound(row).getBoolean("Scheduled"))throw new IllegalStateException("sablehorizon.rail.stale");
                            focus=text;
                        }
                    }
                    dispatch=action==DISPATCH_OPEN;
                }
                refresh(player);
                return;
            }
            if(action==RADAR_FILTER && kind==RADAR && !dispatch && recallVehicle==null && value>=0 && value<=3){
                filter=value;page=0;refresh(player);return;
            }
            if(action==PAGE) { page=Math.clamp(value,0,255);refresh(player);return; }
            if(kind==RADAR) {
                if(!player.getAbilities().mayBuild)throw new IllegalStateException("当前游戏模式不能召回载具");
                if(action==BACK_RECALL){recallVehicle=null;page=0;}
                else if(action==SELECT_RECALL&&recallVehicle==null){
                    var rows=display.getList("Rows",net.minecraft.nbt.Tag.TAG_COMPOUND);
                    if(row<0||row>=rows.size())throw new IllegalArgumentException("请先选择载具");
                    if(TransportMode.load(rows.getCompound(row))==TransportMode.RAIL)throw new IllegalStateException("sablehorizon.rail.rail_recall");
                    recallVehicle=UUID.fromString(rows.getCompound(row).getString("Vehicle"));page=0;
                }else if(action==RECALL&&recallVehicle!=null){
                    var rows=display.getList("Rows",net.minecraft.nbt.Tag.TAG_COMPOUND);
                    if(row<0||row>=rows.size())throw new IllegalArgumentException("请先选择目标站点");
                    int charged=VehicleRecall.recall(player,recallVehicle,UUID.fromString(rows.getCompound(row).getString("Station")));
                    notice=net.minecraft.network.chat.Component.translatable("sablehorizon.ui.recall_success",charged).getString();recallVehicle=null;page=0;
                }else throw new IllegalArgumentException("未知雷达操作");
            }
            else if(kind==COCKPIT) notice=CockpitManagement.edit(player,pos,action,text,value,row);
            else if(kind==STATION&&player.getAbilities().mayBuild
                    &&NavigationAccess.entity(player.serverLevel(),pos) instanceof MachineInfoBlockEntity info){
                if (action>=PLATFORM_MARK && action<=PLATFORM_CANCEL) {
                    notice = PlatformSurvey.action(player,info,action,text,value,row);
                    if (action==PLATFORM_MARK) return;
                }
                else if(action==MODE){info.changeMode(text);PlatformSurvey.cancel(player);notice="sablehorizon.ui.mode_saved";}
                else if(action==SURVEY){PlatformSurvey.cancel(player);RunwaySurvey.start(player,info);player.closeContainer();return;}
                else if(action==CANCEL_SURVEY){RunwaySurvey.cancel(player);notice="sablehorizon.airport.cancelled";}
                else if(action==RUNWAY){RunwaySurvey.save(player,info,text);notice="sablehorizon.airport.saved";}
                else if(action==RENAME)info.rename(text);
                else if(action==STATION_SETTINGS){
                    String[] fields=text.split(",",-1);
                    if(fields.length==1)info.configureStation(value,Double.parseDouble(text));
                    else if(fields.length==4)info.configureStation(new StationSettings(value,Double.parseDouble(fields[0]),Integer.parseInt(fields[1]),Integer.parseInt(fields[2]),Integer.parseInt(fields[3])));
                    else throw new IllegalArgumentException("请输入机头朝向与候机偏移");
                    notice="sablehorizon.ui.station_settings_saved";
                }
                else throw new IllegalArgumentException("未知站点操作");
            }
            else if(kind==SCHEDULE) editSchedule(player,action,text,value,row);
            else throw new IllegalArgumentException("该操作不适用于当前界面");
        } catch(IllegalArgumentException|IllegalStateException failure) { error=failure.getMessage()==null?"操作失败":failure.getMessage(); }
        refresh(player);
    }
    private CompoundTag recallSnapshot(ServerPlayer player){
        var data=NavigationData.get(player.serverLevel());String dimension=VehicleRecall.dimension(player,recallVehicle);
        var out=new CompoundTag();out.putString("Error",error);out.putBoolean("RecallSelection",true);
        var binding=data.bindings.get(recallVehicle);var contact=RadarContacts.get(player.server).contacts.get(recallVehicle);
        out.putString("RecallName",binding!=null?binding.vehicleName:contact.name);
        out.putInt("RecallCost",player.getAbilities().instabuild?0:VehicleRecall.cost(data,recallVehicle));
        var stations=data.stations.values().stream().filter(station->station.dimension().equals(dimension)&&station.settings().mode()==TransportMode.AIRSHIP)
                .sorted(Comparator.comparing(NavigationData.Station::name).thenComparing(station->station.id().toString())).toList();
        int current=Math.clamp(page,0,Math.max(0,(stations.size()-1)/PAGE_SIZE));out.putInt("Page",current);out.putInt("Total",stations.size());
        var rows=new ListTag();
        for(var station:stations.subList(current*PAGE_SIZE,Math.min(stations.size(),(current+1)*PAGE_SIZE))){
            var row=new CompoundTag();row.putString("Station",station.id().toString());row.putString("Name",station.name());
            row.putString("Position",station.target().toString());station.settings().save(row);rows.add(row);
        }
        out.put("Rows",rows);return out;
    }
    private void editSchedule(ServerPlayer player,int action,String text,int value,int row) {
        var stack=player.getItemInHand(hand);var oldRoute=NavigationRoute.fromItem(stack);var stops=new ArrayList<>(oldRoute.stops());
        // Legacy clients must not be able to overwrite the vehicle profile from an item.
        if(action==PID_SETTINGS||action==FLIGHT_SETTINGS||action==CRUISE_HEIGHT)
            throw new IllegalArgumentException("请在烈焰人驾驶室中设置航行参数");
        if(action==ADD) {
            var station=NavigationData.get(player.serverLevel()).stations.get(UUID.fromString(text));
            if(station==null||!station.dimension().equals(player.level().dimension().location().toString()))throw new IllegalArgumentException("站点不存在或不在当前维度");
            if (value!=1) PlatformSurvey.checkStop(player,station);
            stops.add(value==1 ? new NavigationRoute.Stop(station.id(),0,true,false,null,null)
                    : new NavigationRoute.Stop(station.id(),100));
        } else {
            if(row<0||row>=stops.size())throw new IllegalArgumentException("请先选择有效站序");
            switch(action) {
                case REMOVE -> stops.remove(row);
                case UP,DOWN -> { int other=row+(action==UP?-1:1);if(other<0||other>=stops.size())throw new IllegalArgumentException("已到列表边界");java.util.Collections.swap(stops,row,other); }
                case WAIT -> { if(value<0||value>600)throw new IllegalArgumentException("停站时间为 0–600 秒");stops.set(row,stops.get(row).withWait(value*20)); }
                case STOP_SETTINGS -> {
                    String[] fields=text.split(",",-1);if(fields.length!=2||value<0||value>600)throw new IllegalArgumentException("无效航段设置");
                    if(!fields[0].matches("true|false")||!fields[1].matches("true|false"))throw new IllegalArgumentException("无效停站类型");
                    boolean waypoint=Boolean.parseBoolean(fields[0]);
                    stops.set(row,new NavigationRoute.Stop(stops.get(row).station(),waypoint?0:value*20,waypoint,!waypoint&&Boolean.parseBoolean(fields[1]),
                            stops.get(row).height(),stops.get(row).speed()));
                    notice="sablehorizon.ui.stop_saved";
                }
                default -> throw new IllegalArgumentException("未知时刻表操作");
            }
        }
        var edited=action==ADD||action==STOP_SETTINGS?ModeRules.editedRoute(NavigationData.get(player.serverLevel()),oldRoute,stops):oldRoute.withStops(stops);
        NavigationRoute.toItem(stack,edited);player.getInventory().setChanged();player.inventoryMenu.broadcastChanges();
    }
    public static CompoundTag snapshot(ServerPlayer player,int kind,BlockPos pos,InteractionHand hand,int requestedPage,String error) {
        return snapshot(player,kind,pos,hand,requestedPage,error,0);
    }
    private static CompoundTag snapshot(ServerPlayer player,int kind,BlockPos pos,InteractionHand hand,int requestedPage,String error,int filter) {
        var data=NavigationData.get(player.serverLevel());var out=new CompoundTag();
        out.putString("Error",error.length()>128?error.substring(0,128):error);
        if(kind==COCKPIT) {
            var cockpit = CockpitManagement.snapshot(player,pos);
            cockpit.putString("Error", out.getString("Error"));
            return cockpit;
        }
        if(kind==STATION) {
            if(NavigationAccess.entity(player.serverLevel(),pos) instanceof MachineInfoBlockEntity info) {
                var station=info.station();out.putString("Name",station.name());out.putString("Station",station.id().toString());out.putString("Target",station.target().toString());
                station.settings().save(out);
                if(station.settings().mode()==TransportMode.AIRPLANE){
                    RunwaySurvey.describe(player,station,out);
                    RunwayTraffic.describeStands(player.serverLevel(),data,station,out);
                }
                if (station.settings().mode()==TransportMode.RAIL) PlatformSurvey.describe(player,info,out);
                out.putBoolean("Editable",player.getAbilities().mayBuild);
                out.putBoolean("RailAvailable",com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable);
            }
            return out;
        }
        if(kind==SCHEDULE) {
            var stops=NavigationRoute.fromItem(player.getItemInHand(hand));var routeRows=new ListTag();
            for(var stop:stops.stops()) { var row=stop.save();row.remove("Height");row.remove("Speed");row.putString("Station",stop.station().toString());var station=data.stations.get(stop.station());row.putString("Name",station==null?"<站点已删除>":station.name());if(station!=null)station.settings().mode().save(row);row.putInt("Wait",stop.waitTicks()/20);routeRows.add(row); }
            try {
                var mode=ModeRules.routeMode(data,stops.stops());
                if(mode!=null)mode.save(out);
                var plan=NavigationRoute.fromItem(player.getItemInHand(hand),data);
                var dimension=player.level().dimension().location().toString();
                out.putBoolean("Valid",mode==TransportMode.RAIL ? RailSchedule.valid(data,dimension,plan) : data.valid(dimension,plan));
            } catch (IllegalArgumentException mixed) {
                if(error.isEmpty())out.putString("Error",mixed.getMessage());
            }
            out.put("Route",routeRows);
            var stations=data.stations.values().stream().filter(s->s.dimension().equals(player.level().dimension().location().toString())).sorted(Comparator.comparing(NavigationData.Station::name).thenComparing(s->s.id().toString())).toList();
            int page=Math.clamp(requestedPage,0,Math.max(0,(stations.size()-1)/PAGE_SIZE));out.putInt("Page",page);out.putInt("Total",stations.size());
            var rows=new ListTag();
            for(var station:stations.subList(page*PAGE_SIZE,Math.min(stations.size(),(page+1)*PAGE_SIZE))) {
                var row=new CompoundTag();row.putString("Station",station.id().toString());row.putString("Name",station.name());row.putString("Position",station.pos().toShortString());station.settings().save(row);rows.add(row);
            }
            out.put("Rows",rows);return out;
        }
        var radar=RadarContacts.get(player.server);
        radar.sample(player.serverLevel());
        var fleet=com.vicoleagues.sablehorizon.compat.RailIntegration.hooks.traffic(player.serverLevel(),false);
        if(com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable)radar.group(player.serverLevel(),fleet);
        var members=new java.util.HashSet<UUID>();
        var allRows=new ArrayList<CompoundTag>();
        for(var t:fleet){members.addAll(t.members());allRows.add(t.report());}
        out.putBoolean("RailAvailable",com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable);
        out.putInt("Filter",filter);
        for(var b:List.copyOf(data.bindings.values())) {
            if(members.contains(b.vehicle))continue;
            var row=new CompoundTag();row.putString("Vehicle",b.vehicle.toString());row.putString("Name",b.vehicleName);row.putString("Dimension",b.dimension);
            row.putString("State",b.status);if(b.airline==null && b.queueSince!=Long.MAX_VALUE)row.putInt("QueueRank",BerthManager.rank(data,b));row.putString("Fault",b.fault.length()>128?b.fault.substring(0,128):b.fault);
            row.putDouble("X",b.x);row.putDouble("Y",b.y);row.putDouble("Z",b.z);row.putDouble("Error",b.error);
            row.putInt("CruiseY",b.route.cruiseHeight(b.next));
            row.putDouble("MaxSpeed",b.route.maxSpeed(b.next));row.putDouble("MaxAcceleration",b.route.maxAcceleration());
            var stop=b.route.stops().get(b.next);var station=data.stations.get(stop.station());row.putString("Next",station==null?"<站点已删除>":station.name());
            if(station!=null)station.settings().save(row);
            if(b.airline!=null){TransportMode.AIRPLANE.save(row);b.airline.describe(row,data,b);}
            else TransportMode.AIRSHIP.save(row);
            var level=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(b.dimension)));
            var sub=level==null?null:SubLevelContainer.getContainer(level).getSubLevel(b.vehicle);
            row.putBoolean("Retained",sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub&&com.vicoleagues.sablehorizon.server.RetentionManager.shouldRetain(serverSub));
            row.putInt("RecallCost",player.getAbilities().instabuild?0:VehicleRecall.cost(data,b.vehicle));allRows.add(row);
        }
        for(var contact:radar.contacts.values())if(!data.bindings.containsKey(contact.id) && !members.contains(contact.id)){
            if(contact.railRoot!=null && !contact.id.equals(contact.railRoot) && radar.contacts.containsKey(contact.railRoot))continue;
            var row=new CompoundTag();row.putString("Vehicle",contact.id.toString());row.putString("Name",contact.name);row.putString("Dimension",contact.dimension);
            row.putString("State","NO_FLIGHT");row.putString("Next","—");row.putDouble("X",contact.x);row.putDouble("Y",contact.y);row.putDouble("Z",contact.z);
            if(contact.railRoot!=null){
                TransportMode.RAIL.save(row);
                row.putString("State","last_seen");row.putInt("Cars",contact.cars);
            } else {
                var body=SubLevelContainer.getContainer(player.serverLevel()).getSubLevel(contact.id);
                if(body instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel sub){
                    try {
                        if(NavigationService.cockpit(sub) instanceof com.vicoleagues.sablehorizon.cockpit.CockpitControl control)
                            control.tuning().mode().save(row);
                    }catch(IllegalStateException ignored){}
                }
                row.putInt("RecallCost",player.getAbilities().instabuild?0:5);
            }
            allRows.add(row);
        }
        if(filter!=0)allRows.removeIf(t->!t.contains(TransportMode.KEY) || TransportMode.load(t).ordinal()+1!=filter);
        int page=Math.clamp(requestedPage,0,Math.max(0,(allRows.size()-1)/PAGE_SIZE));out.putInt("Page",page);out.putInt("Total",allRows.size());
        var rows=new ListTag();rows.addAll(allRows.subList(page*PAGE_SIZE,Math.min(allRows.size(),(page+1)*PAGE_SIZE)));
        out.put("Rows",rows);return out;
    }
}
