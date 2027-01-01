package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.airport.FlightOrder;
import com.vicoleagues.sablehorizon.airport.Runway;
import com.vicoleagues.sablehorizon.client.ponder.HorizonPonderPlugin;
import net.createmod.ponder.foundation.PonderIndex;
import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import com.vicoleagues.sablehorizon.navigation.FlightLimits;
import com.vicoleagues.sablehorizon.navigation.NavigationMenus;
import com.vicoleagues.sablehorizon.navigation.NavigationNetwork;
import com.vicoleagues.sablehorizon.navigation.NavigationPidSettings;
import com.vicoleagues.sablehorizon.navigation.RailSchedule;
import com.vicoleagues.sablehorizon.navigation.StationSettings;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client-only widgets. All displayed records and edits come from the active server menu. */
public final class NavigationScreen extends AbstractContainerScreen<NavigationMenu> {
    private EditBox name,wait,cruise,speed,acceleration,dockHeight,dockYaw,holdX,holdY,holdZ;
    private boolean flightSettings,pidSettings,stopSettings,stopWaypoint,stopSignal;
    private boolean recallSelection,planeRoute;
    private int shownWait=-1, leg=-1, revision;
    private boolean editable;
    private String legId="";
    private final List<Button> stationButtons=new java.util.ArrayList<>();
    private TransportMode shownMode;
    private static String modeLabel(CompoundTag row) {
        return row.contains(TransportMode.KEY) ? "["+Component.translatable("sablehorizon.mode."+TransportMode.load(row).id).getString()+"] " : "";
    }
    private void modeBar() {
        int w=(imageWidth-40)/3;
        for (var mode:TransportMode.values()) {
            boolean selected=shownMode==mode;
            boolean missing=mode==TransportMode.RAIL && !menu.display.getBoolean("RailAvailable");
            var label=Component.translatable("sablehorizon.mode."+mode.id);
            if (selected) label.withStyle(net.minecraft.ChatFormatting.AQUA);
            var button=Button.builder(label,b->send(NavigationMenu.MODE,mode.id,0,0))
                    .bounds(leftPos+16+mode.ordinal()*(w+4),topPos+31,w,17).build();
            button.active=!selected && !missing && menu.display.getBoolean("Editable");
            String hint=mode!=TransportMode.AIRSHIP && menu.kind==NavigationMenu.STATION?mode.id+"_station":mode.id+"_hint";
            button.setTooltip(Tooltip.create(Component.translatable("sablehorizon.mode."+(missing?"missing":hint))));
            addRenderableWidget(button);
        }
    }
    private final Button[] railButtons = new Button[7];
    private RailDispatchDesk dispatch;
    private RailPanel railway;
    private Button radarPlan,cabPlan,quickStart;
    private void planPage(){
        if(menu.kind==NavigationMenu.COCKPIT)send(NavigationMenu.PLAN_OPEN,"",0,0);
        else for(int i=0;i<rows().size();i++)if(rows().getCompound(i).getString("Vehicle").equals(trainDetail)){
            send(NavigationMenu.PLAN_OPEN,trainDetail,0,i);return;
        }
    }
    private void setup(){
        railway=new RailSetup(menu,font,this::send,()->{railway=null;refreshPanel();});
        refreshPanel();
    }
    private void dispatchPage(boolean open, boolean settings) {
        if(open)dispatch=new RailDispatchDesk(menu, font, this::send, ()->dispatchPage(false,false),
                settings ? serviceRow : -1, settings);
        else dispatch=null;
        RailDispatchDesk.subscribe(this::send,open);
        clearWidgets();init();
    }
    private void dispatchButton(boolean besideService) {
        addButton("sablehorizon.dispatch.title",imageWidth-(besideService?224:114),4,84,
                ()->dispatchPage(true,false));
    }
    private String trainDetail="";
    private int radarFilter=-1;
    private Button radarDesk;
    private CompoundTag detailRow(){
        for(var raw:rows())if(((CompoundTag)raw).getString("Vehicle").equals(trainDetail))return (CompoundTag)raw;
        return new CompoundTag();
    }
    private void refreshPanel(){setFocused(null);clearWidgets();init();}
    private void enterDispatch(){
        for(int i=0;i<rows().size();i++)if(rows().getCompound(i).getString("Vehicle").equals(trainDetail)){
            dispatch=new RailDispatchDesk(menu,font,this::send,()->dispatchPage(false,false),-1,false);
            send(NavigationMenu.DISPATCH_OPEN,trainDetail,0,i);
            refreshPanel();
            return;
        }
    }
    private void openFleetRow(int index) {
        if(index>=rows().size())return;
        var row=rows().getCompound(index);
        if(!recallSelection && TransportMode.load(row)==TransportMode.RAIL) {
            trainDetail=row.getString("Vehicle");
            refreshPanel();
        }else send(recallSelection?NavigationMenu.RECALL:NavigationMenu.SELECT_RECALL,"",0,index);
    }
    private void initFleet() {
        recallSelection=menu.display.getBoolean("RecallSelection");
        radarFilter=menu.display.getInt("Filter");
        if(!trainDetail.isEmpty()){
            addButton("sablehorizon.dispatch.back",imageWidth-116,4,86,()->{trainDetail="";refreshPanel();});
            radarPlan=addButton("sablehorizon.rail.route_map",imageWidth-240,imageHeight-40,109,this::planPage);
            radarPlan.active=detailRow().getBoolean("RailClaimed");
            radarDesk=addButton("sablehorizon.dispatch.title",imageWidth-126,imageHeight-40,111,this::enterDispatch);
            radarDesk.active=detailRow().getBoolean("Scheduled") && menu.display.getBoolean("RailAvailable");
            return;
        }
        if(!recallSelection){
            String[] tabs={"sablehorizon.rail.fleet_all","sablehorizon.mode.airship","sablehorizon.mode.airplane","sablehorizon.rail.fleet_train"};
            int size=Math.min(78,(imageWidth-116)/4);
            for(int i=0;i<4;i++){
                int filter=i;
                addButton(tabs[i],imageWidth-28-(4-i)*size,4,size-3,()->send(NavigationMenu.RADAR_FILTER,"",filter,0)).active=i!=radarFilter;
            }
        }
        int radarHeight=Math.max(20,(imageHeight-96)/6);
        for(int i=0;i<NavigationMenu.PAGE_SIZE;i++){
            final int row=i;
            recallButtons.add(addButton("sablehorizon.ui.recall",imageWidth-84,55+i*radarHeight,72,()->openFleetRow(row)));
        }
        updateFleet();
        if(recallSelection)addButton("sablehorizon.ui.recall_back",12,imageHeight-34,100,()->send(NavigationMenu.BACK_RECALL,"",0,0));
        else if(menu.display.getBoolean("RailAvailable"))addButton("sablehorizon.dispatch.title",12,imageHeight-34,104,()->{trainDetail="";dispatchPage(true,false);});
        pageButtons(imageWidth-128,imageHeight-34);
    }
    private void updateFleet(){
        if(!trainDetail.isEmpty()){
            if(radarPlan!=null)radarPlan.active=detailRow().getBoolean("RailClaimed");
            if(radarDesk!=null)radarDesk.active=detailRow().getBoolean("Scheduled")&&menu.display.getBoolean("RailAvailable");
            return;
        }
        for(int i=0;i<recallButtons.size();i++){
            var button=recallButtons.get(i);var row=rows().getCompound(i);
            button.visible=i<rows().size();
            button.active=button.visible && (recallSelection || TransportMode.load(row)!=TransportMode.AIRPLANE);
            button.setMessage(Component.translatable(recallSelection?"sablehorizon.ui.recall_here":
                    TransportMode.load(row)==TransportMode.RAIL?"sablehorizon.rail.fleet_details":"sablehorizon.ui.recall"));
        }
    }
    private void drawTrain(GuiGraphics g){
        var d=detailRow();int w=imageWidth-30;
        if(d.isEmpty()){text(g,rail("fleet_wait"),17,60,w,0xffffd58b);return;}
        g.fill(leftPos+12,topPos+35,leftPos+imageWidth-12,topPos+98,0xff10282a);
        text(g,d.getString("Name")+"  ·  "+rail("fleet_"+d.getString("State")),19,42,w-12,0xffffd58b);
        text(g,rail("radar_stats",d.getInt("Cars"),String.format(Locale.ROOT,"%.2f",d.getDouble("Speed")),d.getString("Next")),19,58,w-12,0xff93edd3);
        int cars=d.getInt("Cars");
        int[] flags=d.getIntArray("CarFlags");
        RailPanel.cars(g,leftPos+21,topPos+74,w-24,flags.length==cars?flags:new int[Math.clamp(cars,0,32)],-1);
        text(g,rail("fleet_count",cars,d.getInt("Cabs")),16,106,w,0xffffd58b);
        text(g,rail("fleet_axles",d.getInt("Bogeys"),d.getInt("Selected"),d.getInt("Axles")),16,121,w,0xffd7e1de);
        text(g,String.format(Locale.ROOT,"X %.1f   Y %.1f   Z %.1f   ·   ",d.getDouble("X"),d.getDouble("Y"),d.getDouble("Z"))+d.getString("Dimension"),16,136,w,0xffb2d6e3);
        if(imageHeight>214)text(g,d.getString("Members"),16,151,w,0xffe4d6bc);
        if(imageHeight>=255 && d.contains("RailCruise"))text(g,rail("fleet_targets",(d.getBoolean("RailUnlimited")?"MAX ":"")+RailPanel.one(d.getDouble("RailCruise")),
                RailPanel.one(d.getDouble("RailLegSpeed")),d.getInt("RailCommand")),16,168,w,0xff93edd3);
        if(!d.getString("Fault").isEmpty())text(g,Component.translatable(d.getString("Fault")).getString(),16,imageHeight-55,w,0xffffae7d);
    }
    private boolean servicePage;
    private int serviceRow=-1, confirmService;
    private String serviceRevision="";
    private final List<Button> serviceButtons=new java.util.ArrayList<>();
    private static String rail(String key,Object... args) {
        return Component.translatable("sablehorizon.rail."+key,args).getString();
    }
    private boolean railDesk() {
        return menu.kind==NavigationMenu.COCKPIT && shownMode==TransportMode.RAIL && menu.display.getBoolean("RailAvailable");
    }
    private int railRow() { return Math.min(imageHeight-73,158); }

