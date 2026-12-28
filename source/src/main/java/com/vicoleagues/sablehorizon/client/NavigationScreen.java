package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.client.ponder.HorizonPonderPlugin;
import net.createmod.ponder.foundation.PonderIndex;
import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import com.vicoleagues.sablehorizon.navigation.NavigationMenus;
import com.vicoleagues.sablehorizon.navigation.NavigationNetwork;
import com.vicoleagues.sablehorizon.navigation.NavigationPidSettings;
import com.vicoleagues.sablehorizon.navigation.StationSettings;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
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
    private EditBox name,wait,cruise,speed,acceleration,dockHeight,dockYaw,holdX,holdY,holdZ,segmentHeight,segmentSpeed;
    private boolean flightSettings,pidSettings,stopSettings,stopWaypoint,stopSignal;
    private boolean recallSelection;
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
        imageWidth=Math.min(520,width-12);imageHeight=Math.min(290,height-12);super.init();
        recallButtons.clear();
        rowHeight=Math.max(12,Math.min(20,(imageHeight-156)/6));
        addRenderableWidget(Button.builder(Component.literal("×"),button->onClose()).bounds(leftPos+imageWidth-23,topPos+5,18,18).build());
        if(menu.kind==NavigationMenu.STATION) {
            name=new EditBox(font,leftPos+16,topPos+50,imageWidth-132,18,Component.translatable("sablehorizon.ui.station_name"));
            name.setMaxLength(48);name.setValue(menu.display.getString("Name"));addRenderableWidget(name);
            addButton("sablehorizon.ui.save",imageWidth-108,49,92,()->send(NavigationMenu.RENAME,name.getValue(),0,0));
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
            addButton("sablehorizon.ui.save_station_settings",16,202,136,()->{
                try{
                    new StationSettings(Integer.parseInt(dockHeight.getValue()),Double.parseDouble(dockYaw.getValue()),Integer.parseInt(holdX.getValue()),Integer.parseInt(holdY.getValue()),Integer.parseInt(holdZ.getValue()));
                    send(NavigationMenu.STATION_SETTINGS,dockYaw.getValue()+","+holdX.getValue()+","+holdY.getValue()+","+holdZ.getValue(),Integer.parseInt(dockHeight.getValue()),0);
                }catch(IllegalArgumentException invalid){menu.display.putString("Notice","");menu.display.putString("Error",Component.translatable("sablehorizon.ui.invalid_station_settings").getString());}
            });return;
        }
        if(menu.kind==NavigationMenu.COCKPIT) {
            addButton(pidSettings?"sablehorizon.ui.cockpit_back":"sablehorizon.ui.pid_settings",imageWidth-130,4,100,()->{
                pidSettings=!pidSettings;clearWidgets();init();
            });
            if(pidSettings){initPidSettings();return;}
            name=new EditBox(font,leftPos+16,topPos+50,imageWidth-132,18,Component.translatable("sablehorizon.ui.vehicle_name"));
            name.setMaxLength(48);name.setValue(menu.display.getString("Name"));addRenderableWidget(name);
            name.setEditable(menu.display.getBoolean("Editable")&&menu.display.getBoolean("Assembled"));
            addButton("sablehorizon.ui.save",imageWidth-108,49,92,()->send(NavigationMenu.RENAME,name.getValue(),0,0));
            return;
        }
        if(menu.kind==NavigationMenu.RADAR) {
            recallSelection=menu.display.getBoolean("RecallSelection");
            int radarHeight=Math.max(20,(imageHeight-96)/6);
            for(int i=0;i<NavigationMenu.PAGE_SIZE;i++){
                final int row=i;
                recallButtons.add(addButton(recallSelection?"sablehorizon.ui.recall_here":"sablehorizon.ui.recall",imageWidth-84,55+i*radarHeight,72,
                        ()->{if(row<rows().size())send(recallSelection?NavigationMenu.RECALL:NavigationMenu.SELECT_RECALL,"",0,row);}));
            }
            if(recallSelection)addButton("sablehorizon.ui.recall_back",12,imageHeight-34,100,()->send(NavigationMenu.BACK_RECALL,"",0,0));
            pageButtons(imageWidth-128,imageHeight-34);return;
        }
        boolean settings=flightSettings||pidSettings||stopSettings;
        addButton(settings?"sablehorizon.ui.back_route":"sablehorizon.ui.flight_settings",imageWidth-130,4,100,()->{flightSettings=!settings;pidSettings=false;stopSettings=false;clearWidgets();init();});
        if(stopSettings){initStopSettings();return;}
        if(pidSettings){initPidSettings();return;}
        if(flightSettings){
            cruise=new EditBox(font,leftPos+150,topPos+52,90,18,Component.translatable("sablehorizon.ui.cruise_y"));
            cruise.setMaxLength(5);cruise.setFilter(value->value.matches("-?[0-9]{0,4}"));cruise.setValue(Integer.toString(menu.display.getInt("CruiseY")));addRenderableWidget(cruise);
            speed=decimalInput(88,"sablehorizon.ui.max_speed",menu.display.getDouble("MaxSpeed"));
            acceleration=decimalInput(124,"sablehorizon.ui.max_acceleration",menu.display.getDouble("MaxAcceleration"));
            addButton("sablehorizon.ui.save_flight",16,160,128,()->{
                try{Integer.parseInt(cruise.getValue());Double.parseDouble(speed.getValue());Double.parseDouble(acceleration.getValue());
                    send(NavigationMenu.FLIGHT_SETTINGS,speed.getValue()+","+acceleration.getValue(),Integer.parseInt(cruise.getValue()),0);
                }catch(NumberFormatException invalid){menu.display.putString("Error",Component.translatable("sablehorizon.ui.invalid_number").getString());}
            });return;
        }
        boolean compact=imageWidth<380;
        cruise=new EditBox(font,leftPos+(compact?90:110),topPos+32,compact?48:62,18,Component.translatable("sablehorizon.ui.cruise_y"));
        cruise.setMaxLength(5);cruise.setFilter(value->value.matches("-?[0-9]{0,4}"));
        cruise.setValue(Integer.toString(menu.display.getInt("CruiseY")));addRenderableWidget(cruise);
        addButton("sablehorizon.ui.set_cruise",compact?146:180,31,94,()->{
            try { send(NavigationMenu.CRUISE_HEIGHT,"",Integer.parseInt(cruise.getValue()),0); }catch(NumberFormatException ignored) {}
        });
        int pidX=compact?248:282;
        addButton("sablehorizon.ui.pid_settings",pidX,31,Math.min(100,imageWidth-pidX-12),()->{
            pidSettings=true;flightSettings=false;clearWidgets();init();
        });
        for(int i=0;i<NavigationMenu.PAGE_SIZE;i++) {
            final int row=i;
            addRenderableWidget(Button.builder(Component.literal("+"),button->{
                var stations=rows();if(row<stations.size())send(NavigationMenu.ADD,stations.getCompound(row).getString("Station"),0,0);
            }).bounds(leftPos+imageWidth-28,topPos+ROUTE_TOP+i*rowHeight,17,rowHeight-1).build());
        }
        int controls=ROUTE_TOP+rowHeight*6+5;
        addButton("sablehorizon.ui.up",12,controls,34,()->{if(selectedStop>0){send(NavigationMenu.UP,"",0,selectedStop);selectedStop--;}});
        addButton("sablehorizon.ui.down",50,controls,34,()->{if(selectedStop+1<route().size()){send(NavigationMenu.DOWN,"",0,selectedStop);selectedStop++;}});
        addButton("sablehorizon.ui.remove",88,controls,44,()->send(NavigationMenu.REMOVE,"",0,selectedStop));
        wait=new EditBox(font,leftPos+142,topPos+controls+1,44,18,Component.translatable("sablehorizon.ui.wait"));
        wait.setMaxLength(3);wait.setFilter(value->value.isEmpty()||value.matches("[0-9]{1,3}"));wait.setValue("5");addRenderableWidget(wait);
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
        segmentHeight=integerInput(164,116,90,"sablehorizon.ui.segment_height",row.contains("Height")?Integer.toString(row.getInt("Height")):"");
        segmentSpeed=decimalInput(148,"sablehorizon.ui.segment_speed",1);segmentSpeed.setValue(row.contains("Speed")?Double.toString(row.getDouble("Speed")):"");
        addButton("sablehorizon.ui.save",16,184,128,()->{
            try{
                int seconds=Integer.parseInt(wait.getValue());
                send(NavigationMenu.STOP_SETTINGS,stopWaypoint+","+stopSignal+","+segmentHeight.getValue()+","+segmentSpeed.getValue(),seconds,selectedStop);
            }catch(NumberFormatException invalid){menu.display.putString("Error",Component.translatable("sablehorizon.ui.invalid_number").getString());}
        });
    }
    private void drawStopSettings(GuiGraphics graphics){
        text(graphics,(selectedStop+1)+". "+route().getCompound(selectedStop).getString("Name"),16,34,imageWidth-32,0xffddbf79);
        text(graphics,Component.translatable("sablehorizon.ui.wait").getString(),16,89,140,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.segment_height").getString(),16,121,140,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.segment_speed").getString(),16,153,130,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.stop_hint").getString(),16,216,imageWidth-32,0xff86d6bb);
        text(graphics,Component.translatable("sablehorizon.ui.rebind_hint").getString(),16,230,imageWidth-32,0xffaaaaaa);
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
                pidInputs[row][term]=input;addRenderableWidget(input);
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
        });
        addButton("sablehorizon.ui.pid_defaults",124,pidSaveY(),100,()->{
            fillPidInputs(NavigationPidSettings.DEFAULT);
            menu.display.putString("Error","");menu.display.putString("Notice","sablehorizon.ui.pid_defaults_pending");
        });
    }
    private void fillPidInputs(NavigationPidSettings settings){
        for(int row=0;row<NavigationPidSettings.LOOP_COUNT;row++){
            var gains=settings.loop(row);double[] values={gains.p(),gains.d()};
            for(int term=0;term<NavigationPidSettings.TERM_COUNT;term++)pidInputs[row][term].setValue(String.format(Locale.ROOT,"%.3f",values[term]));
        }
    }
    private String currentPidSource(){return menu.kind==NavigationMenu.COCKPIT?menu.display.getString("PidSource"):"template";}
    @Override protected void containerTick(){
        super.containerTick();
        if(menu.kind==NavigationMenu.RADAR&&recallSelection!=menu.display.getBoolean("RecallSelection")){clearWidgets();init();}
        if(menu.kind==NavigationMenu.RADAR)for(int i=0;i<recallButtons.size();i++)recallButtons.get(i).active=i<rows().size();
        if(pidSettings&&!pidSource.equals(currentPidSource())){
            pidSource=currentPidSource();
            fillPidInputs(NavigationPidSettings.load(menu.display.getCompound("Pid")));
        }
    }
    private EditBox decimalInput(int y,String key,double value){
        var input=new EditBox(font,leftPos+150,topPos+y,90,18,Component.translatable(key));
        input.setMaxLength(6);input.setFilter(text->text.matches("[0-9]{0,3}(\\.[0-9]{0,2})?"));
        input.setValue(Double.toString(value));addRenderableWidget(input);return input;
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
        if(menu.kind==NavigationMenu.STATION) {
            text(graphics,Component.translatable("sablehorizon.ui.station_name").getString(),16,34,imageWidth-32,0xffe2d5b7);
            text(graphics,Component.translatable("sablehorizon.ui.dock_height").getString(),16,83,108,0xffe2d5b7);
            text(graphics,Component.translatable("sablehorizon.ui.dock_yaw").getString(),16,111,108,0xffe2d5b7);
            text(graphics,Component.translatable("sablehorizon.ui.dock_height_hint").getString(),16,232,imageWidth-32,0xff86d6bb);
            text(graphics,Component.translatable("sablehorizon.ui.dock_yaw_hint").getString(),16,244,imageWidth-32,0xffaaaaaa);
            String[] holdKeys={"hold_x","hold_y","hold_z"};for(int i=0;i<3;i++)text(graphics,Component.translatable("sablehorizon.ui."+holdKeys[i]).getString(),16+i*100,162,96,0xffddbf79);
        } else if(menu.kind==NavigationMenu.COCKPIT){if(pidSettings)drawPidSettings(graphics);else drawCockpit(graphics);} else if(menu.kind==NavigationMenu.RADAR) drawRadar(graphics); else if(stopSettings)drawStopSettings(graphics);else if(pidSettings)drawPidSettings(graphics);else if(flightSettings)drawFlightSettings(graphics);else drawSchedule(graphics);
        if(!menu.display.getString("Error").isEmpty())text(graphics,menu.display.getString("Error"),12,imageHeight-13,imageWidth-24,0xffff8c7c);
        else text(graphics,Component.translatable(menu.display.getString("Notice")).getString(),12,imageHeight-13,imageWidth-24,0xff86d6bb);
        if(menu.kind!=NavigationMenu.STATION&&menu.kind!=NavigationMenu.COCKPIT&&!(menu.kind==NavigationMenu.SCHEDULE&&(flightSettings||pidSettings||stopSettings))) {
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
        text(graphics,Component.translatable(menu.kind==NavigationMenu.COCKPIT?"sablehorizon.ui.cockpit_pd_hint":"sablehorizon.ui.schedule_pd_hint").getString(),16,pidSaveY()+40,imageWidth-32,0xffaaaaaa);
    }
    private void drawCockpit(GuiGraphics graphics) {
        var data=menu.display;
        text(graphics,Component.translatable("sablehorizon.ui.vehicle_name").getString(),16,34,imageWidth-32,0xffe2d5b7);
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
            Component.translatable("sablehorizon.ui.cockpit_cruise",data.contains("CruiseY")?Integer.toString(data.getInt("CruiseY")):"—").getString(),
            data.getString("Vehicle")
        };
        int spacing=Math.max(12,Math.min(18,(imageHeight-116)/lines.length));
        for(int i=0;i<lines.length;i++)text(graphics,lines[i],16,80+i*spacing,imageWidth-32,0xffe2d5b7);
        if(!data.getString("Fault").isEmpty())text(graphics,data.getString("Fault"),16,imageHeight-34,imageWidth-32,0xffff8c7c);
    }
    private void drawFlightSettings(GuiGraphics graphics){
        text(graphics,Component.translatable("sablehorizon.ui.cruise_y").getString(),16,57,130,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.max_speed").getString(),16,93,130,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.max_acceleration").getString(),16,129,130,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.engine_limit_hint").getString(),16,190,imageWidth-32,0xff86d6bb);
        text(graphics,Component.translatable("sablehorizon.ui.rebind_hint").getString(),16,204,imageWidth-32,0xffaaaaaa);
    }
    private void drawRadar(GuiGraphics graphics) {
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
        double[] offsets={0,.21,.39,.64,.87};int usable=imageWidth-100;
        for(int c=0;c<headers.length;c++)text(graphics,Component.translatable(headers[c]).getString(),12+(int)(usable*offsets[c]),37,(int)(usable*(c==4?.13:offsets[c+1]-offsets[c]))-3,0xffddbf79);
        int height=Math.max(20,(imageHeight-96)/6);var rows=rows();
        if(rows.isEmpty())text(graphics,Component.translatable("sablehorizon.ui.no_vehicles").getString(),12,65,usable,0xffaaaaaa);
        for(int i=0;i<rows.size();i++) {
            int y=55+i*height;var row=rows.getCompound(i);
            graphics.fill(leftPos+10,topPos+y,leftPos+imageWidth-10,topPos+y+height-1,i%2==0?0xff303d43:0xff2a353b);
            String uuid=row.getString("Vehicle");
            String[] cells={row.getString("Name").isBlank()?uuid.substring(0,Math.min(8,uuid.length())):row.getString("Name"),row.getInt("QueueRank")>0?Component.translatable("sablehorizon.berth.rank",row.getInt("QueueRank")).getString():Component.translatable("sablehorizon.navigation.state."+row.getString("State")).getString(),
                    String.format(Locale.ROOT,"%.1f, %.1f, %.1f",row.getDouble("X"),row.getDouble("Y"),row.getDouble("Z")),row.getString("Next"),String.format(Locale.ROOT,"%.2f",row.getDouble("Error"))};
            for(int c=0;c<cells.length;c++)text(graphics,cells[c],12+(int)(usable*offsets[c]),y+4,(int)(usable*(c==4?.13:offsets[c+1]-offsets[c]))-3,row.getString("Fault").isEmpty()?0xffeeeeee:0xffff9b8a);
            text(graphics,row.getString("Dimension"),12,y+height-10,(int)(usable*.21)-4,0xff8fa3ad);
        }
    }
    private void drawSchedule(GuiGraphics graphics) {
        int half=imageWidth/2;var route=route();var stations=rows();
        selectedStop=Math.clamp(selectedStop,0,Math.max(0,route.size()-1));
        if(routeOffset>=route.size())routeOffset=Math.max(0,((route.size()-1)/6)*6);
        text(graphics,Component.translatable("sablehorizon.ui.cruise_y").getString(),12,37,imageWidth<380?74:95,0xffe2d5b7);
        text(graphics,Component.translatable("sablehorizon.ui.route").getString(),12,61,half-18,0xffddbf79);
        text(graphics,Component.translatable("sablehorizon.ui.stations").getString(),half+8,61,half-22,0xffddbf79);
        for(int i=0;i<6;i++) {
            int index=routeOffset+i,y=ROUTE_TOP+i*rowHeight;
            if(index<route.size()) {
                var row=route.getCompound(index);graphics.fill(leftPos+10,topPos+y,leftPos+half-6,topPos+y+rowHeight-1,index==selectedStop?0xff48685c:0xff303d43);
                text(graphics,(index+1)+". "+row.getString("Name")+(row.getBoolean("Waypoint")?" [→]":" ("+row.getInt("Wait")+"s"+(row.getBoolean("WaitForSignal")?" + RS":"")+")"),13,y+4,half-25,0xffeeeeee);
            }
            if(i<stations.size()) {
                var row=stations.getCompound(i);text(graphics,row.getString("Name"),half+8,y+4,half-44,0xffeeeeee);
            }
        }
        text(graphics,Component.translatable(menu.display.getBoolean("Valid")?"sablehorizon.ui.route_valid":"sablehorizon.ui.route_needs_two").getString(),72,imageHeight-29,half-80,menu.display.getBoolean("Valid")?0xff83d7a7:0xffddbf79);
    }
    private void text(GuiGraphics graphics,String value,int x,int y,int maxWidth,int color) { graphics.drawString(font,font.plainSubstrByWidth(value,Math.max(1,maxWidth)),leftPos+x,topPos+y,color,false); }
    @Override protected void renderLabels(GuiGraphics graphics,int mouseX,int mouseY) { graphics.drawString(font,pidSettings?Component.translatable("sablehorizon.ui.pid_title"):title,12,10,0xffffffff,false); }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(menu.kind==NavigationMenu.SCHEDULE&&!flightSettings&&!pidSettings&&!stopSettings&&x>=leftPos+10&&x<leftPos+imageWidth/2-6&&y>=topPos+ROUTE_TOP&&y<topPos+ROUTE_TOP+6*rowHeight) {
            int row=routeOffset+(int)((y-topPos-ROUTE_TOP)/rowHeight);if(row<route().size()) { selectedStop=row;wait.setValue(Integer.toString(route().getCompound(row).getInt("Wait")));return true; }
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public void render(GuiGraphics graphics,int x,int y,float partial) {
        renderBackground(graphics,x,y,partial);super.render(graphics,x,y,partial);
        if(menu.kind==NavigationMenu.RADAR&&!recallSelection&&x>=leftPos+10&&x<leftPos+imageWidth-90&&y>=topPos+55) {
            int row=(y-topPos-55)/Math.max(20,(imageHeight-96)/6);
            if(row>=0&&row<rows().size()) { var data=rows().getCompound(row);graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Vehicle")),Component.literal(data.getString("Dimension")),Component.translatable("sablehorizon.schedule.cruise_y",data.getInt("CruiseY")),Component.translatable("sablehorizon.schedule.motion",data.getDouble("MaxSpeed"),data.getDouble("MaxAcceleration")),Component.translatable("sablehorizon.station.dock_height",data.getInt("DockHeight")),Component.translatable("sablehorizon.station.dock_heading",data.getDouble("DockYaw")),Component.translatable("sablehorizon.ui.recall_cost",data.getInt("RecallCost")),Component.literal(data.getString("Fault"))),x,y); }
        }
        if(menu.kind==NavigationMenu.SCHEDULE&&!flightSettings&&!pidSettings&&!stopSettings&&x>=leftPos+imageWidth/2&&x<leftPos+imageWidth&&y>=topPos+ROUTE_TOP&&y<topPos+ROUTE_TOP+6*rowHeight) {
            int row=(y-topPos-ROUTE_TOP)/rowHeight;
            if(row<rows().size()) { var data=rows().getCompound(row);graphics.renderComponentTooltip(font,List.of(Component.literal(data.getString("Name")),Component.literal(data.getString("Position")),Component.translatable("sablehorizon.station.dock_height",data.getInt("DockHeight")),Component.translatable("sablehorizon.station.dock_heading",data.getDouble("DockYaw")),Component.literal(data.getString("Station"))),x,y); }
        }
    }
    @EventBusSubscriber(modid=SableHorizon.ID,bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event){
            event.enqueueWork(AirshipMapOverlay::validateXaero);
            event.enqueueWork(LinkerDisplay::register);
            event.enqueueWork(() -> PonderIndex.addPlugin(new HorizonPonderPlugin()));
        }
        @SubscribeEvent public static void models(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event){HorizonVisualModels.register(event);}
        @SubscribeEvent public static void register(RegisterMenuScreensEvent event) { event.register(NavigationMenus.MENU.get(),NavigationScreen::new); event.register(NavigationMenus.PILOT.get(),PilotScreen::new); }
        @SubscribeEvent public static void renderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.THRUSTER_ENTITY.get(),ThrusterRenderer::new);
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.CAB_ENTITY.get(),CockpitRenderer::new);
            event.registerBlockEntityRenderer(com.vicoleagues.sablehorizon.cockpit.CockpitContent.INFO_ENTITY.get(),MachineInfoRenderer::new);
        }
    }
}
