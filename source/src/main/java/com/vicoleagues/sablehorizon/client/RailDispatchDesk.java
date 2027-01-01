package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.DispatchOrder;
import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/** An inset of the active rail menu. The server owns every train, request and clock. */
final class RailDispatchDesk {
    @FunctionalInterface interface Send { void action(int key,String text,int value,int row); }
    private static final int GRAPH=0,YARD=1,ORDERS=2,SETTINGS=3;
    private static final int INK=0xff102126, PANEL=0xff192f33, GRID=0xff32494c,
            TEXT=0xffe4ede7, MUTED=0xffa0bdbe, TEAL=0xff81e9cc, GOLD=0xffffcc7f,
            STOP=0xffff9680, SKY=0xff92c3ef;
    private final NavigationMenu menu;
    private final Font font;
    private final Send send;
    private final Runnable back;
    private final boolean cab;
    private final Button[] tabs=new Button[4];
    private final List<AbstractWidget> orders=new ArrayList<>(), settings=new ArrayList<>(), yard=new ArrayList<>();
    private Consumer<AbstractWidget> add;
    private Runnable unfocus;
    private int x,y,w,h,tab,leg;
    private String selected="";
    private String platform="", sectionId="", currentConfig="", drawnToken="", confirmToken="";
    private int confirmation,priority,speedLimit=3;
    private boolean flexible;
    private EditBox group,length;
    private Button save,policy,rank,start,hold,first,auto,limit,block,open,assign,yardAssign,speed;
    private Button prev,next;
    private List<Component> tip=List.of();

    RailDispatchDesk(NavigationMenu menu,Font font,Send send,Runnable back,int leg,boolean settings) {
        this.menu=menu;this.font=font;this.send=send;this.back=back;
        this.leg=leg;this.tab=settings?SETTINGS:GRAPH;
        cab=menu.kind==NavigationMenu.COCKPIT;
    }
    static void subscribe(Send send,boolean open) {
        send.action(open?NavigationMenu.DISPATCH_OPEN:NavigationMenu.DISPATCH_CLOSE,"",0,0);
    }
    private CompoundTag data(){return menu.display.getCompound("Dispatch");}
    private ListTag trains(){return rows(data(),"Trains");}
    private ListTag stations(){return rows(data(),"Stations");}
    private ListTag sections(){return rows(data(),"Sections");}
    private ListTag stops(){return rows(menu.display,"RailStops");}
    private static int index(ListTag list,String id){
        for(int i=0;i<list.size();i++)if(id.equals(list.getCompound(i).getString("Id")))return i;
        return -1;
    }
    private CompoundTag train(){return trains().getCompound(index(trains(),selected));}
    private CompoundTag station(){return stations().getCompound(index(stations(),platform));}
    private CompoundTag section(){return sections().getCompound(index(sections(),sectionId));}
    private void cycle(int direction){
        if(tab==SETTINGS){
            if(cab && !stops().isEmpty()){
                leg=Math.floorMod(leg+direction,stops().size());
                loadConfig();
            }
            return;
        }
        var all=trains();
        if(all.isEmpty())return;
        int i=index(all,selected);
        selected=all.getCompound(i<0?0:Math.floorMod(i+direction,all.size())).getString("Id");
        platform="";
        sectionId="";
        drawnToken="";
        confirmation=0;
        tick();
    }
    private void choose(int direction){
        var all=stations();
        if(all.isEmpty())return;
        int i=index(all,platform);
        platform=all.getCompound(i<0?0:Math.floorMod(i+direction,all.size())).getString("Id");
        tick();
    }
    private void chooseSection(int direction){
        var all=sections();
        if(all.isEmpty())return;
        sectionId=all.getCompound(Math.floorMod(index(all,sectionId)+direction,all.size())).getString("Id");
        confirmation=0;
        tick();
    }