    private ListTag serviceRows(){return menu.display.getList("RailStops",Tag.TAG_COMPOUND);}
    private void railTab(boolean open){
        servicePage=open;serviceRow=-1;confirmService=0;
        clearWidgets();init();
    }
    private void serviceCommand(int action){
        if(action==RailSchedule.REMOVE || action==RailSchedule.CLEAR_LEG){
            if(confirmService!=action){confirmService=action;return;}
        }
        send(NavigationMenu.RAIL_SERVICE,serviceRevision,action,
                action==RailSchedule.CLEAR_LEG?serviceRow:menu.display.getInt("RailNext"));
        confirmService=0;
    }
    private void initService(){
        int span=(imageWidth-28)/3;
        for(int i=0;i<6;i++){
            int slot=i;
            serviceButtons.add(addButton("sablehorizon.rail.service",16+(i%3)*span,imageHeight-63+i/3*23,span-4,
                ()->{ if(slot==4)dispatchPage(true,true);else serviceCommand(operation(slot)); }));
        }
        for(int i=0;i<2;i++){
            int step=i==0?-1:1;
            addRenderableWidget(Button.builder(Component.literal(step<0?"‹":"›"),b->{
                if(!serviceRows().isEmpty())serviceRow=Math.floorMod(serviceRow+step,serviceRows().size());
                confirmService=0;
            }).bounds(leftPos+(i==0?16:imageWidth-38),topPos+58,22,20).build());
        }
        refreshService();
    }
    private int operation(int slot){
        var d=menu.display;
        return switch(slot){
            case 0 -> d.getBoolean("RailAuto")?RailSchedule.PAUSE:RailSchedule.START;
            case 1 -> d.getBoolean("RailRecording")?RailSchedule.ACCEPT:RailSchedule.RECORD;
            case 2 -> d.getBoolean("RailRecording")?RailSchedule.CANCEL:RailSchedule.CLEAR_LEG;
            case 3 -> RailSchedule.PAUSE;
            case 4 -> 0;
            default -> RailSchedule.REMOVE;
        };
    }
    private void refreshService(){
        var d=menu.display;
        if(serviceRows().isEmpty() || serviceButtons.size()!=6)return;
        if(serviceRow<0 || serviceRow>=serviceRows().size())serviceRow=d.getInt("RailNext");
        var selected=serviceRows().getCompound(serviceRow);
        boolean editable=d.getBoolean("Editable") && !d.getBoolean("RailBusy");
        boolean stopped=editable && !d.getBoolean("RailAuto") && d.getInt("RailNotch")==0 && d.getDouble("RailSpeed")<.045;
        for(int i=0;i<6;i++){
            var b=serviceButtons.get(i);
            int action=operation(i);
            b.visible=!(i==3 && d.getBoolean("RailAuto"));
            if(i==4){
                b.active=true;
                b.setMessage(Component.translatable("sablehorizon.dispatch.service_settings"));
                continue;
            }
            b.active=switch(action) {
                case RailSchedule.START -> stopped && d.getBoolean("RailReady") && !d.getBoolean("RailRecording");
                case RailSchedule.PAUSE -> d.getBoolean("Editable");
                case RailSchedule.RECORD -> stopped && d.getBoolean("RailArrived") && serviceRows().size()>1;
                case RailSchedule.ACCEPT -> stopped && d.getBoolean("RailReview") && d.getBoolean("RailArrived");
                case RailSchedule.CLEAR_LEG -> stopped && selected.contains("Tape");
                case RailSchedule.REMOVE -> stopped && !d.getBoolean("RailRecording");
                default -> stopped;
            };
            b.setMessage(action==0?Component.empty():Component.translatable("sablehorizon.rail."+(i==3?"stop_now":confirmService==action?"confirm":"op"+action)));
            if(action!=0)b.setTooltip(Tooltip.create(Component.translatable("sablehorizon.rail.help"+action)));
        }
    }
    private void drawService(GuiGraphics g){
        var d=menu.display;var stops=serviceRows();
        if(stops.isEmpty())return;
        int i=Math.clamp(serviceRow,0,stops.size()-1),w=imageWidth-32;
        var selected=stops.getCompound(i);
        var prior=stops.getCompound(Math.floorMod(i-1,stops.size()));
        int accent=0xffffd589;
        String via=stops.size()==1?rail("single"):prior.getString("Name")+"  →  ";
        text(g,(i+1)+" / "+stops.size()+"    "+via+selected.getString("Name"),46,64,w-60,accent);
        g.fill(leftPos+16,topPos+83,leftPos+imageWidth-16,topPos+imageHeight-69,0xff15252a);
        String line=selected.contains("Tape")?rail(selected.getBoolean("Mapped")?"mapped":"taught",selected.getString("Tape")):rail("pathfinding");
        if(selected.contains("LegSpeed"))line+="  ·  "+RailPanel.one(selected.getInt("LegSpeed")/10.)+" m/s";
        text(g,line+"   ·   "+selected.getInt("Wait")+" s"+(selected.getBoolean("Signal")?" + RS":""),23,90,w-14,0xff9ae0d3);
        text(g,RailHud.service(d),23,106,w-14,0xfffbefd8);
        text(g,RailHud.track(d),23,122,w-14,0xffd1c7ac);
        if(imageHeight>=220)text(g,RailHud.warning(d),23,138,w-14,0xffffaa78);
        if(imageHeight>=242)text(g,d.getBoolean("RailRecording")?rail("capture",d.getString("RailCapture")):rail("teach_hint"),23,155,w-14,0xffa9bfc5);
        if(imageHeight>=265)text(g,rail("return_hint"),23,175,w-14,0xffa9bfc5);
        if(imageHeight>=285)text(g,rail("apply_hint"),23,193,w-14,0xffa9bfc5);
    }

