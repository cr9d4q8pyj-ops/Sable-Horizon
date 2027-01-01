package com.vicoleagues.sablehorizon.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.ClientMapData.Chart;
import com.vicoleagues.sablehorizon.navigation.ClientMapData.Segment;
import com.vicoleagues.sablehorizon.navigation.ClientMapData.Station;
import com.vicoleagues.sablehorizon.navigation.ClientMapData.Vehicle;
import com.vicoleagues.sablehorizon.navigation.ClientMapData;
import com.vicoleagues.sablehorizon.navigation.MapNetwork;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector2i;

/** Optional Xaero overlay, using the same camera accessors as Create's train integration. */
@EventBusSubscriber(modid=SableHorizon.ID,value=Dist.CLIENT)
public final class AirshipMapOverlay {
    private static boolean enabled=true,settingsLoaded,failed;
    private static long lastRequest=Long.MIN_VALUE;
    private static Screen lastScreen;
    private static String requestedDimension="";
    private static Method cameraX,cameraZ,mapScale,processor;
    private static final int BUTTON_X=3,BUTTON_Y=54;
    private record View(double x,double z,double scale,String dimension) {}
    private static boolean map(Screen screen){return screen!=null&&screen.getClass().getName().equals("xaero.map.gui.GuiMap");}
    private static View view(Screen screen)throws ReflectiveOperationException{
        if(cameraX==null){
            var type=screen.getClass();cameraX=type.getMethod("create$getCameraX");cameraZ=type.getMethod("create$getCameraZ");
            mapScale=type.getMethod("create$getScale");processor=type.getMethod("create$getMapProcessor");
        }
        Object process=processor.invoke(screen);
        if(process==null)return null;
        Object world=process.getClass().getMethod("getMapWorld").invoke(process);
        if(world==null)return null;
        Object dimension=world.getClass().getMethod("getCurrentDimension").invoke(world);
        if(dimension==null)return null;
        var key=(ResourceKey<?>)dimension.getClass().getMethod("getDimId").invoke(dimension);
        if(key==null)return null;
        var window=Minecraft.getInstance().getWindow();
        double scale=((Number)mapScale.invoke(screen)).doubleValue()*window.getGuiScaledWidth()/window.getWidth();
        return new View(((Number)cameraX.invoke(screen)).doubleValue(),((Number)cameraZ.invoke(screen)).doubleValue(),scale,key.location().toString());
    }
    @SubscribeEvent public static void init(ScreenEvent.Init.Post event){
        if(!map(event.getScreen()))return;
        loadSettings();
        var button=Button.builder(label(),b->{enabled=!enabled;b.setMessage(label());saveSettings();lastRequest=Long.MIN_VALUE;})
                .bounds(BUTTON_X,BUTTON_Y,72,18).build();
        button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("sablehorizon.map.toggle")));
        event.addListener(button);
    }
    public static void validateXaero(){
        if(!net.neoforged.fml.ModList.get().isLoaded("xaeroworldmap"))return;
        try{
            var loader=AirshipMapOverlay.class.getClassLoader();var type=Class.forName("xaero.map.gui.GuiMap",false,loader);
            for(String name:List.of("create$getCameraX","create$getCameraZ","create$getScale","create$getMapProcessor"))type.getMethod(name);
            Class<?> process=type.getMethod("create$getMapProcessor").getReturnType();
            Class<?> world=process.getMethod("getMapWorld").getReturnType();
            world.getMethod("getCurrentDimension").getReturnType().getMethod("getDimId");
            SableHorizon.LOG.info("Xaero airship overlay camera bridge verified; optional overlay ready");
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);}
    }
    private static Component label(){return Component.translatable(enabled?"sablehorizon.map.toggle_on":"sablehorizon.map.toggle_off");}
    private static void loadSettings(){
        if(settingsLoaded)return;settingsLoaded=true;var path=FMLPaths.CONFIGDIR.get().resolve("sablehorizon-map.properties");
        if(Files.exists(path))try(var input=Files.newInputStream(path)){var p=new Properties();p.load(input);enabled=Boolean.parseBoolean(p.getProperty("enabled","true"));}
        catch(java.io.IOException error){SableHorizon.LOG.warn("Could not read airship map settings",error);}
    }
    private static void saveSettings(){
        try{var path=FMLPaths.CONFIGDIR.get().resolve("sablehorizon-map.properties");Files.createDirectories(path.getParent());
            var p=new Properties();p.setProperty("enabled",Boolean.toString(enabled));try(var output=Files.newOutputStream(path)){p.store(output,"Sable Horizon airship map overlay");}}
        catch(java.io.IOException error){SableHorizon.LOG.warn("Could not save airship map settings",error);}
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){ClientMapData.clear();lastScreen=null;lastRequest=Long.MIN_VALUE;requestedDimension="";}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(failed||!enabled||mc.player==null||mc.level==null||!map(mc.screen)){lastScreen=null;return;}
        try{
            var view=view(mc.screen);
            if(view==null)return;
            long tick=mc.level.getGameTime();
            if(lastScreen!=mc.screen||!requestedDimension.equals(view.dimension)||lastRequest==Long.MIN_VALUE||tick<lastRequest||tick-lastRequest>=20){
                lastScreen=mc.screen;requestedDimension=view.dimension;lastRequest=tick;
                PacketDistributor.sendToServer(new MapNetwork.Request(view.dimension));
            }
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);}
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Post event){
        if(failed||!enabled||!map(event.getScreen()))return;
        try{draw(event.getGuiGraphics(),event.getScreen(),event.getMouseX(),event.getMouseY(),view(event.getScreen()));}
        catch(ReflectiveOperationException|RuntimeException error){disable(error);}
    }
    private static void disable(Exception error){failed=true;SableHorizon.LOG.warn("Xaero airship overlay disabled: camera API unavailable; flights continue normally",error);}
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(SableHorizon.ID,"textures/gui/air_chart.png");
    private static final int INK=0xef0e1d30, SKY=0xff55f3ff, GOLD=0xffffc455, LIGHT=0xffdbe9f2;

    // Order matches tools/map_icons.py. Names select artwork only, never flight logic.
    private enum Symbol { PLANE, S1, DC3, L9, AIRSHIP, AIRPORT, BERTH, VIA, RAIL_STATION, TRAIN }
    private static Symbol symbol(Vehicle v){
        if(!v.plane())return Symbol.AIRSHIP;
        String name=v.data().getString("Name").strip().toUpperCase(Locale.ROOT);
        if(name.equals("S1")||name.endsWith(" S1"))return Symbol.S1;
        if(name.equals("DC-3")||name.endsWith(" DC-3"))return Symbol.DC3;
        if(name.equals("L9")||name.endsWith(" L9"))return Symbol.L9;
        return Symbol.PLANE;
    }
    private static final int[] LIVERIES={0xff56e2be,0xff86bcff,0xffff7954,0xffffd277,
            0xffc79aff,0xffd5e774,0xffff99ae,0xff88dfec};
    private static int trainColor(CompoundTag data) {
        return LIVERIES[Math.floorMod(data.getInt("Livery"),LIVERIES.length)];
    }
    private static int shaded(int color) {
        return 0xff000000|((color&0xfcfcfc)>>2)*3;
    }
    private record Marker(int index,Symbol symbol,CompoundTag data,double x,double y,double size,double heading){
        boolean craft(){return symbol==Symbol.TRAIN||symbol.ordinal()<=Symbol.AIRSHIP.ordinal();}
        boolean plane(){return symbol.ordinal()<Symbol.AIRSHIP.ordinal();}
        int color(){return symbol==Symbol.TRAIN?trainColor(data):symbol==Symbol.RAIL_STATION?0xffff926b:plane()||symbol==Symbol.AIRPORT?SKY:GOLD;}
    }
    private static void draw(GuiGraphics g,Screen screen,int mouseX,int mouseY,View view){
        var chart=ClientMapData.chart();
        if(view==null||!chart.dimension().equals(view.dimension)||!Double.isFinite(view.scale)||view.scale<=0)return;
        var window=Minecraft.getInstance().getWindow();
        double pixels=window.getScreenWidth()/(double)window.getGuiScaledWidth();
        var p=new MapProjection(view.x,view.z,view.scale,pixels,screen.width,screen.height);
        var frame=new Frame(g,p,chart,mouseX,mouseY);
        g.enableScissor(0,0,screen.width,screen.height);
        try{
            frame.render();
        }finally{g.disableScissor();}
        if(frame.hover!=null)frame.tooltip();
    }

    /** All widths and collision margins are in window pixels, including on Retina. */
    private static final class Frame {
        final GuiGraphics g;
        final Chart chart;
        final MapProjection p;
        final int mx,my;
        final double pixel,zoom;
        private record Label(Marker marker,String text,double x,double y,double scale,int width,int height) {}
        final List<Label> labels=new ArrayList<>();
        final List<Marker> markers=new ArrayList<>();
        final double[] x,y;
        final BitSet occupied=new BitSet();
        final int columns;
        Marker hover;
        Vehicle focus;
        double nearest=Double.MAX_VALUE;

        Frame(GuiGraphics g,MapProjection p,Chart chart,int mx,int my){
            this.g=g;this.p=p;this.chart=chart;this.mx=mx;this.my=my;
            pixel=1/p.pixelsPerGui();zoom=p.scale()/pixel;
            columns=2+(int)(p.width()/pixel/4);
            x=new double[chart.stations().size()];y=new double[x.length];
        }
        void render(){
            // Reserve both the Create train widget and our toggle in the upper left.
            reserve(0,0,BUTTON_X+74,BUTTON_Y+20,true);
            double craftSize=pixel*Math.clamp(23+zoom*6,24,40);
            // A settled ship shares its exact chart coordinates with the anchor.
            // Keep the anchor as a small adjacent badge, preserving route geometry.
            var moorings=new BitSet(x.length);
            for(var v:chart.vehicles())if(v.active()&&v.moored()&&v.from()>=0)moorings.set(v.from());
            for(int i=0;i<x.length;i++){
                Station node=chart.stations().get(i);
                var row=node.data();
                x[i]=p.x(row.getInt("X")+.5);y[i]=p.y(row.getInt("Z")+.5);
                if(com.vicoleagues.sablehorizon.navigation.TransportMode.load(row)==com.vicoleagues.sablehorizon.navigation.TransportMode.RAIL){
                    if(row.contains("TrackX")){
                        x[i]=p.x(row.getInt("TrackX")+.5);y[i]=p.y(row.getInt("TrackZ")+.5);
                    }
                    mark(new Marker(i,Symbol.RAIL_STATION,row,x[i],y[i],pixel*Math.clamp(14+zoom*4,14,24),0));
                    continue;
                }
                boolean airport=node.airport();
                Symbol symbol=node.waypoint()?Symbol.VIA:airport?Symbol.AIRPORT:Symbol.BERTH;
                double size=pixel*(node.waypoint()?Math.clamp(8+zoom*3,9,16):Math.clamp(14+zoom*5,15,26));
                if(moorings.get(i)&&symbol==Symbol.BERTH)
                    mark(new Marker(i,symbol,row,x[i]-.57*craftSize,y[i]+.34*craftSize,craftSize*.62,0));
                else mark(new Marker(i,symbol,row,x[i],y[i],size,airport&&!node.waypoint()?row.getInt("Strip")*10:0));
            }
            for(int i=0;i<chart.vehicles().size();i++){
                Vehicle v=chart.vehicles().get(i);
                var row=v.data();
                mark(new Marker(i,symbol(v),row,p.x(row.getDouble("X")),p.y(row.getDouble("Z")),craftSize,row.getDouble("Yaw")));
            }
            for(int i=0;i<chart.trains().size();i++){
                var row=chart.trains().get(i).data();
                mark(new Marker(i,Symbol.TRAIN,row,p.x(row.getDouble("X")),p.y(row.getDouble("Z")),craftSize,0));
            }
            // Hit-test ship names before drawing the routes, so hovering the
            // name is equivalent to hovering the hull.
            if(hover!=null)label(hover);
            if(zoom>=.55)for(var m:markers)if(m!=hover&&(m.symbol==Symbol.AIRSHIP||m.symbol==Symbol.TRAIN))label(m);
            // Select by vessel, never by station name. The same station can be a
            // via on this schedule and a dock on a different one.
            if(hover!=null&&hover.symbol==Symbol.AIRSHIP){
                var ship=chart.vehicles().get(hover.index);
                if(ship.active())focus=ship;
            }
            if(!chart.segments().isEmpty()||!markers.isEmpty()||!chart.trains().isEmpty()){
                // One batch for line casings, strokes and directional chevrons.
                var batch=g.bufferSource().getBuffer(RenderType.gui());
                var matrix=g.pose().last().pose();
                int selectedTrain=hover!=null && hover.symbol==Symbol.TRAIN?hover.index:-1;
                for(boolean active:new boolean[]{false,true})
                    for(int i=0;i<chart.trains().size();i++)if(i!=selectedTrain)railRoute(batch,matrix,i,active);
                for(Segment edge:chart.segments())if(focus==null||!focus.uses(edge))route(batch,matrix,edge);
                if(focus!=null)for(Segment edge:chart.segments())if(focus.uses(edge))route(batch,matrix,edge);
                if(selectedTrain>=0){
                    railRoute(batch,matrix,selectedTrain,false);
                    railRoute(batch,matrix,selectedTrain,true);
                }
                for(Marker m:markers)if(!m.craft())dockPointer(batch,matrix,m);
                g.flush();
            }
            for(var m:markers)if(m!=hover)icon(m);
            if(hover!=null)icon(hover);
            if(focus!=null)for(var m:markers)if(linked(m))label(m);
            for(var m:markers)if(m!=hover&&!m.craft()&&!linked(m)&&m.symbol!=Symbol.VIA&&zoom>=.14)label(m);
            if(zoom>=.55)for(var m:markers)if(m!=hover&&m.plane())label(m);
            for(var label:labels)paint(label);
        }
        void railRoute(VertexConsumer out,Matrix4f mat,int index,boolean active){
            boolean focusTrain=hover!=null && hover.symbol==Symbol.TRAIN;
            boolean picked=focusTrain && hover.index==index;
            for(var line:chart.trains().get(index).lines()){
                if(line.active()!=active)continue;
                var xy=line.xz();
                int color=trainColor(chart.trains().get(index).data());
                int ink=focusTrain&&!picked?0xff657583:active||picked?color:shaded(color);
                double width=pixel*(picked?(active?4.4:3.4):active?3:1.9);
                for(int i=2;i<xy.length;i+=2){
                    double a=p.x(xy[i-2]*.25),b=p.y(xy[i-1]*.25),dx=p.x(xy[i]*.25)-a,dy=p.y(xy[i+1]*.25)-b;
                    double[] clip=p.clip(a,b,dx,dy);
                    if(clip==null || Math.hypot(dx,dy)*(clip[1]-clip[0])<.01)continue;
                    double left=a+dx*clip[0],top=b+dy*clip[0],right=a+dx*clip[1],bottom=b+dy*clip[1];
                    line(out,mat,left,top,right,bottom,width+1.6*pixel,INK);
                    line(out,mat,left,top,right,bottom,width,ink);
                }
            }
        }
        void mark(Marker m){
            double radius=m.size*.5;
            if(!p.visible(m.x,m.y,radius)||!Double.isFinite(m.x+m.y+m.heading)
                    ||m.x-radius<BUTTON_X+74&&m.y-radius<BUTTON_Y+20)return;
            markers.add(m);
            reserve(m.x-radius,m.y-radius,m.x+radius,m.y+radius,true);
            double distance=Math.hypot(mx-m.x,my-m.y);
            if(distance<=radius+3*pixel&&(distance<=nearest||m.craft()&&hover!=null&&!hover.craft())){
                hover=m;nearest=distance;
            }
        }
        // Four-pixel cells avoid quadratic label-vs-icon scans in a dense hub.
        boolean reserve(double left,double top,double right,double bottom,boolean write){
            int a=Math.max(0,(int)(left/pixel/4)),b=Math.min(columns,(int)(right/pixel/4)+1);
            int min=Math.max(0,(int)(top/pixel/4)),max=(int)(Math.min(bottom,p.height())/pixel/4);
            for(int j=min;j<=max;j++){
                int start=j*columns+a,end=j*columns+b;
                if(write)occupied.set(start,end);
                else {
                    int next=occupied.nextSetBit(start);
                    if(next>=0&&next<end)return false;
                }
            }
            return true;
        }
        boolean linked(Marker m){return !m.craft()&&focus!=null&&focus.visits(m.index);}
        Symbol displayed(Marker m){
            return linked(m)?(focus.passes(m.index)?Symbol.VIA:Symbol.BERTH):m.symbol;
        }
        void dockPointer(VertexConsumer out,Matrix4f matrix,Marker m){
            if(displayed(m)!=Symbol.BERTH||!m.data.contains("DockBearing"))return;
            double angle=Math.toRadians(m.data.getInt("DockBearing"));
            double dx=Math.sin(angle),dy=-Math.cos(angle);
            double r=m.size*.5+7*pixel;
            double tx=m.x+dx*r,ty=m.y+dy*r;
            for(int pass=0;pass<2;pass++)for(int s=-1;s<=1;s+=2)
                line(out,matrix,tx,ty,tx-(dx*5+dy*4*s)*pixel,ty-(dy*5-dx*4*s)*pixel,
                        pixel*(pass==0?4:2),pass==0?INK:GOLD);
        }
        void icon(Marker m){
            double size=m.size+(m==hover||linked(m)?4*pixel:0);
            int tile=displayed(m).ordinal();
            g.pose().pushPose();
            try{
                g.pose().translate(m.x,m.y,0);
                if(m.heading!=0&&!linked(m))g.pose().mulPose(Axis.ZP.rotationDegrees((float)m.heading));
                g.pose().scale((float)(size/32),(float)(size/32),1);
                if(m.symbol==Symbol.TRAIN || m.symbol==Symbol.RAIL_STATION){
                    // Brass headlamp and paired windscreens. A platform has a square sign.
                    if(m.symbol==Symbol.TRAIN){
                        g.fill(-13,-12,13,11,INK);g.fill(-10,-15,10,-12,INK);
                        g.fill(-10,-10,10,8,shaded(m.color()));g.fill(-8,-13,8,-9,m.color());
                        g.fill(-8,-7,-1,-1,LIGHT);g.fill(1,-7,8,-1,LIGHT);
                        g.fill(-3,1,3,6,0xffffde93);
                        g.fill(-10,10,-5,14,INK);g.fill(5,10,10,14,INK);
                    }else{
                        g.fill(-13,-13,13,13,INK);g.fill(-10,-10,10,10,0xffff895f);
                        g.fill(-5,-8,-2,8,INK);g.fill(2,-8,5,8,INK);
                        g.fill(-8,-5,8,-2,INK);g.fill(-8,2,8,5,INK);
                    }
                    return;
                }
                g.blit(ATLAS,-16,-16,tile%4*32f,tile/4*32f,32,32,128,64);
            }finally{g.pose().popPose();}
        }
        void label(Marker m){
            var font=Minecraft.getInstance().font;
            double textScale=pixel*(zoom>=1?14:12)/font.lineHeight;
            String text=font.plainSubstrByWidth(m.data.getString("Name"),100);
            if(text.isBlank())return;
            if(m.symbol==Symbol.AIRSHIP){
                Vehicle v=chart.vehicles().get(m.index);
                if(v.active()){
                    String state=m.data.getString("State");
                    Component tag=switch(state){
                        case "WAITING_BERTH","TERRAIN_PENDING","TERRAIN_BLOCKED","TERRAIN_LIMIT","RECOVERING" ->
                                Component.translatable("sablehorizon.navigation.state."+state);
                        default -> Component.translatable(v.moored()?"sablehorizon.map.moored":"sablehorizon.map.in_flight");
                    };
                    text=font.plainSubstrByWidth(text,74)+" · "+font.plainSubstrByWidth(tag.getString(),56);
                }
            }
            int w=font.width(text)+6,h=font.lineHeight+4;
            double width=w*textScale,height=h*textScale,gap=m.size*.5+5*pixel;
            if(displayed(m)==Symbol.BERTH)gap+=9*pixel;

            for(int side=0;side<4;side++){
                double l=m.x+switch(side){case 0->gap;case 1->-gap-width;default->-width/2;};
                double t=m.y+switch(side){case 2->gap;case 3->-gap-height;default->-height/2;};
                if(l<0||t<0||l+width>p.width()||t+height>p.height()||!reserve(l,t,l+width,t+height,false))continue;
                reserve(l,t,l+width,t+height,true);
                if(hover==null&&mx>=l&&mx<l+width&&my>=t&&my<t+height)hover=m;
                labels.add(new Label(m,text,l,t,textScale,w,h));
                break;
            }
        }
        void paint(Label label){
            var m=label.marker;
            g.pose().pushPose();
            try{
                g.pose().translate(label.x,label.y,0);
                g.pose().scale((float)label.scale,(float)label.scale,1);
                g.fill(0,0,label.width,label.height,INK);
                g.fill(0,0,1,label.height,linked(m)?GOLD:m.color());
                g.drawString(Minecraft.getInstance().font,label.text,3,2,linked(m)?0xffffdf8a:m.craft()?m.color():0xfffff8e7,false);
            }finally{g.pose().popPose();}
        }
        // Vanilla's right-of-pointer placement can cover a plane on the adjacent
        // stand. Try above and below first, using the same occupied cells as labels.
        void tooltip(){
            var font=Minecraft.getInstance().font;
            var lines=details(hover).stream().flatMap(c->font.split(c,Math.max(80,p.width()/2)).stream()).toList();
            g.renderTooltip(font,lines,(sw,sh,x,y,w,h)->{
                int gap=(int)Math.ceil(hover.size*.5)+10;
                int cx=(int)hover.x,cy=(int)hover.y;
                int left=Math.clamp(cx-w/2,6,Math.max(6,sw-w-6));
                int above=cy-gap-h,below=cy+gap;
                for(int top:new int[]{above,below})for(int l:new int[]{left,cx+gap,cx-gap-w}){
                    if(top>=6&&top+h<=sh-6&&l>=6&&l+w<=sw-6&&reserve(l-4,top-4,l+w+4,top+h+4,false))
                        return new Vector2i(l,top);
                }
                int top=above>=6?above:below;
                return new Vector2i(left,Math.clamp(top,6,Math.max(6,sh-h-6)));
            },mx,my);
        }
        List<Component> details(Marker m){
            var row=m.data;
            var lines=new ArrayList<Component>();
            if(m.symbol==Symbol.TRAIN||m.symbol==Symbol.RAIL_STATION){
                lines.add(Component.literal(row.getString("Name")).withColor(m.color()&0xffffff));
                if(m.symbol==Symbol.TRAIN){
                    lines.add(Component.translatable("sablehorizon.rail.radar_stats",row.getInt("Cars"),number(row.getDouble("Speed")),row.getString("Next")));
                    if(row.contains("RailLegSpeed"))lines.add(Component.translatable("sablehorizon.rail.chart_limit",
                            number(row.getDouble("RailLegSpeed")),(row.getBoolean("RailUnlimited")?"MAX ":"")+number(row.getDouble("RailCruise")),row.getInt("RailCommand")));
                    if(!row.getString("Fault").isEmpty())lines.add(Component.translatable(row.getString("Fault")));
                    if(row.getBoolean("ChartGap"))lines.add(Component.translatable("sablehorizon.rail.gap"));
                }else lines.add(Component.translatable("sablehorizon.mode.rail").append(" · "+row.getInt("X")+", "+row.getInt("Z")));
                return lines;
            }
            String key=switch(m.symbol){
                case AIRPORT->"airport"; case BERTH->"station"; case VIA->"waypoint";
                case AIRSHIP->"vehicle"; default->"plane";
            };
            lines.add(Component.translatable("sablehorizon.map."+key,row.getString("Name")).withColor(m.color()&0xffffff));
            if(!m.craft()){
                if(m.symbol==Symbol.AIRPORT&&row.contains("Strip"))
                    lines.add(Component.translatable("sablehorizon.airport.runway",String.format(Locale.ROOT,"%02d",row.getInt("Strip"))));
                if(m.symbol==Symbol.BERTH&&row.contains("DockBearing"))
                    lines.add(Component.translatable("sablehorizon.map.docking",bearing(row.getInt("DockBearing"))));
                double altitude=row.getDouble("Y");
                String height=altitude==Math.rint(altitude)?Integer.toString((int)altitude):Double.toString(altitude);
                lines.add(Component.literal(row.getInt("X")+", "+height+", "+row.getInt("Z")));
                return lines;
            }
            Vehicle v=chart.vehicles().get(m.index);
            var state=Component.translatable("sablehorizon.navigation.state."+row.getString("State"));
            if(v.active()&&row.getInt("Queue")>0)
                state.append(" · ").append(Component.translatable("sablehorizon.berth.rank",row.getInt("Queue")));
            lines.add(state);
            if(v.plane()){
                if(v.to()>=0)lines.add(Component.translatable("sablehorizon.map.next",name(v.to())));
                lines.add(Component.translatable("sablehorizon.map.height",number(row.getDouble("Y"))));
                if(v.active()&&row.contains("Speed"))lines.add(Component.translatable("sablehorizon.map.speed",number(row.getDouble("Speed"))));
            }else airship(lines,v);
            if(row.getBoolean("Stale"))lines.add(Component.translatable("sablehorizon.map.stale"));
            if(!row.getString("Fault").isEmpty())lines.add(Component.literal(row.getString("Fault")));
            return lines;
        }

        String name(int index){
            return chart.stations().get(index).data().getString("Name");
        }
        static String number(double value){return String.format(Locale.ROOT,"%.1f",value);}
        static String bearing(double degrees){return String.format(Locale.ROOT,"%03d",Math.floorMod(Math.round(degrees),360));}
        void airship(List<Component> lines,Vehicle v){
            var row=v.data();
            if(v.to()>=0){
                Component route;
                if(v.via()&&v.dock()>=0)route=Component.translatable("sablehorizon.map.via_dock",name(v.to()),name(v.dock()));
                else route=Component.translatable(v.via()?"sablehorizon.map.waypoint":"sablehorizon.map.next_dock",name(v.to()));
                lines.add(route.copy().withColor(GOLD&0xffffff));
            }
            String y=number(row.getDouble("Y"));
            // Old servers only sent the just-completed leg while holding. Do not
            // relabel that leg's limits as the destination's settings.
            if(!v.active()||v.moored()&&!row.contains("LegY")){
                lines.add(Component.translatable("sablehorizon.map.height",y));
                return;
            }
            var heading=Component.translatable("sablehorizon.map.course",bearing(row.getDouble("Yaw")));
            if(v.dock()>=0){
                var dock=chart.stations().get(v.dock()).data();
                if(dock.contains("DockBearing"))heading.append(" · ").append(Component.translatable("sablehorizon.map.docking",bearing(dock.getInt("DockBearing"))));
            }
            lines.add(heading);
            lines.add(Component.translatable("sablehorizon.map.cruise",y,row.getInt(row.contains("LegY")?"LegY":"CruiseY")));
            lines.add(Component.translatable("sablehorizon.map.leg_speed",number(row.getDouble("Speed")),
                    com.vicoleagues.sablehorizon.navigation.FlightLimits.display(row.getDouble(row.contains("LegLimit")?"LegLimit":"Limit"))));
        }

        void route(VertexConsumer out,Matrix4f mat,Segment edge){
            int a=edge.from(),b=edge.to();
            double dx=x[b]-x[a],dy=y[b]-y[a],len=Math.hypot(dx,dy);
            if(len<12*pixel)return;
            double ux=dx/len,uy=dy/len;
            // Opposite directions share endpoints, but keep separate parallel lanes.
            double shift=edge.paired()?3*pixel:0;
            double ox=x[a]-uy*shift,oy=y[a]+ux*shift;
            double[] in=p.clip(ox,oy,dx,dy);
            if(in==null)return;
            double[] blocked=MapProjection.clip(ox,oy,dx,dy,BUTTON_X+74+6*pixel,BUTTON_Y+20+6*pixel);
            if(blocked==null)stroke(out,mat,edge,ox,oy,ux,uy,len*in[0],len*in[1]);
            else{
                stroke(out,mat,edge,ox,oy,ux,uy,len*in[0],len*Math.min(blocked[0],in[1]));
                stroke(out,mat,edge,ox,oy,ux,uy,len*Math.max(blocked[1],in[0]),len*in[1]);
            }
        }
        void stroke(VertexConsumer out,Matrix4f mat,Segment edge,double ox,double oy,double ux,double uy,double start,double end){
            if(end-start<pixel)return;
            boolean selected=focus!=null&&focus.uses(edge);
            boolean active=focus==null?edge.active():selected&&edge.from()==focus.from()&&edge.to()==focus.to();
            int color=focus==null?(active?(edge.plane()?SKY:GOLD):0xffc0cfdf)
                    :selected?(active?0xffffe594:GOLD):0xff8692a1;
            double x1=ox+ux*start,y1=oy+uy*start,x2=ox+ux*end,y2=oy+uy*end;
            double width=pixel*(selected?(active?3.7:2.2):active?2.6:1.5);
            line(out,mat,x1,y1,x2,y2,width+2*pixel,INK);
            line(out,mat,x1,y1,x2,y2,width,color);
            // Stagger reciprocal arrows to keep the opposing chevrons distinct.
            int arrows=Math.min(10,1+(int)((end-start)/(160*pixel)));
            if(end-start<52*pixel||focus!=null&&!selected)return;
            for(int i=0;i<arrows;i++){
                double d=start+(end-start)*(i+(edge.paired()?.61:.5))/arrows;
                double tx=ox+ux*d,ty=oy+uy*d;
                for(int pass=0;pass<2;pass++)for(int side=-1;side<=1;side+=2)
                    line(out,mat,tx,ty,tx-(ux*5+uy*side*3.6)*pixel,ty-(uy*5-ux*side*3.6)*pixel,
                            (pass==0?4.1:2.1)*pixel,pass==0?INK:active?0xffffffff:LIGHT);
            }
        }
        static void line(VertexConsumer out,Matrix4f mat,double ax,double ay,double bx,double by,double width,int color){
            double dx=bx-ax,dy=by-ay,k=width/(2*Math.hypot(dx,dy));
            double nx=-dy*k,ny=dx*k;
            out.addVertex(mat,(float)(ax+nx),(float)(ay+ny),0).setColor(color);
            out.addVertex(mat,(float)(bx+nx),(float)(by+ny),0).setColor(color);
            out.addVertex(mat,(float)(bx-nx),(float)(by-ny),0).setColor(color);
            out.addVertex(mat,(float)(ax-nx),(float)(ay-ny),0).setColor(color);
        }
    }
}