    private static Component tr(String key,Object... args) {
        return Component.translatable("sablehorizon.dispatch."+key,args);
    }
    private static String label(String key,Object... args) { return tr(key,args).getString(); }
    private static String one(double n) { return String.format(Locale.ROOT,"%.1f",n); }
    private static ListTag rows(CompoundTag n,String key) { return n.getList(key,Tag.TAG_COMPOUND); }
    private static String clock(long tick) {
        long seconds=Math.max(0,tick)/20;
        return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    private Button button(List<AbstractWidget> page,Component name,int u,int v,int width,Runnable click) {
        var b=Button.builder(name,ignored->click.run()).bounds(x+u,y+v,width,18).build();
        add.accept(b);
        if(page!=null)page.add(b);
        return b;
    }
    private void text(GuiGraphics g,String s,int u,int v,int width,int color) {
        if(width>0)g.drawString(font,font.plainSubstrByWidth(s,width),x+u,y+v,color,false);
    }
    private void right(GuiGraphics g,String s,int u,int v,int width,int color) {
        var shown=font.plainSubstrByWidth(s,Math.max(0,width));
        text(g,shown,u-font.width(shown),v,width,color);
    }
    private void fill(GuiGraphics g,int u,int v,int width,int height,int color) {
        if(width>0 && height>0)g.fill(x+u,y+v,x+u+width,y+v+height,color);
    }
    private int column(){return (w-20)/(menu.kind==NavigationMenu.RADAR?3:4);}
    void init(int x,int y,int w,int h,Consumer<AbstractWidget> add,Runnable unfocus) {
        this.x=x;this.y=y;this.w=w;this.h=h;this.add=add;this.unfocus=unfocus;
        orders.clear();settings.clear();currentConfig="";yard.clear();
        button(null,tr("back"),w-104,5,74,back);
        String[] keys={"chart","yard","orders",cab?"service_settings":"platform_settings"};
        for(int i=0;i<4;i++){
            int page=i;
            boolean hidden=page==SETTINGS&&menu.kind==NavigationMenu.RADAR;
            tabs[i]=button(null,tr(keys[i]),hidden?0:12+i*column(),32,column()-4,()->{
                unfocus.run();
                tab=page;
                confirmation=0;
                tick();
            });
        }
        if(menu.kind==NavigationMenu.RADAR)tabs[SETTINGS].visible=false;
        prev=button(null,Component.literal("‹"),12,56,21,()->cycle(-1));
        next=button(null,Component.literal("›"),w-33,56,21,()->cycle(1));
        initOrders();
        initSettings();
        button(yard,Component.literal("‹"),14,h-64,20,()->choose(-1));
        button(yard,Component.literal("›"),37,h-64,20,()->choose(1));
        yardAssign=button(yard,tr("reassign"),w-95,h-64,80,()->order(DispatchOrder.PLATFORM));
        yardAssign.setTooltip(Tooltip.create(tr("reassign_tip")));
        tick();
    }
    void tooltip(GuiGraphics g,int mouseX,int mouseY) {
        if(!tip.isEmpty())g.renderComponentTooltip(font,tip,mouseX,mouseY);
    }

    // Coordinates are relative to the menu, like all controls. Use managed spans
    // so chart strokes don't flush the rendering buffer once for every pixel.
    private void stroke(GuiGraphics g,int u,int v,int endX,int endY,int color,boolean dashed){
        int dx=endX-u,dy=endY-v,steps=Math.max(1,Math.max(Math.abs(dx),Math.abs(dy)));
        if(dy==0 && !dashed){ fill(g,Math.min(u,endX),v,Math.abs(dx)+1,1,color);return; }
        for(int i=0;i<=steps;i++){
            if(dashed && i%7>3)continue;
            fill(g,u+Math.round(i*(float)dx/steps),v+Math.round(i*(float)dy/steps),1,1,color);
        }
    }

    private record Call(String station,double mileage,long tick,boolean departure) {}
    private record Trace(String name,List<Call> calls,boolean plan,boolean current) {
        int color(){return current?(plan?GOLD:TEAL):(plan?0xff938264:SKY);}
    }
    private void graph(GuiGraphics g,List<Trace> paths,long now,int mouseX,int mouseY){
        int top=105,bottom=h-68;
        int left=Math.min(126,w/3),right=w-30;
        var axis=new java.util.TreeMap<Double,String>();
        for(var value:stations()){
            var station=(CompoundTag)value;
            axis.putIfAbsent(station.getDouble("Mile"),station.getString("Name"));
        }
        long start=now-400,end=now+400;
        for(var line:paths)for(var stop:line.calls){
            axis.putIfAbsent(stop.mileage,stop.station);
            start=Math.min(start,stop.tick);
            end=Math.max(end,stop.tick);
        }
        if(axis.isEmpty() || paths.isEmpty()){
            text(g,label("no_events"),22,96,w-44,MUTED);
            return;
        }
        long step=200;
        int intervals=Math.max(2,(right-left)/49);
        while((end-start)>step*intervals)step*=2;
        long origin=Math.max(0,Math.floorDiv(start,step)*step);
        long last=Math.max(origin+step,Math.ceilDiv(end,step)*step);
        java.util.function.LongToIntFunction px=t->left+(int)Math.round((right-left)*(t-origin)/(double)(last-origin));
        double first=axis.firstKey(),range=axis.lastKey()-first;
        java.util.function.DoubleToIntFunction py=distance->range==0?(top+bottom)/2:
            top+(int)Math.round((bottom-top)*(distance-first)/range);
        for(long t=origin;t<=last;t+=step){
            int u=px.applyAsInt(t);
            fill(g,u,top-3,1,bottom-top+7,GRID);
            String stamp=clock(t);
            text(g,stamp,u-font.width(stamp)/2,bottom+9,44,MUTED);
        }
        int prevY=-40;
        for(var entry:axis.entrySet()){
            int v=py.applyAsInt(entry.getKey());
            fill(g,left-3,v,right-left+6,1,GRID);
            if(v-prevY<11)continue;
            String distance=Math.round(entry.getKey())+"m";
            int reserved=w>=400?font.width(distance)+6:0;
            text(g,entry.getValue(),17,v-4,left-26-reserved,TEXT);
            if(reserved>0)right(g,distance,left-8,v-4,reserved,MUTED);
            prevY=v;
        }
        int at=px.applyAsInt(now);
        fill(g,at,top-5,1,bottom-top+11,0xffb1c6bc);
        fill(g,at-2,top-6,5,2,TEXT);
        int otherX=w>=400 ? 212 : 170;
        g.drawManaged(()->{
            stroke(g,18,89,35,89,GOLD,true);
            stroke(g,otherX/2,89,otherX/2+17,89,TEAL,false);
            stroke(g,otherX,89,otherX+17,89,SKY,false);
            for(var line:paths){
                int u=-1,v=-1;
                for(var event:line.calls){
                    int nextX=px.applyAsInt(event.tick), nextY=py.applyAsInt(event.mileage);
                    if(u>=0)stroke(g,u,v,nextX,nextY,line.color(),line.plan);
                    if(line.plan){
                        fill(g,nextX-2,nextY-2,5,5,line.color());
                        fill(g,nextX-1,nextY-1,3,3,INK);
                    }else fill(g,nextX-1,nextY-1,3,3,line.color());
                    if(Math.abs(mouseX-nextX)<=4 && Math.abs(mouseY-nextY)<=4)
                        tip=List.of(Component.literal(line.name+" · "+event.station),
                                Component.literal(label(line.plan?"plan":"actual")+"  "+
                                label(event.departure?"depart":"arrive")+"  "+clock(event.tick)));
                    u=nextX;v=nextY;
                }
            }
        });
        text(g,label("plan"),40,85,otherX/2-44,GOLD);
        text(g,label("actual"),otherX/2+22,85,otherX/2-26,TEAL);
        text(g,label("others"),otherX+22,85,w-otherX-38,SKY);
        if(w>=404){
            String caption=label("distance_time");
            for(var value:rows(train(),"Points")){
                var stop=(CompoundTag)value;
                long actual=stop.getLong("Actual");
                if(actual>0)caption=label("deviation",String.format(Locale.ROOT,"%+.1f",(actual-stop.getLong("Plan"))/20.0));
            }
            right(g,caption,w-18,85,w-otherX-102,MUTED);
        }
    }

    // Guard against a station change between drawing a command and pressing it.
    // The server independently checks the displayed revision, access and interlocking.
    private void order(int order) {
        String token=train().getString("Token");
        if(token.isEmpty() || !token.equals(drawnToken))return;
        if(order==DispatchOrder.LIMIT || order==DispatchOrder.BLOCK || order==DispatchOrder.OPEN){
            if(section().isEmpty())return;
            token+=","+sectionId;
        }
        if(order==DispatchOrder.BLOCK || order==DispatchOrder.OPEN){
            if(confirmation!=order || !token.equals(confirmToken)){
                confirmation=order;
                confirmToken=token;
                tick();
                return;
            }
        }
        confirmation=0;
        if(order==DispatchOrder.PLATFORM)token+=","+platform;
        send.action(NavigationMenu.DISPATCH,token,order,order==DispatchOrder.LIMIT?speedLimit:0);
    }
    private Button command(String key,int order,int u,int v,int width){
        var b=button(orders,tr(key),u,v,width,()->order(order));
        b.setTooltip(Tooltip.create(tr(key+"_tip")));
        return b;
    }
    private int space(){return Math.min(13,Math.max(2,(h-220)/7));}
    private int controlY(){return 94+space();}
    private int chooseY(){return controlY()+18+space();}
    private int sectionY(){return chooseY()+19+space();}
    private int sectionKeys(){return sectionY()+18+space();}
    private void initOrders() {
        int a=(w-26)/4,v=controlY();
        start=command("start",DispatchOrder.START,15,v,a-4);
        hold=command("hold",DispatchOrder.HOLD,15+a,v,a-4);
        first=command("first",DispatchOrder.FIRST,15+2*a,v,a-4);
        auto=command("auto",DispatchOrder.AUTO,15+3*a,v,a-4);
        button(orders,Component.literal("‹"),15,chooseY(),21,()->choose(-1));
        button(orders,Component.literal("›"),w-119,chooseY(),21,()->choose(1));
        assign=command("reassign",DispatchOrder.PLATFORM,w-94,chooseY(),79);
        v=sectionKeys();
        button(orders,Component.literal("‹"),15,sectionY(),21,()->chooseSection(-1));
        button(orders,Component.literal("›"),w-36,sectionY(),21,()->chooseSection(1));
        speed=button(orders,tr("speed",speedLimit),15,v,a-4,()->{speedLimit=1+Math.floorMod(speedLimit-1+(net.minecraft.client.gui.screens.Screen.hasShiftDown()?-1:1)*(net.minecraft.client.gui.screens.Screen.hasControlDown()?10:1),com.vicoleagues.sablehorizon.navigation.RailProfile.MAX/10);tick();});
        speed.setTooltip(Tooltip.create(tr("speed_tip")));
        limit=command("limit",DispatchOrder.LIMIT,15+a,v,a-4);
        block=command("block",DispatchOrder.BLOCK,15+2*a,v,a-4);
        open=command("open",DispatchOrder.OPEN,15+3*a,v,a-4);
    }
    private void drawOrders(GuiGraphics g,CompoundTag t) {
        int v=controlY();
        String direction=t.getBoolean("Held")?"holding":t.getBoolean("First")?"favoured":t.getBoolean("Auto")?"normal":"manual";
        text(g,label(direction),16,v-12-space()/2,w/2-19,t.getBoolean("Held")?STOP:TEAL);
        right(g,label("priority",t.getInt("Priority"))+"    "+queue(t),w-16,v-12-space()/2,w/2-17,GOLD);
        fill(g,40,chooseY(),w-163,18,INK);
        text(g,stationLabel(station()),45,chooseY()+5,w-172,TEXT);
        var s=section();
        String status=s.isEmpty()?"":s.getBoolean("Blocked")?label("blocked"):s.getInt("Limit")>0?label("speed",s.getInt("Limit")):label("free");
        fill(g,40,sectionY(),w-80,18,INK);
        text(g,s.isEmpty()?label("no_section"):label("section",s.getString("From")+" → "+s.getString("To")),45,sectionY()+5,w-158,MUTED);
        right(g,status,w-45,sectionY()+5,64,s.getBoolean("Blocked")?STOP:GOLD);
        if(h>=250)text(g,label(data().getBoolean("CanRule")?"section_help":"rule_permission"),16,sectionKeys()+25,w-32,MUTED);
        if(h>=286)text(g,label("locked_help"),16,sectionKeys()+39,w-32,GOLD);
    }

    private void initSettings() {
        if(cab){
            int half=(w-32)/2;
            policy=button(settings,Component.empty(),16,109,half-2,()->{flexible=!flexible;tick();});
            policy.setTooltip(Tooltip.create(tr("policy_tip")));
            rank=button(settings,Component.empty(),18+half,109,half-2,()->{priority=(priority+1)%4;tick();});
            rank.setTooltip(Tooltip.create(tr("priority_tip")));
        }else{
            int split=w*2/3;
            group=new EditBox(font,x+18,y+108,split-29,18,tr("group"));
            group.setMaxLength(16);
            group.setFilter(s->!s.contains(","));
            group.setTooltip(Tooltip.create(tr("group_tip")));
            length=new EditBox(font,x+split+3,y+108,w-split-22,18,tr("length"));
            length.setMaxLength(3);
            length.setFilter(s->s.matches("[0-9]{0,3}"));
            length.setTooltip(Tooltip.create(tr("length_tip")));
            add.accept(group);settings.add(group);add.accept(length);settings.add(length);
        }
        save=button(settings,tr("save"),w-119,h-65,103,this::saveConfig);
    }
    private void loadConfig() {
        currentConfig=data().getString("Config");
        if(cab){
            if(leg<0 || leg>=stops().size())leg=menu.display.getInt("RailNext");
            flexible=stops().getCompound(leg).getBoolean("AutoPlatform");
            priority=menu.display.getInt("RailPriority");
        }else{
            group.setValue(menu.display.getString("StationGroup"));
            length.setValue(Integer.toString(menu.display.getInt("StationLength")));
        }
    }
    private int capacity(){return length.getValue().isEmpty()?0:Integer.parseInt(length.getValue());}
    private void saveConfig() {
        if(currentConfig.isEmpty() || !currentConfig.equals(data().getString("Config")))return;
        if(cab)send.action(NavigationMenu.DISPATCH,currentConfig+","+priority+","+(flexible?1:0),DispatchOrder.POLICY,leg);
        else send.action(NavigationMenu.DISPATCH,currentConfig+","+group.getValue().strip(),DispatchOrder.GROUP,capacity());
    }
    private boolean mayConfigure() {
        var d=menu.display;
        if(!d.getBoolean("Editable") || currentConfig.isEmpty())return false;
        if(!cab)return !d.getBoolean("Reserved");
        return !stops().isEmpty() && !d.getBoolean("RailAuto") && !d.getBoolean("RailBusy")
            && !d.getBoolean("RailRecording") && d.getInt("RailNotch")==0 && d.getDouble("RailSpeed")<.045;
    }
    private void drawSettings(GuiGraphics g) {
        if(cab && stops().isEmpty()){
            text(g,label("no_service"),17,91,w-32,GOLD);
            return;
        }
        text(g,label(cab?"calling":"group"),17,90,w/2-20,GOLD);
        text(g,label(cab?"rank":"length"),cab?w/2+2:w*2/3+2,90,w/3-17,GOLD);
        var help=font.split(tr(cab?"policy_tip":"group_tip"),w-34);
        int v=138;
        for(var line:help){
            if(v+10>h-69)break;
            g.drawString(font,line,x+17,y+v,MUTED,false);
            v+=12;
        }
        if(v+31<h-66){
            v+=7;
            for(var line:font.split(tr(cab?"priority_tip":"length_tip"),w-34)){
                if(v+10>h-69)break;
                g.drawString(font,line,x+17,y+v,MUTED,false);
                v+=12;
            }
        }
        v+=8;
        var options=cab?stops():stations();
        int count=Math.max(0,(h-68-v)/15);
        int focus=cab?leg:index(options,menu.display.getString("Station"));
        int begin=Math.max(0,Math.min(options.size()-count,focus-count/2));
        for(int i=begin;i<Math.min(options.size(),begin+count);i++,v+=15){
            var s=options.getCompound(i);
            String status=cab?label(s.getBoolean("AutoPlatform")?"dynamic":"fixed")
                    :(s.getString("Group").isEmpty()?label("independent"):s.getString("Group"))+"  ·  "+s.getInt("Length")+" m";
            fill(g,16,v,w-32,14,i==focus?GRID:INK);
            text(g,(i+1)+"   "+s.getString("Name"),20,v+3,w/2-22,i==focus?GOLD:TEXT);
            right(g,status,w-20,v+3,w/2-22,i==focus?TEAL:MUTED);
        }
        boolean editable=mayConfigure();
        String hint=editable?(cab?"leg_hint":"length_hint"):(cab?"standstill":"busy");
        text(g,label(hint),17,h-60,w-147,editable?TEAL:GOLD);
    }

    void tick(){
        for(int i=0;i<tabs.length;i++)tabs[i].active=tab!=i;
        for(var b:orders)b.visible=tab==ORDERS;
        for(var b:settings)b.visible=tab==SETTINGS && (!cab||!stops().isEmpty());
        for(var b:yard)b.visible=tab==YARD;
        prev.visible=next.visible=tab!=SETTINGS || cab;
        prev.active=next.active=tab==SETTINGS?stops().size()>1:trains().size()>1 ||
                !trains().isEmpty() && index(trains(),selected)<0;
        if(!currentConfig.equals(data().getString("Config")))loadConfig();
        boolean editable=mayConfigure();
        if(cab){
            policy.active=rank.active=editable;
            policy.setMessage(tr(flexible?"dynamic":"fixed"));
            rank.setMessage(tr("priority",priority));
            save.active=editable;
        }else{
            group.setEditable(editable);length.setEditable(editable);
            save.active=editable && capacity()>=1 && capacity()<=256;
        }
        var all=trains();
        if(selected.isEmpty()&&!all.isEmpty()){
            String here=data().getString("Local");
            selected=here.isEmpty()?all.getCompound(0).getString("Id"):here;
        }
        var t=train();
        if(platform.isEmpty() && !stations().isEmpty()){
            String id=t.getString("Station");
            platform=stations().getCompound(Math.max(0,index(stations(),id))).getString("Id");
        }
        if(sectionId.isEmpty() && !sections().isEmpty()){
            int match=0;
            for(int i=0;i<sections().size();i++){
                var s=sections().getCompound(i);
                if(s.getString("From").equals(t.getString("From")) && s.getString("To").equals(t.getString("Target"))) {match=i;break;}
            }
            sectionId=sections().getCompound(match).getString("Id");
        }
        boolean control=t.getBoolean("Editable") && !t.getString("Token").isEmpty();
        start.active=control&&!t.getBoolean("Auto");
        hold.active=control&&!t.getBoolean("Held");
        first.active=control&&!t.getBoolean("First");
        auto.active=control;
        assign.active=yardAssign.active=control && !station().isEmpty() && !platform.equals(t.getString("Station"));
        var s=section();
        boolean rule=!t.isEmpty() && !s.isEmpty() && data().getBoolean("CanRule");
        speed.setMessage(tr("speed",speedLimit));
        speed.active=limit.active=rule&&!s.getBoolean("Blocked");
        block.active=rule&&!s.getBoolean("Blocked");
        open.active=rule&&(s.getBoolean("Blocked")||s.getInt("Limit")>0);
        if(!confirmToken.equals(t.getString("Token")+","+sectionId))confirmation=0;
        block.setMessage(tr(confirmation==DispatchOrder.BLOCK?"confirm":"block"));
        open.setMessage(tr(confirmation==DispatchOrder.OPEN?"confirm":"open"));
    }

    private String queue(CompoundTag t){
        return t.getInt("Queue")>0?label("queue",t.getInt("Queue")):label("clear");
    }
    private String stationLabel(CompoundTag s){
        if(s.isEmpty())return label("choose");
        return s.getString("Name")+"  ·  "+Component.translatable("sablehorizon.rail.to_"+s.getString("Direction")).getString()
               +"  ·  "+s.getInt("Length")+" m";
    }
    private String section(CompoundTag t){
        return (t.getString("From").isEmpty()?"—":t.getString("From"))+" → "+t.getString("Target");
    }
    private List<Trace> traces() {
        var paths=new ArrayList<Trace>();
        var all=stations();
        for(var value:trains()){
            var t=(CompoundTag)value;
            boolean current=t.getString("Id").equals(selected);
            for(boolean plan:new boolean[]{true,false}){
                var stops=new ArrayList<Call>();
                for(var event:rows(t,"Points")){
                    var point=(CompoundTag)event;
                    var station=all.getCompound(index(all,point.getString("Station")));
                    long when=point.getLong(plan?"Plan":"Actual");
                    if(station.isEmpty() || when<=0)continue;
                    stops.add(new Call(station.getString("Name"),station.getDouble("Mile"),when,point.getBoolean("Depart")));
                }
                if(!stops.isEmpty())paths.add(new Trace(t.getString("Name"),stops,plan,current));
            }
        }
        paths.sort(java.util.Comparator.comparing(Trace::current));
        return paths;
    }

    private int yardSpace(){return h-166-Math.min(trains().size(),2)*14;}
    private int perPage(){return Math.max(1,yardSpace()/16);}
    private int firstStation(){return Math.max(0,index(stations(),platform))/perPage()*perPage();}
    private int rowHeight(){return Math.min(26,yardSpace()/Math.max(1,Math.min(perPage(),stations().size())));}
    private int stationAt(int u,int v){
        if(u<14 || u>=w-14 || v<98 || v>=h-67)return -1;
        int i=(v-98)/Math.max(1,rowHeight());
        return i<perPage() && i+firstStation()<stations().size()?i+firstStation():-1;
    }
    boolean click(double mouseX,double mouseY,int button){
        if(tab!=YARD || button!=0)return false;
        int i=stationAt((int)mouseX-x,(int)mouseY-y);
        if(i<0)return false;
        platform=stations().getCompound(i).getString("Id");
        tick();
        return true;
    }
    private void drawYard(GuiGraphics g,CompoundTag t,int mouseX,int mouseY){
        int aspect=t.isEmpty()?-1:t.getInt("Aspect");
        int light=switch(aspect){case 0->STOP;case 1->GOLD;case 2->TEAL;default->MUTED;};
        fill(g,16,83,13,11,INK);
        fill(g,19,85,7,7,light);
        String signal=aspect<0?"no_signal":"aspect"+aspect;
        text(g,Component.translatable("sablehorizon.rail."+signal,(int)Math.ceil(t.getDouble("SignalDistance"))).getString(),
                34,84,w/2-39,light);
        int fork=t.isEmpty()?-1:t.getInt("Fork");
        String route=label(fork==2?"right":fork==1?"left":fork==0?"straight":"no_turn");
        right(g,route+"  ·  "+label(t.getBoolean("Locked")?"locked":"unlocked"),w-17,84,w/2,
                t.getBoolean("Locked")?GOLD:MUTED);
        int first=firstStation(),step=rowHeight(),hover=stationAt(mouseX,mouseY);
        var all=stations();
        for(int i=first;i<Math.min(first+perPage(),all.size());i++){
            var s=all.getCompound(i);
            int v=98+(i-first)*step,mid=v+step/2,a=w/3,b=w-105;
            boolean active=s.getString("Id").equals(platform);
            boolean occupied=s.getBoolean("Occupied"),reserved=s.getBoolean("Reserved");
            int trackColor=occupied?STOP:reserved?GOLD:0xff719499;
            fill(g,14,v,w-28,step-1,i==hover?0xff34545a:active?0xff274747:INK);
            if(active)fill(g,14,v,2,step-1,TEAL);
            text(g,s.getString("Name"),21,mid-4,a-25,active?TEXT:MUTED);
            fill(g,a,mid,b-a,2,trackColor);
            fill(g,a+8,mid-4,b-a-16,1,trackColor);
            if(occupied)fill(g,(a+b)/2-10,mid-2,20,6,STOP);
            if(s.getBoolean("Powered"))fill(g,b-8,mid-3,6,7,TEAL);
            text(g,label(s.getBoolean("Powered")?"docked":occupied?"occupied":reserved?"reserved":"empty"),b+6,mid-4,55,trackColor);
            right(g,s.getInt("Queue")>0?label("q",s.getInt("Queue")):"—",w-20,mid-4,30,MUTED);
            if(i==hover && mouseX<a){
                var owner=trains().getCompound(index(trains(),s.getString("Owner")));
                tip=List.of(Component.literal(stationLabel(s)),
                        Component.literal((s.getString("Group").isEmpty()?label("independent"):s.getString("Group"))
                            +"   X "+s.getInt("X")+"   Z "+s.getInt("Z")),
                        Component.literal((owner.isEmpty()?"":owner.getString("Name")+"  ·  ")+queue(s)));
            }
        }
        // Timetable legs and the selected train's lock state are distinct
        // from occupancy at a platform. Keep them visible even at GUI scale 3.
        var allTrains=trains();
        for(int i=0;i<Math.min(2,allTrains.size());i++){
            int ix=Math.floorMod(index(allTrains,selected)+i,allTrains.size());
            var run=allTrains.getCompound(ix);
            int v=h-68-(Math.min(2,allTrains.size())-i)*14;
            fill(g,14,v,w-28,13,INK);
            text(g,run.getString("Name"),19,v+2,w/3-23,i==0?TEAL:SKY);
            text(g,section(run),w/3,v+2,w*2/3-92,TEXT);
            String status=run.getBoolean("Blocked")?"blocked":run.getBoolean("Arrived")?"docked":
                run.getBoolean("Locked")?"locked":run.getDouble("Speed")>.05?"in_transit":"waiting";
            right(g,label(status),w-18,v+2,68,status.equals("blocked")?STOP:GOLD);
        }
        text(g,stationLabel(station()),64,h-59,w-166,GOLD);
    }

    private void drawTrain(GuiGraphics g,CompoundTag t) {
        if(tab==SETTINGS){
            var d=menu.display;
            String name=cab?stops().isEmpty()?label("no_service"):
                    (leg+1)+" / "+stops().size()+"   "+stops().getCompound(leg).getString("Name"):d.getString("Name");
            text(g,name,cab?42:16,61,w-84,GOLD);
            return;
        }
        if(t.isEmpty()){
            text(g,label(trains().isEmpty()?"no_trains":"missing"),42,61,w-84,GOLD);
            return;
        }
        String name=(index(trains(),selected)+1)+" / "+trains().size()+"   "+t.getString("Name");
        String pos=one(t.getDouble("Speed"))+" m/s   X "+Math.round(t.getDouble("X"))+"   Z "+Math.round(t.getDouble("Z"));
        int width=Math.min(w/2,font.width(pos));
        text(g,name,41,61,w-89-width,TEAL);
        right(g,pos,w-41,61,width,MUTED);
        long eta=t.getLong("Eta");
        String status=t.getBoolean("Arrived")?label("docked"):label("eta",eta>0?clock(eta):"—");
        String range=t.getDouble("Distance")<0?"":"  ·  "+one(t.getDouble("Distance"))+" m";
        String state=status+range;
        int reserved=Math.min(w/2,font.width(state));
        text(g,section(t),13,h-38,w-33-reserved,TEXT);
        right(g,state,w-13,h-38,reserved,TEAL);
        String reason=t.getString("Reason");
        String mode=label(t.getBoolean("Held")?"holding":t.getBoolean("First")?"favoured":t.getBoolean("Auto")?"normal":"manual");
        String limits=t.getBoolean("Blocked")?label("blocked"):t.getInt("Limit")>0?label("speed",t.getInt("Limit")):"";
        text(g,mode+"  ·  "+(reason.isEmpty()?queue(t):Component.translatable(reason).getString()),13,h-26,
                w-31-font.width(limits),reason.isEmpty()?MUTED:GOLD);
        right(g,limits,w-13,h-26,90,GOLD);
    }
    void draw(GuiGraphics g,int mouseX,int mouseY) {
        tip=List.of();
        var d=data();
        var t=train();
        drawnToken=t.getString("Token");
        long now=d.getLong("Time");
        fill(g,3,3,w-6,24,0xff785831);
        fill(g,4,26,w-8,1,0xffad8950);
        fill(g,13,10,14,2,GOLD);fill(g,13,18,14,2,GOLD);
        for(int i=0;i<7;i++)fill(g,13+i,11+i,3,2,TEAL);
        text(g,label("title"),34,10,w-195,TEXT);
        right(g,clock(now),w-113,10,52,GOLD);
        fill(g,12+tab*column(),50,column()-4,2,TEAL);
        fill(g,12,78,w-24,h-120,PANEL);
        drawTrain(g,t);
        if(d.isEmpty()){
            text(g,label("loading"),18,94,w-36,GOLD);
            return;
        }
        switch(tab) {
            case GRAPH -> graph(g,traces(),now,mouseX-x,mouseY-y);
            case YARD -> drawYard(g,t,mouseX-x,mouseY-y);
            case ORDERS -> drawOrders(g,t);
            case SETTINGS -> drawSettings(g);
        }
    }
}