    private void initRailDesk() {
        int width=(imageWidth-28)/3;
        addButton("sablehorizon.rail.cab_overview",16,53,width-4,this::setup);
        cabPlan=addButton("sablehorizon.rail.route_map",16+width,53,width-4,this::planPage);
        quickStart=addButton("sablehorizon.rail.op1",16+2*width,53,width-4,()->{
            if(!menu.display.getBoolean("RailMaster"))setup();
            else if(menu.display.contains("RailRevision"))serviceCommand(menu.display.getBoolean("RailAuto")?RailSchedule.PAUSE:RailSchedule.START);
            else planPage();
        });
        int spacing=(imageWidth-28)/7;
        for(int i=0;i<7;i++) {
            int value=i-3;
            var label=Component.translatable("sablehorizon.rail.notch"+i);
            var button=Button.builder(label,b->send(NavigationMenu.RAIL_DRIVE,"",value,0))
                    .bounds(leftPos+16+i*spacing,topPos+railRow(),spacing-4,20).build();
            button.setTooltip(Tooltip.create(Component.translatable("sablehorizon.rail."+
                    (value==0?"stop":value>0?"forward":"reverse"),new int[]{0,6,10,14}[Math.abs(value)])));
            railButtons[i]=addRenderableWidget(button);
        }
        updateRailDesk();
    }
    private void updateRailDesk() {
        var d=menu.display;
        if(cabPlan!=null)cabPlan.active=d.getBoolean("RailMaster");
        if(quickStart!=null){
            boolean master=d.getBoolean("RailMaster"),scheduled=d.contains("RailRevision");
            quickStart.setMessage(Component.translatable("sablehorizon.rail."+(!master?d.getInt("RailCabs")>1?"change_cab":"cab_assign":
                    !scheduled?"first_plan":d.getBoolean("RailAuto")?"op2":"op1")));
            quickStart.active=d.getBoolean("Editable") && (!master?d.getBoolean("RailCanClaim"):!scheduled ||
                    d.getBoolean("RailAuto") || d.getBoolean("RailReady") && !d.getBoolean("RailRecording") && d.getDouble("RailSpeed")<=.045);
        }
        for(int i=0;i<7;i++)if(railButtons[i]!=null){
            boolean current=d.getInt("RailNotch")==i-3;
            var button=railButtons[i];
            button.active=d.getBoolean("Editable") && (i==3?d.getBoolean("RailClaimed"):d.getBoolean("RailReady"));
            var label=Component.translatable("sablehorizon.rail.notch"+i);
            if(current)label.withStyle(i==3?net.minecraft.ChatFormatting.GOLD:net.minecraft.ChatFormatting.AQUA);
            button.setMessage(label);
            if(d.getBoolean("RailCustom") && i!=3){
                double fraction=Math.abs(i-3)==1?.33:Math.abs(i-3)==2?.66:1;
                button.setTooltip(Tooltip.create(Component.translatable("sablehorizon.rail.notch_tip",
                        RailPanel.one(fraction*d.getDouble("RailCruise")))));
            }
        }
    }
    private void drawRailDesk(GuiGraphics g) {
        var d=menu.display;
        int y=railRow(), w=imageWidth-32, x=leftPos+16;
        g.fill(x,topPos+79,x+w,topPos+y-7,0xff17262b);
        int cars=d.getInt("RailCars"), gears=d.getInt("RailBogeys"), selected=d.getInt("RailSelected");
        int axles=d.getInt("RailAxles"), powered=d.getInt("RailPowered");
        int spread=w/2;
        text(g,rail("formation",cars,selected,gears),23,86,spread-12,0xffffd58b);
        text(g,rail("axles",axles,gears*2,powered),23+spread,86,spread-12,
                axles>0 && axles==gears*2 ? 0xff90e4cd:0xffff9983);
        int notch=d.getInt("RailNotch");
        var number=String.format(java.util.Locale.ROOT,"%.2f",d.getDouble("RailSpeed"));
        text(g,rail("speed",number),23,103,spread-12,0xffeeeeee);
        String motion=rail(notch==0 ? d.getDouble("RailSpeed")>.05?"braking":"parked":notch<0?"backward":"running");
        text(g,motion+"  ·  "+d.getString("Name"),23+spread,103,spread-12,0xffefc680);
        if(y>=139){
            int length=w-16, bar=topPos+119;
            g.fill(x+8,bar,x+8+length,bar+4,0xff435056);
            int fill=(int)(length*Math.clamp(d.getDouble("RailSpeed")/Math.max(1,d.getDouble("RailCruise")),0,1));
            g.fill(x+8,bar,x+8+fill,bar+4,notch<0?0xffe6ac67:0xff65d3bb);
            for(int i=1;i<16;i++)g.fill(x+8+length*i/16,bar,x+9+length*i/16,bar+4,0xff17262b);
        }
        if(y>=155)text(g,d.contains("RailRevision")?RailHud.service(d):rail("scale"),23,132,w-14,0xffb4c9c3);
        String issue=d.getString("RailIssue");
        if(!d.getBoolean("Editable"))issue="sablehorizon.rail.owner";
        else if(d.getBoolean("RailBusy"))issue="sablehorizon.rail.busy";
        var line=issue.isEmpty()?(d.contains("RailRevision")?RailHud.track(d):rail("instructions")):Component.translatable(issue).getString();
        text(g,line,16,y+28,w,issue.isEmpty()?0xff89e4c2:0xffffcb81);
        if(imageHeight>=y+72 && d.contains("RailProfile"))text(g,RailHud.limits(d),16,y+44,w,RailHud.riskColor(d));
        if(d.contains("RailRevision")){
            if(imageHeight>=y+108)text(g,RailHud.warning(d),16,y+76,w,0xffffcb81);
            if(imageHeight>=y+90)text(g,rail("service_hint"),16,y+60,w,0xffdfe4dd);
            return;
        }
        if(imageHeight>=y+72 && !d.contains("RailProfile"))text(g,rail("link"),16,y+44,w,0xffdfe4dd);
        if(imageHeight>=y+90)text(g,rail("directions"),16,y+60,w,0xffb0c1c4);
        if(imageHeight>=y+108)text(g,rail("exit"),16,y+76,w,0xffb0c1c4);
    }

    private EditBox railLimit;
    private String markId;
    private int markRevision;
    private boolean marking;
    private RailPlatform previewMark;
    private RailPlatform platformMark() {
        var data=menu.display;
        String key=data.getBoolean("Marking") ? "PlatformDraft" : RailPlatform.KEY;
        return data.contains(key) ? RailPlatform.load(data.getCompound(key)) : null;
    }
    private void markAction(int action) {
        send(action, markId, railLimit.getValue().isEmpty() ? 0 : Integer.parseInt(railLimit.getValue()), markRevision);
    }
    private void initPlatform() {
        var d=menu.display;
        markId=d.getString("Station");
        markRevision=d.getInt("PlatformRevision");
        marking=d.getBoolean("Marking");
        previewMark=platformMark();
        int w=imageWidth-32;
        int third=(w-8)/3;
        railLimit=new EditBox(font,leftPos+imageWidth-66,topPos+111,48,17,Component.translatable("sablehorizon.rail.mark_speed"));
        railLimit.setFilter(v -> v.matches("[0-9]{0,2}"));
        railLimit.setValue(Integer.toString(previewMark==null ? 8 : previewMark.limit()));
        railLimit.setEditable(d.getBoolean("Editable") && previewMark!=null);
        addRenderableWidget(railLimit);
        addButton("sablehorizon.rail.mark_begin",16,137,third,()->markAction(NavigationMenu.PLATFORM_MARK)).active=d.getBoolean("Editable");
        addButton("sablehorizon.rail.mark_flip",20+third,137,third,()->markAction(NavigationMenu.PLATFORM_FLIP)).active=d.getBoolean("Editable") && previewMark!=null;
        addButton("sablehorizon.rail.mark_save",24+third*2,137,third,()->markAction(NavigationMenu.PLATFORM_SAVE)).active=d.getBoolean("Editable") && previewMark!=null;
        if (marking) addButton("sablehorizon.rail.mark_cancel",imageWidth-16-third,163,third,()->markAction(NavigationMenu.PLATFORM_CANCEL));
    }
    private void drawPlatform(GuiGraphics g) {
        int w=imageWidth-32;
        var d=menu.display;
        g.fill(leftPos+16,topPos+80,leftPos+imageWidth-16,topPos+107,0xff172125);
        String label=rail(marking ? "mark_draft" : "mark_bound");
        if (previewMark==null) label=rail("mark_missing");
        else label+="   "+rail("mark_position",previewMark.track().toShortString(),
                Component.translatable("sablehorizon.direction."+previewMark.direction().getName()))+"   ·   "+rail("mark_"+previewMark.side(menu.pos));
        text(g,label,22,89,w-12,marking?0xffffcd78:0xff8be2c4);
        text(g,rail("mark_speed"),16,116,w-60,0xfff3dcaf);
        boolean on=d.getBoolean("RailSignal");
        String status=on ? rail("mark_arrived") : d.getBoolean("Reserved") ? rail("mark_reserved", d.getInt("Stable")) : rail("mark_off");
        text(g,status,16,169,marking?w*2/3-6:w,on?0xff89e2bd:0xffbbccd0);
        if (imageHeight>=236) g.drawWordWrap(font,Component.translatable("sablehorizon.rail.mark_hint"),
                leftPos+16,topPos+191,w,0xffe1ddd4);
        if (imageHeight>=270) g.drawWordWrap(font,Component.translatable("sablehorizon.rail.mark_help"),
                leftPos+16,topPos+226,w,0xffafc3ca);
    }

