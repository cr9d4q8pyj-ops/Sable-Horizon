package com.vicoleagues.sablehorizon.client;

import com.mojang.math.Axis;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.navigation.ClientMapData;
import com.vicoleagues.sablehorizon.navigation.MapNetwork;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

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
        Object process=processor.invoke(screen);Object world=process.getClass().getMethod("getMapWorld").invoke(process);
        Object dimension=world.getClass().getMethod("getCurrentDimension").invoke(world);
        var key=(ResourceKey<?>)dimension.getClass().getMethod("getDimId").invoke(dimension);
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
        if(failed||!enabled||mc.player==null||mc.level==null||!map(mc.screen))return;
        try{
            var view=view(mc.screen);long tick=mc.level.getGameTime();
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
    private static void draw(GuiGraphics g,Screen screen,int mouseX,int mouseY,View view){
        var data=ClientMapData.snapshot;if(!data.getString("Dimension").equals(view.dimension)||!Double.isFinite(view.scale)||view.scale<=0)return;
        var stations=new HashMap<String,CompoundTag>();var docked=new HashSet<String>();var via=new HashSet<String>();
        var rows=data.getList("Stations",Tag.TAG_COMPOUND);var vehicles=data.getList("Vehicles",Tag.TAG_COMPOUND);
        for(int i=0;i<rows.size();i++)stations.put(rows.getCompound(i).getString("Id"),rows.getCompound(i));
        List<Component> hover=null;var font=Minecraft.getInstance().font;
        var window=Minecraft.getInstance().getWindow();
        double pixelsPerGui=window.getScreenWidth()/(double)window.getGuiScaledWidth();
        var projection=new MapProjection(view.x,view.z,view.scale,pixelsPerGui,screen.width,screen.height);
        g.enableScissor(0,0,screen.width,screen.height);
        try {
        for(int i=0;i<vehicles.size();i++){
            var vehicle=vehicles.getCompound(i);var path=vehicle.getIntArray("Path");
            int hash=vehicle.getString("Id").hashCode();int color=0x99000000|((hash>>>8)&0x7f7f7f)|0x607060;
            for(int j=0;j<path.length;j++){
                int code=path[j],next=path[(j+1)%path.length];if(code<0||next<0||code>>1>=rows.size()||next>>1>=rows.size())continue;
                var from=rows.getCompound(code>>1);var to=rows.getCompound(next>>1);String id=from.getString("Id");((code&1)==1?via:docked).add(id);
                if(from!=null&&to!=null)line(g,screen,view,from.getInt("X")+.5,from.getInt("Z")+.5,to.getInt("X")+.5,to.getInt("Z")+.5,color);
            }
        }
        for(var entry:stations.entrySet()){
            var st=entry.getValue();double x=projection.x(st.getInt("X")+.5),y=projection.y(st.getInt("Z")+.5);
            double size=projection.size(3,3,9),radius=size*.5,stroke=1/pixelsPerGui;
            if(!projection.visible(x,y,radius))continue;
            boolean waypoint=via.contains(entry.getKey())&&!docked.contains(entry.getKey());
            g.pose().pushPose();g.pose().translate(x,y,0);if(waypoint)g.pose().mulPose(Axis.ZP.rotationDegrees(45));
            rectangle(g,-radius,-radius,radius,radius,0xff101010);
            rectangle(g,-radius+stroke,-radius+stroke,radius-stroke,radius-stroke,waypoint?0xffe9edef:0xffe5c58a);
            g.pose().popPose();
            if(view.scale*pixelsPerGui>=.6&&!waypoint)label(g,screen,st.getString("Name"),x+radius+3/pixelsPerGui,y,pixelsPerGui,0xfff1e2c4);
            double hit=radius+3/pixelsPerGui;
            if(Math.abs(mouseX-x)<=hit&&Math.abs(mouseY-y)<=hit)hover=List.of(Component.translatable(waypoint?"sablehorizon.map.waypoint":"sablehorizon.map.station",st.getString("Name")),Component.literal(st.getInt("X")+", "+st.getDouble("Y")+", "+st.getInt("Z")));
        }
        for(int i=0;i<vehicles.size();i++){
            var vehicle=vehicles.getCompound(i);double x=projection.x(vehicle.getDouble("X")),y=projection.y(vehicle.getDouble("Z"));
            double length=projection.size(7,18,30),radius=length*.5;
            if(!projection.visible(x,y,radius))continue;
            g.pose().pushPose();g.pose().translate(x,y,0);g.pose().mulPose(Axis.ZP.rotationDegrees((float)vehicle.getDouble("Yaw")));
            airship(g,radius*.52,radius,1/pixelsPerGui);g.pose().popPose();
            double hit=radius+3/pixelsPerGui;
            if(Math.abs(mouseX-x)<=hit&&Math.abs(mouseY-y)<=hit){
                hover=new ArrayList<>();hover.add(Component.translatable("sablehorizon.map.vehicle",vehicle.getString("Name")));
                hover.add(Component.translatable("sablehorizon.navigation.state."+vehicle.getString("State")));
                hover.add(Component.translatable("sablehorizon.map.height",vehicle.getDouble("Y")));
                var path=vehicle.getIntArray("Path");if(path.length>0){
                    int code=path[Math.floorMod(vehicle.getInt("Next"),path.length)];
                    var next=code<0||code>>1>=rows.size()?null:rows.getCompound(code>>1);
                    if(next!=null)hover.add(Component.translatable("sablehorizon.map.next",next.getString("Name")));
                }
                if(vehicle.getBoolean("Stale"))hover.add(Component.translatable("sablehorizon.map.stale"));
                if(!vehicle.getString("Fault").isEmpty())hover.add(Component.literal(vehicle.getString("Fault")));
            }
        }
        } finally {g.disableScissor();}
        if(hover!=null)g.renderComponentTooltip(font,hover,mouseX,mouseY);
    }
    private static void label(GuiGraphics g,Screen screen,String value,double x,double y,double pixelsPerGui,int color){
        var font=Minecraft.getInstance().font;double scale=10.0/(font.lineHeight*pixelsPerGui),pad=2/pixelsPerGui;
        String text=font.plainSubstrByWidth(value,(int)((screen.width-2*pad)/scale));
        x=Math.clamp(x,pad,Math.max(pad,screen.width-font.width(text)*scale-pad));
        y=Math.clamp(y-font.lineHeight*scale*.5,pad,Math.max(pad,screen.height-font.lineHeight*scale-pad));
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale((float)scale,(float)scale,1);
        g.drawString(font,text,0,0,color,true);g.pose().popPose();
    }
    private static void rectangle(GuiGraphics g,double left,double top,double right,double bottom,int color){
        if(right<=left||bottom<=top)return;
        g.pose().pushPose();g.pose().translate(left,top,0);g.pose().scale((float)(right-left),(float)(bottom-top),1);
        g.fill(0,0,1,1,color);g.pose().popPose();
    }
    /** White hull and discreet rear fins; a readable overview size preserves heading visibility. */
    private static void airship(GuiGraphics g,double rx,double ry,double stroke){
        for(int side:new int[]{-1,1}){
            double[][] fin={{side*rx*.45,ry*.32},{side*rx*1.35,ry*.62},{side*rx*1.25,ry*.83},{side*rx*.3,ry*.65}};
            polygon(g,fin,0xff000000);
            double cx=0,cy=0;for(var point:fin){cx+=point[0]/fin.length;cy+=point[1]/fin.length;}
            double inset=Math.clamp(1-stroke*2/(ry*.51),.15,.8);
            double[][] inner=new double[fin.length][2];
            for(int i=0;i<fin.length;i++){inner[i][0]=cx+(fin[i][0]-cx)*inset;inner[i][1]=cy+(fin[i][1]-cy)*inset;}
            polygon(g,inner,0xffffffff);
        }
        ellipse(g,rx,ry,0xff000000);ellipse(g,Math.max(rx-stroke,stroke*.4),Math.max(ry-stroke,stroke*.4),0xffffffff);
    }
    private static void polygon(GuiGraphics g,double[][] points,int color){
        double minY=Double.POSITIVE_INFINITY,maxY=Double.NEGATIVE_INFINITY;
        for(var point:points){minY=Math.min(minY,point[1]);maxY=Math.max(maxY,point[1]);}
        double step=(maxY-minY)/24;
        for(int row=0;row<24;row++){
            double y=minY+(row+.5)*step,left=Double.POSITIVE_INFINITY,right=Double.NEGATIVE_INFINITY;
            for(int i=0;i<points.length;i++){
                var a=points[i];var b=points[(i+1)%points.length];
                if((a[1]<=y&&b[1]>y)||(b[1]<=y&&a[1]>y)){
                    double x=a[0]+(y-a[1])*(b[0]-a[0])/(b[1]-a[1]);left=Math.min(left,x);right=Math.max(right,x);
                }
            }
            if(Double.isFinite(left+right))rectangle(g,left,minY+row*step,right,minY+(row+1)*step,color);
        }
    }
    private static void ellipse(GuiGraphics g,double rx,double ry,int color){
        g.pose().pushPose();g.pose().scale((float)(rx/32),(float)(ry/32),1);
        for(int row=-32;row<32;row++){
            double y=(row+.5)/32.0;double half=32*Math.sqrt(Math.max(0,1-y*y));
            rectangle(g,-half,row,half,row+1,color);
        }
        g.pose().popPose();
    }
    private static void line(GuiGraphics g,Screen screen,View view,double x1,double z1,double x2,double z2,int color){
        var window=Minecraft.getInstance().getWindow();double pixels=window.getScreenWidth()/(double)window.getGuiScaledWidth();
        var p=new MapProjection(view.x,view.z,view.scale,pixels,screen.width,screen.height);
        double x=p.x(x1),y=p.y(z1),dx=(x2-x1)*view.scale,dy=(z2-z1)*view.scale;
        double[] range=p.clip(x,y,dx,dy);if(range==null)return;
        double start=range[0],end=range[1];double length=Math.hypot(dx,dy)*(end-start);if(length<.25/pixels)return;
        g.pose().pushPose();g.pose().translate(x+dx*start,y+dy*start,0);
        g.pose().mulPose(Axis.ZP.rotationDegrees((float)Math.toDegrees(Math.atan2(dy,dx))));
        rectangle(g,0,-.5/pixels,length,.5/pixels,color);g.pose().popPose();
    }
}