    private RunwayEditor runwayEditor;
    public Runway previewRunway(){return runwayEditor==null?null:runwayEditor.preview();}
    private static String airport(String key,Object... args){
        return Component.translatable("sablehorizon.airport."+key,args).getString();
    }
    private void preview(GuiGraphics g) {
        int x=leftPos+16, y=topPos+84;
        g.fill(x,y,leftPos+imageWidth-16,y+64,0xff303d43);
        g.fill(x,y,x+2,y+64,0xffd9ae65);
        boolean thrustTest=shownMode==TransportMode.AIRPLANE && menu.kind==NavigationMenu.COCKPIT;
        if(thrustTest && menu.display.getBoolean("Airline")){
            var d=menu.display;
            text(g,d.getString("Airfield")+" · "+airport("runway",d.getString("RunwayNumber")),26,94,imageWidth-52,0xffffcf80);
            text(g,AirlineText.state(d),26,112,imageWidth-52,0xff84e5c8);
            text(g,airport("legs",d.getInt("Legs")),26,130,imageWidth-52,0xffc1d5db);
            if(imageHeight>=221)flightReport(g);
            return;
        }
        text(g,Component.translatable(thrustTest?"sablehorizon.mode.thrust_test":"sablehorizon.mode.preview").getString(),26,96,imageWidth-52,0xffffcf80);
        boolean missing=shownMode==TransportMode.RAIL&&!menu.display.getBoolean("RailAvailable");
        String hint=missing?"missing":shownMode.id+(menu.kind==NavigationMenu.STATION?"_station":"_hint");
        g.drawWordWrap(font,Component.translatable("sablehorizon.mode."+hint),x+10,y+30,imageWidth-52,0xffe2d5b7);
        if(thrustTest && imageHeight>=221)flightReport(g);
    }
    private void flightReport(GuiGraphics g){
        var d=menu.display;
        int width=imageWidth-52;
        String state;
        if(!d.getBoolean("Assembled"))state="unbuilt";
        else if(d.getInt("WrongWay")>0)state="alignment";
        else if(d.getInt("Rotate")==0)state="no_lift";
        else if(d.getInt("Ailerons")==0 || d.getInt("Elevators")==0 || d.getInt("Rudders")==0)state="missing_surfaces";
        else if(d.getInt("Gear")==0)state="no_gear";
        else if(d.getInt("Detected")==0)state="no_engine";
        else if(d.getInt("ExternalGear")>0 && d.getInt("Gear")-d.getInt("ExternalGear")<3)state="external";
        else state="estimate";
        text(g,Component.translatable("sablehorizon.flight.parts",d.getInt("Wings"),d.getInt("Ailerons"),
                d.getInt("Elevators"),d.getInt("Rudders"),d.getInt("ExternalGear")>0?
                        Component.translatable("sablehorizon.gear.count",d.getInt("Gear")-d.getInt("ExternalGear"),d.getInt("ExternalGear")):
                        Component.literal(Integer.toString(d.getInt("Gear")))).getString(),26,162,width,0xffc5dcdf);
        String status=Component.translatable("sablehorizon.flight."+state,d.getInt("Rotate")/10.0).getString();
        g.drawWordWrap(font,Component.literal(status),leftPos+26,topPos+180,width,state.equals("estimate")?0xff85dfc1:0xffffba76);
        if(imageHeight>=256)g.drawWordWrap(font,Component.translatable("sablehorizon.flight.manual"),
                leftPos+26,topPos+214,width,0xffbccdd1);
    }
    private final java.util.List<Button> recallButtons=new java.util.ArrayList<>();
    private String pidSource="";
    private final EditBox[][] pidInputs=new EditBox[NavigationPidSettings.LOOP_COUNT][NavigationPidSettings.TERM_COUNT];
    private static final String[] PID_LOOPS={"altitude","speed","heading","tilt"};
    private static final String[] PID_TERMS={"p","d"};
    private static final int ROUTE_TOP=80;
    private int selectedStop,routeOffset,rowHeight;
    public NavigationScreen(NavigationMenu menu,Inventory inventory,Component title) { super(menu,inventory,title);imageWidth=520;imageHeight=290; }
    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        boolean expanded=dispatch!=null || railway!=null;
        imageWidth=Math.min(expanded?604:520,width-12);
        imageHeight=Math.min(expanded?338:290,height-12);
        super.init();
        runwayEditor=null;railLimit=null;
        recallButtons.clear();stationButtons.clear();shownWait=-1;
        if(railway!=null){
            railway.init(leftPos,topPos,imageWidth,imageHeight,this::addRenderableWidget);
            return;
        }
        if(menu.kind==NavigationMenu.STATION||menu.kind==NavigationMenu.COCKPIT){
            shownMode=TransportMode.load(menu.display);
            if(shownMode!=TransportMode.AIRSHIP)pidSettings=false;
            if(shownMode==TransportMode.RAIL)flightSettings=false;
            if(dispatch==null && !pidSettings && !flightSettings)modeBar();
        }
        rowHeight=Math.max(12,Math.min(20,(imageHeight-156)/6));
        var close=addRenderableWidget(Button.builder(Component.literal("×"),button->onClose()).bounds(leftPos+imageWidth-23,topPos+5,18,18).build());
        if(dispatch!=null){
            dispatch.init(leftPos,topPos,imageWidth,imageHeight,this::addRenderableWidget,()->setFocused(null));
            return;
        }
        if(menu.kind==NavigationMenu.STATION) {
            name=new EditBox(font,leftPos+16,topPos+54,imageWidth-132,18,Component.translatable("sablehorizon.ui.station_name"));
            name.setMaxLength(48);name.setValue(menu.display.getString("Name"));addRenderableWidget(name);
            addButton("sablehorizon.ui.save",imageWidth-108,53,92,()->send(NavigationMenu.RENAME,name.getValue(),0,0));
            if(shownMode==TransportMode.AIRPLANE){
                var controls=children().stream().filter(widget->widget!=close && widget instanceof AbstractWidget)
                        .map(AbstractWidget.class::cast).toList();
                runwayEditor=new RunwayEditor(menu,font,leftPos,topPos,imageWidth,imageHeight,controls,
                        this::addRenderableWidget,()->setFocused(null),(action,text)->send(action,text,0,0));
                return;
            }
            if(shownMode==TransportMode.RAIL && menu.display.getBoolean("RailAvailable")){
                initPlatform();
                if(!marking && previewMark!=null)dispatchButton(false);
            }
            if(shownMode!=TransportMode.AIRSHIP)return;
            dockHeight=new EditBox(font,leftPos+128,topPos+78,84,18,Component.translatable("sablehorizon.ui.dock_height"));
            dockHeight.setMaxLength(3);dockHeight.setFilter(value->value.matches("[0-9]{0,3}"));
            dockHeight.setValue(Integer.toString(menu.display.getInt("DockHeight")));addRenderableWidget(dockHeight);
            dockYaw=new EditBox(font,leftPos+128,topPos+106,84,18,Component.translatable("sablehorizon.ui.dock_yaw"));
            dockYaw.setMaxLength(7);dockYaw.setFilter(value->value.matches("[0-9]{0,3}(\\.[0-9]{0,3})?"));
            dockYaw.setValue(String.format(Locale.ROOT,"%.3f",menu.display.getDouble("DockYaw")));
            dockYaw.setTooltip(Tooltip.create(Component.translatable("sablehorizon.ui.dock_yaw_hint")));addRenderableWidget(dockYaw);
            String[] directions={"north","east","south","west"};int[] yaws={180,270,0,90};
            for(int i=0;i<directions.length;i++){
                int yaw=yaws[i];
                addButton("sablehorizon.direction."+directions[i],16+i*54,136,48,()->dockYaw.setValue(Integer.toString(yaw)));
            }
            holdX=integerInput(16,176,70,"sablehorizon.ui.hold_x",Integer.toString(menu.display.getInt("HoldX")));
            holdY=integerInput(116,176,70,"sablehorizon.ui.hold_y",Integer.toString(menu.display.getInt("HoldY")));
            holdZ=integerInput(216,176,70,"sablehorizon.ui.hold_z",Integer.toString(menu.display.getInt("HoldZ")));
            addButton("sablehorizon.ui.save_station_settings",16,Math.min(202,imageHeight-35),136,()->{
                try{
                    new StationSettings(Integer.parseInt(dockHeight.getValue()),Double.parseDouble(dockYaw.getValue()),Integer.parseInt(holdX.getValue()),Integer.parseInt(holdY.getValue()),Integer.parseInt(holdZ.getValue()));
                    send(NavigationMenu.STATION_SETTINGS,dockYaw.getValue()+","+holdX.getValue()+","+holdY.getValue()+","+holdZ.getValue(),Integer.parseInt(dockHeight.getValue()),0);
                }catch(IllegalArgumentException invalid){menu.display.putString("Notice","");menu.display.putString("Error",Component.translatable("sablehorizon.ui.invalid_station_settings").getString());}
            });return;
        }
        if(menu.kind==NavigationMenu.COCKPIT) {
            editable=menu.display.getBoolean("Editable");
            planeRoute=shownMode==TransportMode.AIRPLANE;
            if(pidSettings || flightSettings){
                addButton("sablehorizon.ui.cockpit_back",imageWidth-130,4,100,()->{
                    pidSettings=flightSettings=false;leg=-1;clearWidgets();init();
                });
                if(pidSettings)initPidSettings();else initFlightSettings();
                return;
            }
            serviceButtons.clear();
            serviceRevision=menu.display.getString("RailRevision");
            if(!railDesk() || serviceRevision.isEmpty())servicePage=false;
            if(railDesk()){
                dispatchButton(!serviceRevision.isEmpty());
                if(!serviceRevision.isEmpty())addButton(servicePage?"sablehorizon.ui.cockpit_back":"sablehorizon.rail.service",
                        imageWidth-136,4,106,()->railTab(!servicePage));
                if(servicePage){initService();return;}
                initRailDesk();return;
            }
            if(shownMode!=TransportMode.RAIL){
                addButton("sablehorizon.ui.flight_settings",imageWidth-130,4,100,()->{
                    flightSettings=true;leg=-1;clearWidgets();init();
                });
                if(!planeRoute)addButton("sablehorizon.ui.pid_settings",imageWidth-209,4,74,()->{
                    pidSettings=true;clearWidgets();init();
                });
            }
            name=new EditBox(font,leftPos+16,topPos+54,imageWidth-132,18,Component.translatable("sablehorizon.ui.vehicle_name"));
            name.setMaxLength(48);name.setValue(menu.display.getString("Name"));addRenderableWidget(name);
            name.setEditable(menu.display.getBoolean("Editable")&&menu.display.getBoolean("Assembled"));
            addButton("sablehorizon.ui.save",imageWidth-108,53,92,()->send(NavigationMenu.RENAME,name.getValue(),0,0)).active=
                    menu.display.getBoolean("Editable")&&menu.display.getBoolean("Assembled");
            return;
        }
        if(menu.kind==NavigationMenu.RADAR){initFleet();return;}
        planeRoute=TransportMode.load(menu.display)==TransportMode.AIRPLANE;
        if(stopSettings){
            addButton("sablehorizon.ui.back_route",imageWidth-130,4,100,()->{stopSettings=false;clearWidgets();init();});
            initStopSettings();return;
        }
        for(int i=0;i<NavigationMenu.PAGE_SIZE;i++) {
            final int row=i;
            stationButtons.add(addRenderableWidget(Button.builder(Component.literal("+"),button->{
                var stations=rows();if(row<stations.size())send(NavigationMenu.ADD,stations.getCompound(row).getString("Station"),hasShiftDown()?1:0,0);
            }).tooltip(Tooltip.create(Component.translatable("sablehorizon.mode.add"))).bounds(leftPos+imageWidth-28,topPos+ROUTE_TOP+i*rowHeight,17,rowHeight-1).build()));
        }
        int controls=ROUTE_TOP+rowHeight*6+5;
        addButton("sablehorizon.ui.up",12,controls,34,()->{if(selectedStop>0){send(NavigationMenu.UP,"",0,selectedStop);selectedStop--;}});
        addButton("sablehorizon.ui.down",50,controls,34,()->{if(selectedStop+1<route().size()){send(NavigationMenu.DOWN,"",0,selectedStop);selectedStop++;}});
        addButton("sablehorizon.ui.remove",88,controls,44,()->send(NavigationMenu.REMOVE,"",0,selectedStop));
        wait=new EditBox(font,leftPos+142,topPos+controls+1,44,18,Component.translatable("sablehorizon.ui.wait"));
        wait.setMaxLength(3);wait.setFilter(value->value.isEmpty()||value.matches("[0-9]{1,3}"));addRenderableWidget(wait);
        refreshStops();
        addButton("sablehorizon.ui.set_wait",192,controls,104,()->{
            try { send(NavigationMenu.WAIT,"",Integer.parseInt(wait.getValue()),selectedStop); } catch(NumberFormatException ignored) {}
        });
        addButton("sablehorizon.ui.stop_settings",12,controls+23,164,()->{
            if(!route().isEmpty()){stopSettings=true;clearWidgets();init();}
        });
        addRenderableWidget(Button.builder(Component.literal("<"),button->{routeOffset=Math.max(0,routeOffset-6);selectedStop=routeOffset;}).bounds(leftPos+12,topPos+imageHeight-34,22,18).build());
        addRenderableWidget(Button.builder(Component.literal(">"),button->{if(routeOffset+6<route().size()){routeOffset+=6;selectedStop=routeOffset;}}).bounds(leftPos+38,topPos+imageHeight-34,22,18).build());
        pageButtons(imageWidth-128,imageHeight-34);
    }
    private EditBox integerInput(int x,int y,int width,String key,String value){
        var input=new EditBox(font,leftPos+x,topPos+y,width,18,Component.translatable(key));
        input.setMaxLength(6);input.setFilter(text->text.matches("-?[0-9]{0,5}"));input.setValue(value);addRenderableWidget(input);return input;
    }
    private void initStopSettings(){
        selectedStop=Math.clamp(selectedStop,0,Math.max(0,route().size()-1));var row=route().getCompound(selectedStop);
        stopWaypoint=row.getBoolean("Waypoint");stopSignal=row.getBoolean("WaitForSignal");
        addRenderableWidget(Button.builder(Component.translatable(stopWaypoint?"sablehorizon.ui.waypoint":"sablehorizon.ui.dock_stop"),button->{
            stopWaypoint=!stopWaypoint;button.setMessage(Component.translatable(stopWaypoint?"sablehorizon.ui.waypoint":"sablehorizon.ui.dock_stop"));
        }).bounds(leftPos+16,topPos+52,150,20).build());
        addRenderableWidget(Button.builder(Component.translatable(stopSignal?"sablehorizon.ui.signal_on":"sablehorizon.ui.signal_off"),button->{
            stopSignal=!stopSignal;button.setMessage(Component.translatable(stopSignal?"sablehorizon.ui.signal_on":"sablehorizon.ui.signal_off"));
        }).bounds(leftPos+174,topPos+52,Math.min(220,imageWidth-190),20).build());
        wait=integerInput(164,84,90,"sablehorizon.ui.wait",Integer.toString(row.getInt("Wait")));
        addButton("sablehorizon.ui.save",16,124,128,()->{
            try{
                int seconds=Integer.parseInt(wait.getValue());
                send(NavigationMenu.STOP_SETTINGS,stopWaypoint+","+stopSignal,seconds,selectedStop);
            }catch(NumberFormatException invalid){menu.display.putString("Error",Component.translatable("sablehorizon.ui.invalid_number").getString());}
        });
    }
    private void drawStopSettings(GuiGraphics graphics){
        text(graphics,(selectedStop+1)+". "+route().getCompound(selectedStop).getString("Name"),16,34,imageWidth-32,0xffddbf79);
        text(graphics,Component.translatable("sablehorizon.ui.wait").getString(),16,89,140,0xffe2d5b7);
        graphics.drawWordWrap(font,Component.translatable("sablehorizon.ui.stop_hint"),leftPos+16,topPos+159,imageWidth-32,0xff86d6bb);
        if(imageHeight>=219)text(graphics,Component.translatable("sablehorizon.ui.rebind_hint").getString(),16,191,imageWidth-32,0xffaaaaaa);
    }
    private int pidInputStart(){return Math.min(164,imageWidth/3);}
    private int pidCellWidth(){return (imageWidth-pidInputStart()-20)/NavigationPidSettings.TERM_COUNT;}
    private int pidRowSpacing(){return Math.min(34,Math.max(20,(imageHeight-146)/NavigationPidSettings.LOOP_COUNT));}
    private int pidSaveY(){return 64+pidRowSpacing()*NavigationPidSettings.LOOP_COUNT+6;}
    private void initPidSettings(){
        pidSource=currentPidSource();
        var settings=NavigationPidSettings.load(menu.display.getCompound("Pid"));
        for(int row=0;row<NavigationPidSettings.LOOP_COUNT;row++){
            for(int term=0;term<NavigationPidSettings.TERM_COUNT;term++){
                var input=new EditBox(font,leftPos+pidInputStart()+term*pidCellWidth(),topPos+64+row*pidRowSpacing(),pidCellWidth()-8,18,
                        Component.translatable("sablehorizon.ui.pid."+PID_LOOPS[row]).append(" ").append(Component.translatable("sablehorizon.ui.pid."+PID_TERMS[term])));
                input.setMaxLength(7);input.setFilter(value->value.matches("[0-9]{0,3}(\\.[0-9]{0,3})?"));
                input.setTooltip(Tooltip.create(Component.translatable("sablehorizon.ui.pid."+PID_TERMS[term]+"_hint")));
                input.setEditable(editable);pidInputs[row][term]=input;addRenderableWidget(input);
            }
        }
        fillPidInputs(settings);
        addButton("sablehorizon.ui.pid_save",16,pidSaveY(),100,()->{
            var values=new java.util.StringJoiner(",");
            for(var row:pidInputs)for(var input:row)values.add(input.getValue());
            try{
                NavigationPidSettings.parse(values.toString());
                send(NavigationMenu.PID_SETTINGS,values.toString(),0,0);
            }catch(IllegalArgumentException invalid){
                menu.display.putString("Notice","");
                menu.display.putString("Error",Component.translatable("sablehorizon.ui.pid_invalid").getString());
            }
        }).active=editable;
        addButton("sablehorizon.ui.pid_defaults",124,pidSaveY(),100,()->{
            fillPidInputs(NavigationPidSettings.DEFAULT);
            menu.display.putString("Error","");menu.display.putString("Notice","sablehorizon.ui.pid_defaults_pending");
        }).active=editable;
    }
    private void fillPidInputs(NavigationPidSettings settings){
        for(int row=0;row<NavigationPidSettings.LOOP_COUNT;row++){
            var gains=settings.loop(row);double[] values={gains.p(),gains.d()};
            for(int term=0;term<NavigationPidSettings.TERM_COUNT;term++)pidInputs[row][term].setValue(String.format(Locale.ROOT,"%.3f",values[term]));
        }
    }
    private void refreshStops(){
        var stops=route();
        selectedStop=Math.clamp(selectedStop,0,Math.max(0,stops.size()-1));
        var row=stops.getCompound(selectedStop);
        for(int i=0;i<stationButtons.size();i++)stationButtons.get(i).visible=i<rows().size();
        boolean editable=!stops.isEmpty() && !row.getBoolean("Waypoint");
        wait.setEditable(editable);
        int seconds=stops.isEmpty()?5:row.getInt("Wait");
        if(seconds!=shownWait){
            shownWait=seconds;
            wait.setValue(Integer.toString(seconds));
        }
    }
    private String currentPidSource(){return menu.display.getString("PidSource");}
    @Override protected void containerTick(){
        super.containerTick();
        if(menu.display.contains("Plan") != (railway instanceof RailPlannerPanel)){
            railway=menu.display.contains("Plan")?new RailPlannerPanel(menu,font,this::send,
                    ()->send(NavigationMenu.PLAN_CLOSE,"",0,0)):null;
            refreshPanel();return;
        }
        if(railway!=null){
            if(!menu.display.getBoolean("RailAvailable") || TransportMode.load(menu.display)!=TransportMode.RAIL){
                railway=null;refreshPanel();
            }else railway.tick();
            return;
        }
        if(dispatch!=null){
            if(menu.kind!=NavigationMenu.RADAR && TransportMode.load(menu.display)!=TransportMode.RAIL || !menu.display.getBoolean("RailAvailable"))
                dispatchPage(false,false);
            else dispatch.tick();
            return;
        }
        if(shownMode!=null && (shownMode!=TransportMode.load(menu.display) ||
                runwayEditor!=null && runwayEditor.changed() || railLimit!=null && (markRevision!=menu.display.getInt("PlatformRevision")
                || marking!=menu.display.getBoolean("Marking") || !java.util.Objects.equals(previewMark,platformMark())))) {
            clearWidgets();init();
        }
        if(railDesk()){
            if(!serviceRevision.equals(menu.display.getString("RailRevision")))railTab(servicePage);
            if(servicePage)refreshService();else updateRailDesk();
        }
        if(menu.kind==NavigationMenu.SCHEDULE && planeRoute!=(TransportMode.load(menu.display)==TransportMode.AIRPLANE)){
            clearWidgets();init();
        }
        if(menu.kind==NavigationMenu.SCHEDULE && !stationButtons.isEmpty())refreshStops();
        if(menu.kind==NavigationMenu.COCKPIT && (editable!=menu.display.getBoolean("Editable")
                || flightSettings && revision!=menu.display.getInt("RouteRevision"))){
            // A successful write advances the revision as well. Keep the selected
            // leg only when the same station still occupies that exact row.
            if(leg>=0 && (leg>=route().size() || !legId.equals(route().getCompound(leg).getString("Station"))))leg=-1;
            clearWidgets();init();
        }
        if(menu.kind==NavigationMenu.RADAR){
            if(recallSelection!=menu.display.getBoolean("RecallSelection") || radarFilter!=menu.display.getInt("Filter"))refreshPanel();
            updateFleet();
        }
        if(pidSettings&&!pidSource.equals(currentPidSource())){
            pidSource=currentPidSource();
            fillPidInputs(NavigationPidSettings.load(menu.display.getCompound("Pid")));
        }
    }
    private Button addButton(String key,int x,int y,int w,Runnable action) {
        return addRenderableWidget(Button.builder(Component.translatable(key),button->action.run()).bounds(leftPos+x,topPos+y,w,20).build());
    }
    private void pageButtons(int x,int y) {
        addRenderableWidget(Button.builder(Component.literal("<"),button->send(NavigationMenu.PAGE,"",Math.max(0,menu.display.getInt("Page")-1),0)).bounds(leftPos+x,topPos+y,22,18).build());
        addRenderableWidget(Button.builder(Component.literal(">"),button->send(NavigationMenu.PAGE,"",menu.display.getInt("Page")+1,0)).bounds(leftPos+x+96,topPos+y,22,18).build());
    }
    private ListTag rows(){return menu.display.getList("Rows",Tag.TAG_COMPOUND);}
    private ListTag route(){return menu.display.getList("Route",Tag.TAG_COMPOUND);}
    private void send(int action,String text,int value,int row) { PacketDistributor.sendToServer(new NavigationNetwork.Action(menu.containerId,action,text,value,row)); }
    @Override protected void renderBg(GuiGraphics graphics,float partial,int mouseX,int mouseY) {
        graphics.fill(leftPos,topPos,leftPos+imageWidth,topPos+imageHeight,0xff252e33);
        graphics.fill(leftPos+2,topPos+2,leftPos+imageWidth-2,topPos+28,0xff836336);
        if(railway!=null){railway.draw(graphics,mouseX,mouseY);return;}
        if(dispatch!=null)dispatch.draw(graphics,mouseX,mouseY);
        else if(runwayEditor!=null)runwayEditor.draw(graphics,mouseX,mouseY);
        else if(flightSettings)drawFlightSettings(graphics);
        else if(railDesk() && servicePage)drawService(graphics);
        else if(railLimit!=null)drawPlatform(graphics);
        else if(railDesk())drawRailDesk(graphics);
        else if(shownMode!=null && shownMode!=TransportMode.AIRSHIP)preview(graphics);
        else if(menu.kind==NavigationMenu.STATION) {
            text(graphics,Component.translatable("sablehorizon.ui.dock_height").getString(),16,83,108,0xffe2d5b7);
            text(graphics,Component.translatable("sablehorizon.ui.dock_yaw").getString(),16,111,108,0xffe2d5b7);
            if(imageHeight>=268)text(graphics,Component.translatable("sablehorizon.ui.dock_height_hint").getString(),16,232,imageWidth-32,0xff86d6bb);
            if(imageHeight>=268)text(graphics,Component.translatable("sablehorizon.ui.dock_yaw_hint").getString(),16,244,imageWidth-32,0xffaaaaaa);
            String[] holdKeys={"hold_x","hold_y","hold_z"};for(int i=0;i<3;i++)text(graphics,Component.translatable("sablehorizon.ui."+holdKeys[i]).getString(),16+i*100,162,96,0xffddbf79);
        } else if(menu.kind==NavigationMenu.COCKPIT){if(pidSettings)drawPidSettings(graphics);else drawCockpit(graphics);} else if(menu.kind==NavigationMenu.RADAR) drawRadar(graphics); else if(stopSettings)drawStopSettings(graphics);else drawSchedule(graphics);
        if(runwayEditor!=null && runwayEditor.editingGuides())return;
        if(!menu.display.getString("Error").isEmpty())text(graphics,Component.translatable(menu.display.getString("Error")).getString(),12,imageHeight-13,imageWidth-24,0xffff8c7c);
        else text(graphics,Component.translatable(menu.display.getString("Notice")).getString(),12,imageHeight-13,imageWidth-24,0xff86d6bb);
        if(dispatch==null && (menu.kind==NavigationMenu.RADAR && trainDetail.isEmpty() || menu.kind==NavigationMenu.SCHEDULE&&!stopSettings)) {
            String pages=(menu.display.getInt("Page")+1)+" / "+Math.max(1,(menu.display.getInt("Total")+5)/6);
            text(graphics,pages,imageWidth-99,imageHeight-29,62,0xffeeeeee);
        }
    }
    private void drawPidSettings(GuiGraphics graphics){
        text(graphics,Component.translatable("sablehorizon.ui.pid_range").getString(),16,36,imageWidth-32,0xff86d6bb);
        for(int term=0;term<NavigationPidSettings.TERM_COUNT;term++)text(graphics,
                Component.translatable("sablehorizon.ui.pid."+PID_TERMS[term]).getString(),pidInputStart()+term*pidCellWidth(),51,pidCellWidth()-8,0xffddbf79);
        for(int row=0;row<NavigationPidSettings.LOOP_COUNT;row++)text(graphics,
                Component.translatable("sablehorizon.ui.pid."+PID_LOOPS[row]).getString(),16,69+row*pidRowSpacing(),pidInputStart()-24,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.pid_source."+currentPidSource()).getString(),16,pidSaveY()+28,imageWidth-32,0xff86d6bb);
        text(graphics,Component.translatable("sablehorizon.ui.cockpit_pd_hint").getString(),16,pidSaveY()+40,imageWidth-32,0xffaaaaaa);
    }
    private void drawCockpit(GuiGraphics graphics) {
        var data=menu.display;

        if(!data.getBoolean("Assembled")) {
            text(graphics,Component.translatable("sablehorizon.ui.not_assembled").getString(),16,84,imageWidth-32,0xffddbf79);
            return;
        }
        String state = data.getBoolean("Available")?data.getString("State"):"CONTROL_UNAVAILABLE";
        String[] lines = {
            Component.translatable("sablehorizon.ui.cockpit_position",String.format(Locale.ROOT,"%.1f, %.1f, %.1f",data.getDouble("X"),data.getDouble("Y"),data.getDouble("Z"))).getString(),
            Component.translatable("sablehorizon.ui.cockpit_speed",data.contains("Speed")?String.format(Locale.ROOT,"%.2f",data.getDouble("Speed")):"—").getString(),
            Component.translatable("sablehorizon.ui.cockpit_phase",Component.translatable("sablehorizon.navigation.state."+state)).getString(),
            Component.translatable("sablehorizon.ui.cockpit_next",data.getString("Next").isEmpty()?"—":data.getString("Next")).getString(),
            Component.translatable("sablehorizon.ui.cockpit_engines",data.getInt("Detected"),data.getInt("Controlled"),data.getInt("Busy")).getString(),
            Component.translatable("sablehorizon.ui.cockpit_error",data.contains("ErrorDistance")?String.format(Locale.ROOT,"%.3f",data.getDouble("ErrorDistance")):"—").getString(),
            Component.translatable("sablehorizon.ui.cockpit_cruise",data.contains("NextCruiseY")?Integer.toString(data.getInt("NextCruiseY")):"—").getString(),
            data.getString("Vehicle")
        };
        int spacing=Math.max(12,Math.min(18,(imageHeight-116)/lines.length));
        for(int i=0;i<lines.length;i++)text(graphics,lines[i],16,80+i*spacing,imageWidth-32,0xffe2d5b7);
        if(!data.getString("Fault").isEmpty())text(graphics,data.getString("Fault"),16,imageHeight-34,imageWidth-32,0xffff8c7c);
    }
    private static String ui(String key,Object... args){
        return Component.translatable("sablehorizon.ui."+key,args).getString();
    }
    private void changeLeg(int target){
        leg=target;
        clearWidgets();init();
    }
    private int fieldX(){return Math.min(182,imageWidth-145);}
    private EditBox rate(int y,String key,CompoundTag data,String field){
        var box=new EditBox(font,leftPos+fieldX(),topPos+y,89,18,Component.translatable("sablehorizon.ui."+key));
        box.setMaxLength(24);
        boolean speedField=key.equals("max_speed");
        box.setFilter(value->value.matches("[0-9]{0,4}([.][0-9]*)?") || speedField && "MAX".startsWith(value.toUpperCase(Locale.ROOT)));
        if(data.contains(field))box.setValue(FlightLimits.display(data.getDouble(field)));
        box.setEditable(editable);addRenderableWidget(box);return box;
    }
    private void initFlightSettings(){
        revision=menu.display.getInt("RouteRevision");
        leg=Math.clamp(leg,-1,route().size()-1);
        boolean segment=leg>=0;
        var d=segment?route().getCompound(leg):menu.display;
        legId=segment?d.getString("Station"):"";
        if(!route().isEmpty()){
            addButton("sablehorizon.ui.defaults_tab",14,36,Math.min(106,imageWidth/4),()->changeLeg(-1)).active=segment;
            addRenderableWidget(Button.builder(Component.literal("<"),b->changeLeg(leg-1))
                    .bounds(leftPos+imageWidth-67,topPos+36,22,20).build()).active=segment;
            addRenderableWidget(Button.builder(Component.literal(">"),b->changeLeg(leg+1))
                    .bounds(leftPos+imageWidth-41,topPos+36,22,20).build()).active=leg+1<route().size();
        }
        String h=segment?"Height":"CruiseY";
        boolean blank=!d.contains(h)||!segment&&planeRoute&&d.getBoolean("AutoCruiseY");
        cruise=integerInput(fieldX(),72,89,"sablehorizon.ui.cruise_y",blank?"":Integer.toString(d.getInt(h)));
        cruise.setEditable(editable);
        speed=rate(102,"max_speed",d,segment?"Speed":"MaxSpeed");
        var full=addButton("sablehorizon.ui.unlimited",fieldX()+94,101,39,()->speed.setValue("MAX"));
        full.setTooltip(Tooltip.create(Component.translatable(planeRoute?"sablehorizon.ui.plane_max":"sablehorizon.ui.ship_max")));
        full.active=editable;
        acceleration=planeRoute||segment?null:rate(132,"max_acceleration",d,"MaxAcceleration");
        if(segment || planeRoute)cruise.setHint(Component.literal(ui(segment?"inherit":"auto_height")));
        if(segment)speed.setHint(Component.literal(ui("inherit")));
        addButton(segment?"sablehorizon.ui.save_leg":"sablehorizon.ui.save_flight",16,161,132,this::saveFlight).active=editable;
        if(segment)addButton("sablehorizon.ui.inherit_leg",156,161,Math.min(130,imageWidth-174),()->{
            cruise.setValue("");speed.setValue("");
        }).active=editable;
    }
    private void saveFlight(){
        if(!editable || revision!=menu.display.getInt("RouteRevision"))return;
        try {
            String h=cruise.getValue(),v=speed.getValue();
            if(!h.isEmpty())Integer.parseInt(h);
            if(!v.isEmpty()||leg<0)FlightLimits.parse(v);
            if(leg>=0){
                send(NavigationMenu.STOP_SETTINGS,h+","+v+","+legId,revision,leg);
            }else{
                String a=planeRoute?"":acceleration.getValue();
                if(!planeRoute)Double.parseDouble(a);
                send(NavigationMenu.FLIGHT_SETTINGS,v+","+a,planeRoute&&h.isEmpty()?Integer.MIN_VALUE:Integer.parseInt(h),0);
            }
        }catch(NumberFormatException invalid){
            menu.display.putString("Error",ui("invalid_number"));
        }
    }
    private void drawLegSummary(GuiGraphics g){
        var list=route();
        if(imageWidth<426 || list.isEmpty())return;
        int x=320,w=imageWidth-x-14;
        int count=Math.min(3,list.size());
        int first=Math.clamp(leg-1,0,list.size()-count);
        int y=70;
        g.fill(leftPos+x,topPos+y,leftPos+x+w,topPos+y+19,0xff435458);
        text(g,ui("saved_legs"),x+6,y+5,w-12,0xfff5d494);
        for(int i=first;i<first+count;i++){
            var entry=list.getCompound(i);
            int top=y+20+(i-first)*31;
            int h=entry.contains("Height")?entry.getInt("Height"):menu.display.getInt("CruiseY");
            double v=entry.contains("Speed")?entry.getDouble("Speed"):menu.display.getDouble("MaxSpeed");
            g.fill(leftPos+x,topPos+top,leftPos+x+w,topPos+top+30,leg==i?0xff385a56:0xff1c272c);
            text(g,(i+1)+"  "+entry.getString("Name"),x+6,top+4,w-10,0xffffedcf);
            String summary="Y "+h+"   "+(v==FlightLimits.UNLIMITED?ui("unlimited"):FlightLimits.display(v)+" m/s");
            text(g,summary,x+6,top+17,w-10,0xff98d7c8);
        }
    }
    private void drawFlightSettings(GuiGraphics g){
        drawLegSummary(g);
        int x=fieldX();
        int start=route().isEmpty()?16:20+Math.min(106,imageWidth/4);
        String target=leg<0?ui(route().isEmpty()?"unbound_profile":"select_leg",route().size())
                :ui("leg_target",leg+1,route().size(),route().getCompound(leg).getString("Name"));
        g.fill(leftPos+10,topPos+32,leftPos+imageWidth-10,topPos+60,0xff18262d);
        text(g,target,start,42,imageWidth-start-(route().isEmpty()?16:70),0xfff7ce84);
        text(g,ui("cruise_y"),18,77,x-24,0xfff5e8ce);
        text(g,(planeRoute?airport("speed"):ui("max_speed"))+"   m/s",18,107,x-24,0xfff5e8ce);
        if(acceleration!=null){
            text(g,ui("max_acceleration"),18,137,x-24,0xfff5e8ce);
            text(g,"m/s²",x+98,137,42,0xff91b9b5);
        }else {
            text(g,ui(leg>=0?"leg_hint":"height_hint"),18,136,Math.min(294,imageWidth-36),0xffb8cecb);
        }
        if(imageHeight>=222)g.drawWordWrap(font,Component.translatable("sablehorizon.ui."+(editable?"cockpit_apply":"read_only")),
                leftPos+16,topPos+193,imageWidth-32,0xff86d6bb);
        if(imageHeight>=266){
            var hint=planeRoute?Component.translatable("sablehorizon.airport.envelope",FlightOrder.MIN_CRUISE_RATIO)
                    :Component.translatable("sablehorizon.ui.engine_limit_hint");
            g.drawWordWrap(font,hint,leftPos+16,topPos+218,imageWidth-32,0xffa7b9bf);
        }
    }
    private void drawRadar(GuiGraphics graphics) {
        if(!trainDetail.isEmpty()){drawTrain(graphics);return;}
        if(recallSelection){
            text(graphics,Component.translatable("sablehorizon.ui.recall_target",menu.display.getString("RecallName"),menu.display.getInt("RecallCost")).getString(),12,37,imageWidth-24,0xffddbf79);
            int height=Math.max(20,(imageHeight-96)/6);var stations=rows();
            if(stations.isEmpty())text(graphics,Component.translatable("sablehorizon.ui.recall_no_stations").getString(),12,65,imageWidth-100,0xffaaaaaa);
            for(int i=0;i<stations.size();i++){
                int y=55+i*height;var station=stations.getCompound(i);
                text(graphics,station.getString("Name"),12,y+2,imageWidth-108,0xffeeeeee);
                text(graphics,Component.translatable("sablehorizon.ui.recall_dock",station.getInt("DockHeight"),station.getDouble("DockYaw")).getString(),12,y+height-10,imageWidth-108,0xff8fa3ad);
            }
            return;
        }
        String[] headers={"sablehorizon.ui.vehicle","sablehorizon.ui.state","sablehorizon.ui.position","sablehorizon.ui.next","sablehorizon.ui.error"};
        if(radarFilter==3)headers[4]="sablehorizon.rail.fleet_speed";
        double[] offsets={0,.21,.39,.64,.87};int usable=imageWidth-100;
        for(int c=0;c<headers.length;c++)text(graphics,Component.translatable(headers[c]).getString(),12+(int)(usable*offsets[c]),37,(int)(usable*(c==4?.13:offsets[c+1]-offsets[c]))-3,0xffddbf79);
        int height=Math.max(20,(imageHeight-96)/6);var rows=rows();
        if(rows.isEmpty())text(graphics,Component.translatable("sablehorizon.ui.no_vehicles").getString(),12,65,usable,0xffaaaaaa);
        for(int i=0;i<rows.size();i++) {
            int y=55+i*height;var row=rows.getCompound(i);
            graphics.fill(leftPos+10,topPos+y,leftPos+imageWidth-10,topPos+y+height-1,i%2==0?0xff303d43:0xff2a353b);
            String uuid=row.getString("Vehicle");
            String[] cells={row.getString("Name").isBlank()?uuid.substring(0,Math.min(8,uuid.length())):row.getString("Name"),row.getInt("QueueRank")>0?Component.translatable("sablehorizon.berth.rank",row.getInt("QueueRank")).getString():AirlineText.state(row),
                    String.format(Locale.ROOT,"%.1f, %.1f, %.1f",row.getDouble("X"),row.getDouble("Y"),row.getDouble("Z")),row.getString("Next"),String.format(Locale.ROOT,"%.2f",row.getDouble("Error"))};
            if(TransportMode.load(row)==TransportMode.RAIL){
                cells[1]=rail("fleet_"+row.getString("State"));
                cells[4]=String.format(Locale.ROOT,"%.1f",row.getDouble("Speed"));
                if(radarFilter!=3)cells[4]+=" m/s";
                graphics.fill(leftPos+9,topPos+y,leftPos+11,topPos+y+height-1,0xffe77c54);
            }
            for(int c=0;c<cells.length;c++)text(graphics,cells[c],12+(int)(usable*offsets[c]),y+4,(int)(usable*(c==4?.13:offsets[c+1]-offsets[c]))-3,row.getString("Fault").isEmpty()?0xffeeeeee:0xffff9b8a);
            if(height>=23)text(graphics,TransportMode.load(row)==TransportMode.RAIL?rail("fleet_count",row.getInt("Cars"),row.getInt("Cabs")):row.getString("Dimension"),12,y+height-10,(int)(usable*.21)-4,0xff8fa3ad);
            if(row.getBoolean("Airline") && height>=26)text(graphics,AirlineText.state(row),12+(int)(usable*.21),y+height-10,
                    (int)(usable*.79)-4,row.getString("FlightReason").isEmpty()?0xff80ccb7:0xffe2b677);
        }
    }
    private void drawSchedule(GuiGraphics graphics) {
        int half=imageWidth/2;var route=route();var stations=rows();
        selectedStop=Math.clamp(selectedStop,0,Math.max(0,route.size()-1));
        if(routeOffset>=route.size())routeOffset=Math.max(0,((route.size()-1)/6)*6);
        text(graphics,ui("cockpit_flight_hint"),13,38,imageWidth-26,0xff86d6bb);
        text(graphics,Component.translatable("sablehorizon.ui.route").getString(),12,61,half-18,0xffddbf79);
        text(graphics,Component.translatable("sablehorizon.ui.stations").getString(),half+8,61,half-22,0xffddbf79);
        for(int i=0;i<6;i++) {
            int index=routeOffset+i,y=ROUTE_TOP+i*rowHeight;
            if(index<route.size()) {
                var row=route.getCompound(index);graphics.fill(leftPos+10,topPos+y,leftPos+half-6,topPos+y+rowHeight-1,index==selectedStop?0xff48685c:0xff303d43);
                text(graphics,(index+1)+". "+(row.getBoolean("Waypoint")?"":modeLabel(row))+row.getString("Name")+(row.getBoolean("Waypoint")?" [→]":" ("+row.getInt("Wait")+"s"+(row.getBoolean("WaitForSignal")?" + RS":"")+")"),13,y+4,half-25,0xffeeeeee);
            }
            if(i<stations.size()) {
                var row=stations.getCompound(i);text(graphics,modeLabel(row)+row.getString("Name"),half+8,y+4,half-44,0xffeeeeee);
            }
        }
        text(graphics,Component.translatable(TransportMode.load(menu.display)==TransportMode.RAIL?(menu.display.getBoolean("Valid")?"sablehorizon.rail.book_ready":"sablehorizon.rail.bad_book"):menu.display.getBoolean("Valid")?"sablehorizon.ui.route_valid":"sablehorizon.ui.route_needs_two").getString(),72,imageHeight-29,half-80,menu.display.getBoolean("Valid")?0xff83d7a7:0xffddbf79);
    }
    private void text(GuiGraphics graphics,String value,int x,int y,int maxWidth,int color) { graphics.drawString(font,font.plainSubstrByWidth(value,Math.max(1,maxWidth)),leftPos+x,topPos+y,color,false); }
    @Override protected void renderLabels(GuiGraphics graphics,int mouseX,int mouseY) {
        if(dispatch!=null || railway!=null)return;
        var heading=runwayEditor!=null && runwayEditor.editingGuides()?Component.translatable("sablehorizon.airport.guide_editor")
                :pidSettings?Component.translatable("sablehorizon.ui.pid_title"):flightSettings?Component.translatable("sablehorizon.ui.flight_settings"):title;
        if(railDesk()&&!serviceRevision.isEmpty())
            graphics.drawString(font,font.plainSubstrByWidth(heading.getString(),Math.max(0,imageWidth-240)),12,10,0xffffffff,false);
        else graphics.drawString(font,heading,12,10,0xffffffff,false);
    }
    @Override public boolean keyPressed(int key,int scanCode,int modifiers) {
        if(railway!=null){
            if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){
                if(railway instanceof RailPlannerPanel planner)planner.close();
                else {railway=null;refreshPanel();}
                return true;
            }
            if(railway instanceof RailPlannerPanel planner && getFocused() instanceof EditBox field && field.isFocused()
                    && field.visible && (key==257 || key==335) && planner.enter(field))return true;
            if(getFocused() instanceof EditBox input && input.visible && input.isFocused()
                    && (input.keyPressed(key,scanCode,modifiers) || minecraft.options.keyInventory.matches(key,scanCode)))return true;
            return super.keyPressed(key,scanCode,modifiers);
        }
        if(dispatch==null&&!trainDetail.isEmpty() && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){
            trainDetail="";refreshPanel();return true;
        }
        if(dispatch!=null && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){
            dispatchPage(false,false);
            return true;
        }
        if(dispatch!=null && getFocused() instanceof EditBox field && field.isFocused()
                && (field.keyPressed(key,scanCode,modifiers) || minecraft.options.keyInventory.matches(key,scanCode)))return true;
        if(runwayEditor!=null && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && runwayEditor.editingGuides()){
            runwayEditor.discardGuides();
            return true;
        }
        return super.keyPressed(key,scanCode,modifiers);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        return railway!=null && railway.scroll(x,y,dy) || super.mouseScrolled(x,y,dx,dy);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        return railway!=null && railway.drag(x,y,button,dx,dy) || super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        return railway!=null && railway.release(x,y,button) || super.mouseReleased(x,y,button);
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(railway!=null && railway.click(x,y,button))return true;
        if(dispatch!=null && dispatch.click(x,y,button))return true;
        if(runwayEditor!=null && runwayEditor.click(x,y,button))return true;
        if(menu.kind==NavigationMenu.SCHEDULE&&!stopSettings&&x>=leftPos+10&&x<leftPos+imageWidth/2-6&&y>=topPos+ROUTE_TOP&&y<topPos+ROUTE_TOP+6*rowHeight) {
            int row=routeOffset+(int)((y-topPos-ROUTE_TOP)/rowHeight);if(row<route().size()) { selectedStop=row;shownWait=-1;refreshStops();return true; }
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public void render(GuiGraphics graphics,int x,int y,float partial) {
        // AbstractContainerScreen.render already calls renderBackground.
        super.render(graphics,x,y,partial);
        if(railway!=null){railway.tooltip(graphics,x,y);return;}
        if(dispatch!=null){dispatch.tooltip(graphics,x,y);return;}
        if(runwayEditor!=null)runwayEditor.tooltip(graphics,x,y);
        if(menu.kind==NavigationMenu.RADAR&&trainDetail.isEmpty()&&!recallSelection&&x>=leftPos+10&&x<leftPos+imageWidth-90&&y>=topPos+55) {
            int row=(y-topPos-55)/Math.max(20,(imageHeight-96)/6);
            if(row>=0&&row<rows().size()) { var data=rows().getCompound(row);
            if(TransportMode.load(data)==TransportMode.RAIL){
                graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Name")),
                        Component.literal(rail("radar_stats",data.getInt("Cars"),String.format(Locale.ROOT,"%.2f",data.getDouble("Speed")),data.getString("Next"))),
                        Component.literal(data.getString("Members"))),x,y);
                return;
            }
            if(data.getBoolean("Airline")){
                graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Name")+" · "+data.getString("Airfield")),
                        Component.literal(AirlineText.state(data)),Component.literal(airport("runway",data.getString("RunwayNumber"))+" · "+airport("legs",data.getInt("Legs"))),
                        Component.literal(data.getString("Vehicle"))),x,y);
                return;
            }
            graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Vehicle")),Component.literal(data.getString("Dimension")),Component.translatable("sablehorizon.schedule.cruise_y",data.getInt("CruiseY")),Component.translatable("sablehorizon.schedule.motion",FlightLimits.display(data.getDouble("MaxSpeed")),data.getDouble("MaxAcceleration")),Component.translatable("sablehorizon.station.dock_height",data.getInt("DockHeight")),Component.translatable("sablehorizon.station.dock_heading",data.getDouble("DockYaw")),Component.translatable("sablehorizon.ui.recall_cost",data.getInt("RecallCost")),Component.literal(data.getString("Fault"))),x,y); }
        }
        if(menu.kind==NavigationMenu.SCHEDULE&&!stopSettings&&x>=leftPos+imageWidth/2&&x<leftPos+imageWidth&&y>=topPos+ROUTE_TOP&&y<topPos+ROUTE_TOP+6*rowHeight) {
            int row=(y-topPos-ROUTE_TOP)/rowHeight;
            if(row<rows().size()) { var data=rows().getCompound(row);
                var mode=TransportMode.load(data);
                if(mode==TransportMode.AIRPLANE){
                    var r=StationSettings.load(data).runway();
                    var info=r==null?airport("setup"):airport("title",r.designator(),
                            Component.translatable("sablehorizon.direction."+r.direction().getName()),r.length());
                    graphics.renderComponentTooltip(font,List.of(Component.literal(modeLabel(data)+data.getString("Name")),
                            Component.literal(info),Component.literal(r==null?data.getString("Position"):airport("pad",r.pad().toShortString()))),x,y);
                    return;
                }
                if(mode!=TransportMode.AIRSHIP){
                    graphics.renderComponentTooltip(font,List.of(Component.literal(modeLabel(data)+data.getString("Name")),
                            Component.literal(data.getString("Position")),Component.translatable("sablehorizon.mode.preview")),x,y);
                    return;
                }
                graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Name")),Component.literal(data.getString("Position")),Component.translatable("sablehorizon.station.dock_height",data.getInt("DockHeight")),Component.translatable("sablehorizon.station.dock_heading",data.getDouble("DockYaw")),Component.literal(data.getString("Station"))),x,y); }
        }
    }
    @EventBusSubscriber(modid=SableHorizon.ID,bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event){
            event.enqueueWork(AirshipMapOverlay::validateXaero);
            event.enqueueWork(LinkerDisplay::register);
            event.enqueueWork(() -> PonderIndex.addPlugin(new HorizonPonderPlugin()));
        }
        @SubscribeEvent public static void wings(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event){WingModel.install(event);AirframeRenderer.install(event);}
        @SubscribeEvent public static void models(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event){HorizonVisualModels.register(event);}
        @SubscribeEvent public static void register(RegisterMenuScreensEvent event) { event.register(NavigationMenus.MENU.get(),NavigationScreen::new); event.register(NavigationMenus.PILOT.get(),PilotScreen::new); }
        @SubscribeEvent public static void renderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.AIRFRAME_ENTITY.get(),AirframeRenderer::new);
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.THRUSTER_ENTITY.get(),ThrusterRenderer::new);
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.CAB_ENTITY.get(),CockpitRenderer::new);
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.INFO_ENTITY.get(),MachineInfoRenderer::new);
        }
    }
}
