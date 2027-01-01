package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.airport.Runway;
import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import static com.vicoleagues.sablehorizon.client.RunwayDiagram.*;

/** One station editing session. Only the final Save sends geometry to the server. */
final class RunwayEditor {
    private static final String[] FIELDS={"stand","lane","back","orbit","width"};
    private static final int[][] PRESETS={{84,64,23},{88,72,31},{100,88,47}};
    private static final int TEXT=0xffc9dede, MUTED=0xffa7c4ca;
    private final NavigationMenu menu;
    private final Font font;
    private final int left,top,w,h,mainWidth,guideWidth,rowHeight;
    private final Consumer<AbstractWidget> register;
    private final Runnable clearFocus;
    private final BiConsumer<Integer,String> send;
    private final boolean editable,surveying;
    private final CompoundTag source;
    private final Runway measured;
    private final List<AbstractWidget> main,guidePage=new ArrayList<>();
    private final EditBox[] inputs=new EditBox[FIELDS.length];
    private final EditBox[] distance=new EditBox[Runway.MAX_GUIDES],offset=new EditBox[Runway.MAX_GUIDES];
    private final Button[] remove=new Button[Runway.MAX_GUIDES];
    private Button save,viewButton,layoutButton,edit,add,done,clear;
    private boolean editing,airspace,updating;
    private int layout,count;
    private List<Runway.Guide> committed;
    private Runway base,preview,other;
    private Runway.Guide next;
    private GuidePlacement placement;
    private RunwayDiagram diagram;
    private Component error;

    RunwayEditor(NavigationMenu menu,Font font,int left,int top,int w,int h,List<AbstractWidget> controls,
                 Consumer<AbstractWidget> register,Runnable clearFocus,BiConsumer<Integer,String> send){
        this.menu=menu;this.font=font;this.left=left;this.top=top;this.w=w;this.h=h;
        mainWidth=w-40-(w-32)*42/100;
        guideWidth=Math.min(166,(w-40)*44/100);
        rowHeight=Math.min(26,(h-118)/5);
        main=new ArrayList<>(controls);
        this.register=register;this.clearFocus=clearFocus;this.send=send;
        editable=menu.display.getBoolean("Editable");
        surveying=menu.display.getBoolean("Surveying");
        source=menu.display.getCompound(surveying?"Draft":"Runway").copy();
        measured=source.isEmpty()?null:Runway.load(source);
        int col=(w-40)/3,y=h-42;
        if(!surveying || measured==null){
            var mark=button(main,tr("measure"),16,y,col,20,()->send.accept(NavigationMenu.SURVEY,""));
            mark.active=editable;
            mark.setTooltip(Tooltip.create(tr("preview_hint")));
        }
        if(surveying)button(main,tr("cancel"),measured==null?20+col:16,y,col,20,
                ()->send.accept(NavigationMenu.CANCEL_SURVEY,"")).active=editable;
        if(measured==null)return;
        viewButton=button(main,tr("airspace"),20+col,y,col,20,()->{
            airspace=!airspace;
            viewButton.setMessage(tr(airspace?"ground":"airspace"));
            refresh();
        });
        viewButton.setTooltip(Tooltip.create(tr("orbit_tip")));
        save=button(main,tr("apply"),24+col*2,y,col,20,()->send.accept(NavigationMenu.RUNWAY,preview.encode()));
        layout=measured.layout();
        committed=measured.guides();
        int cell=(w-28)/FIELDS.length;
        int[] values={measured.stand(),measured.lane(),measured.back(),measured.orbit(),measured.width()};
        for(int i=0;i<inputs.length;i++){
            inputs[i]=number(main,FIELDS[i],16+cell*i,h-68,cell-5);
            inputs[i].setValue(String.valueOf(values[i]));
        }
        for(int i=0;i<PRESETS.length;i++){
            int[] preset=PRESETS[i];
            var b=button(main,tr("size."+i),w-137+33*i,6,28,16,()->preset(preset));
            b.setTooltip(Tooltip.create(tr("size_hint",preset[2],preset[1],preset[0])));
            b.active=editable;
        }
        int half=(mainWidth-4)/2;
        layoutButton=button(main,tr("layout."+layout),16,h-103,half,18,()->{layout=(layout+1)%3;refresh();});
        layoutButton.active=editable;
        edit=button(main,tr("guides",0),20+half,h-103,half,18,this::openGuides);
        edit.setTooltip(Tooltip.create(tr("guides_hint")));
        int field=(guideWidth-42)/2;
        for(int i=0;i<Runway.MAX_GUIDES;i++){
            int index=i,row=50+rowHeight*i;
            distance[i]=number(guidePage,"distance",30,row,field);
            offset[i]=number(guidePage,"offset",34+field,row,field);
            remove[i]=button(guidePage,Component.literal("×"),16+guideWidth-19,row-1,19,18,()->remove(index));
            remove[i].setTooltip(Tooltip.create(tr("remove")));
        }
        add=button(guidePage,tr("add"),16,54+rowHeight*4,guideWidth,18,()->insert(next));
        button(guidePage,tr("discard"),16,y,col,20,this::discardGuides);
        clear=button(guidePage,tr("clear"),20+col,y,col,20,()->loadRows(List.of()));
        done=button(guidePage,tr("done"),24+2*col,y,col,20,()->{committed=preview.guides();closeGuides();});
        done.setTooltip(Tooltip.create(tr("done_hint")));
        for(var widget:guidePage)widget.visible=false;
        refresh();
    }
    private static Component tr(String key,Object... args){return Component.translatable("sablehorizon.airport."+key,args);}
    boolean editingGuides(){return editing;}
    Runway preview(){return preview;}
    boolean changed(){
        var data=menu.display;
        return editable!=data.getBoolean("Editable") || surveying!=data.getBoolean("Surveying")
                || !source.equals(data.getCompound(surveying?"Draft":"Runway"));
    }
    private Button button(List<AbstractWidget> page,Component label,int x,int y,int width,int height,Runnable onClick){
        var b=Button.builder(label,widget->onClick.run()).bounds(left+x,top+y,width,height).build();
        register.accept(b);page.add(b);return b;
    }
    private EditBox number(List<AbstractWidget> page,String key,int x,int y,int width){
        var box=new EditBox(font,left+x,top+y,width,16,tr(key));
        box.setMaxLength(4);
        box.setFilter(text->text.matches("-?[0-9]{0,3}"));
        box.setTooltip(Tooltip.create(tr(key+"_hint")));
        box.setEditable(editable);
        box.setResponder(value->{if(!updating && save!=null && done!=null)refresh();});
        register.accept(box);page.add(box);return box;
    }
    private void preset(int[] values){
        updating=true;
        int side=inputs[1].getValue().startsWith("-")?-1:1;
        inputs[0].setValue(String.valueOf(values[0]));
        inputs[1].setValue(String.valueOf(values[1]*side));
        inputs[4].setValue(String.valueOf(values[2]));
        updating=false;
        refresh();
    }
    private void openGuides(){
        editing=true;
        clearFocus.run();
        for(var widget:main)widget.visible=false;
        for(var widget:guidePage)widget.visible=true;
        loadRows(committed);
    }
    void discardGuides(){closeGuides();}
    private void closeGuides(){
        editing=false;
        clearFocus.run();
        for(var widget:main)widget.visible=true;
        for(var widget:guidePage)widget.visible=false;
        refresh();
    }
    private void loadRows(List<Runway.Guide> points){
        updating=true;count=points.size();
        for(int i=0;i<count;i++){
            distance[i].setValue(Integer.toString(points.get(i).s()));
            offset[i].setValue(Integer.toString(points.get(i).offset()));
        }
        updating=false;
        refresh();
    }
    private void remove(int index){
        updating=true;
        for(int i=index;i<count-1;i++){
            distance[i].setValue(distance[i+1].getValue());
            offset[i].setValue(offset[i+1].getValue());
        }
        count--;updating=false;
        refresh();
    }
    private void insert(Runway.Guide point){
        if(point==null)return;
        var points=new ArrayList<>(preview.guides());
        points.add(point);
        points.sort(Comparator.comparingInt(Runway.Guide::s));
        loadRows(points);
    }
    private static int value(EditBox box){return Integer.parseInt(box.getValue());}
    private void refresh(){
        error=null;base=null;preview=null;other=null;diagram=null;next=null;placement=null;
        try{
            base=new Runway(measured.start(),measured.end(),value(inputs[0]),value(inputs[1]),
                    value(inputs[2]),value(inputs[3]),value(inputs[4]),layout,List.of());
            var guides=new ArrayList<Runway.Guide>();
            if(editing){
                for(int i=0;i<count;i++)guides.add(new Runway.Guide(value(distance[i]),value(offset[i])));
            }else guides.addAll(committed);
            preview=guides.isEmpty()?base:new Runway(base.start(),base.end(),base.stand(),base.lane(),
                    base.back(),base.orbit(),base.width(),layout,guides);
            other=preview.alternate();
        }catch(IllegalArgumentException bad){
            error=validation(bad);
        }
        save.active=editable && preview!=null;
        edit.active=editable && base!=null;
        edit.setMessage(tr("guides",committed.size()));
        layoutButton.setMessage(tr("layout."+layout));
        layoutButton.setTooltip(Tooltip.create(tr("layout_hint."+layout)));
        if(editing){
            for(int i=0;i<remove.length;i++)
                distance[i].visible=offset[i].visible=remove[i].visible=i<count;
            if(preview!=null && count<Runway.MAX_GUIDES){
                placement=new GuidePlacement(preview);
                next=placement.suggest(null);
            }
            add.active=next!=null;
            add.setTooltip(Tooltip.create(next==null?tr("spacing"):tr("point",next.s(),next.offset())));
            done.active=preview!=null;
            clear.active=count>0;
        }
        var field=preview==null?base:preview;
        if(field!=null){
            int x=24+(editing?guideWidth:mainWidth),y=editing?34:78;
            diagram=new RunwayDiagram(field,left+x,top+y,w-16-x,h-(editing?75:84)-y,!editing&&airspace);
        }
    }
    private static Component validation(IllegalArgumentException bad){
        if(bad instanceof NumberFormatException)return tr("integer");
        String message=bad.getMessage();
        if(message.startsWith("平行滑行道"))return tr("invalid_lane");
        if(message.startsWith("宽度"))return tr("width_hint");
        if(message.startsWith("滑跑段"))return tr("short");
        if(message.startsWith("等待位"))return tr("stand_hint");
        if(message.startsWith("五边"))return tr("invalid_hold");
        if(message.startsWith("引导点纵距"))return tr("invalid_point");
        if(message.startsWith("引导点之间"))return tr("spacing");
        return Component.literal(message);
    }
    boolean click(double x,double y,int button){
        if(button!=0 || diagram==null || !diagram.contains(x,y) || !editable)return false;
        if(!editing){
            if(airspace)return false;
            openGuides();
        }else if(placement!=null){
            insert(placement.suggest(diagram.at((int)x,(int)y)));
        }
        return true;
    }
    private void text(GuiGraphics g,String line,int x,int y,int width,int color){
        g.drawString(font,font.plainSubstrByWidth(line,width),left+x,top+y,color,false);
    }
    private int wrap(GuiGraphics g,Component value,int x,int y,int width,int end,int color){
        for(var line:font.split(value,width)){
            if(y+font.lineHeight>end)break;
            g.drawString(font,line,left+x,top+y,color,false);
            y+=font.lineHeight+1;
        }
        return y;
    }
    private boolean saved(){return !surveying && preview!=null && preview.equals(measured);}
    private String pad(Runway r,String side){
        String status=saved()?menu.display.getString("Stand"+side):"";
        return side+" "+r.designator()+" · "+(status.isEmpty()?"":tr("status."+status).getString()+" · ")+r.pad().toShortString();
    }
    private BlockPos issue(){
        return saved() && menu.display.contains("RunwayIssue")?BlockPos.of(menu.display.getLong("RunwayIssue")):null;
    }
    private void details(GuiGraphics g){
        int y=80,end=h-115;
        if(error!=null){wrap(g,error,16,y,mainWidth,h-104,RED);return;}
        int step=Math.clamp((end-y)/4,10,14);
        var dir=Component.translatable("sablehorizon.direction."+preview.direction().getName());
        text(g,tr(saved()?"plan":"plan_draft",preview.designator(),dir,preview.length(),preview.width()).getString(),
                16,y,mainWidth,TEXT);
        y+=step;
        text(g,pad(preview,"A"),16,y,mainWidth,GOLD);
        if(other!=null)text(g,pad(other,"B"),16,y+=step,mainWidth,BLUE);
        String surface=saved()?menu.display.getString("Pavement"):"";
        boolean clear=surface.equals("CLEAR");
        if(!surface.isEmpty()){
            var issue=issue();
            String report=tr(clear?"flat":"reason."+surface).getString();
            if(issue!=null && !clear){
                report+=" · "+issue.toShortString();
                if(!airspace)diagram.issue(g,issue);
            }
            text(g,report,16,end,mainWidth,clear?GREEN:RED);
            end-=step;
        }
        if(y+step<=end)text(g,tr("taxi",preview.entry(),preview.exit()).getString(),16,y+=step,mainWidth,MUTED);
        if(y+step<=end)text(g,tr("centre",preview.centre().getX()+", "+preview.centre().getZ(),preview.floor()+26)
                .getString(),16,y+=step,mainWidth,MUTED);
        if(y+step<=end)text(g,preview.start().toShortString()+" → "+preview.end().toShortString(),16,y+=step,mainWidth,MUTED);
        if(y+step<=end)wrap(g,tr(airspace?"orbit_tip":"tip"),16,y+step,mainWidth,end+9,MUTED);
    }
    private void drawGuides(GuiGraphics g,int mouseX,int mouseY){
        int field=(guideWidth-42)/2;
        text(g,tr("distance").getString(),30,36,field,GOLD);
        text(g,tr("offset").getString(),34+field,36,field,GOLD);
        for(int i=0;i<count;i++)text(g,String.valueOf(i+1),16,54+i*rowHeight,12,TEXT);
        var point=placement!=null && diagram.contains(mouseX,mouseY)?placement.suggest(diagram.at(mouseX,mouseY)):null;
        if(point!=null)diagram.ghost(g,point);
        var hint=point!=null?tr("point",point.s(),point.offset()):tr("bounds",base.entry(),base.stand(),base.exit());
        text(g,hint.getString(),24+guideWidth,h-71,w-40-guideWidth,point==null?MUTED:GREEN);
        if(error!=null)wrap(g,error,16,h-61,w-32,h-42,RED);
        else text(g,tr("guide_tip").getString(),16,h-56,w-32,TEXT);
        text(g,tr("done_hint").getString(),16,h-13,w-32,MUTED);
    }
    void draw(GuiGraphics g,int mouseX,int mouseY){
        if(measured==null){
            g.fill(left+16,top+80,left+w-16,top+h-50,0xff182b32);
            text(g,tr(menu.display.contains("Threshold")?"continue":surveying?"select":"setup").getString(),24,88,w-48,GOLD);
            int end=wrap(g,tr("guide"),24,106,w-48,h-52,TEXT);
            wrap(g,tr("guide2"),24,end+5,w-48,h-52,GREEN);
            return;
        }
        if(diagram!=null)diagram.draw(g,font);
        if(editing){drawGuides(g,mouseX,mouseY);return;}
        details(g);
        int cell=(w-28)/FIELDS.length;
        for(int i=0;i<FIELDS.length;i++)text(g,tr(FIELDS[i]).getString(),16+i*cell,h-81,cell-4,GOLD);
    }
    void tooltip(GuiGraphics g,int x,int y){
        if(editing || measured==null)return;
        if(diagram!=null && diagram.contains(x,y)){
            var lines=new ArrayList<Component>();
            if(!airspace)lines.add(Component.literal(diagram.worldAt(x,y).toShortString()));
            lines.add(tr(airspace?"orbit_tip":"tip"));
            if(!airspace && editable)lines.add(tr("click"));
            lines.add(tr("preview_hint"));
            // The mouse starts at screen centre. A stationary cursor must not cover the map.
            g.renderComponentTooltip(font,lines,left+4,y);
        }else if(x>=left+16 && x<left+Math.min(w/2-20,16+mainWidth) && y>=top+78 && y<top+h-104){
            if(error!=null){g.renderTooltip(font,error,x,y);return;}
            var lines=new ArrayList<Component>();
            lines.add(Component.literal(preview.start().toShortString()+" → "+preview.end().toShortString()));
            lines.add(Component.literal(pad(preview,"A")));
            if(other!=null)lines.add(Component.literal(pad(other,"B")));
            lines.add(tr("taxi",preview.entry(),preview.exit()));
            lines.add(tr("centre",preview.centre().getX()+", "+preview.centre().getZ(),preview.floor()+26));
            var issue=issue();
            if(issue!=null)lines.add(Component.literal(issue.toShortString()));
            g.renderComponentTooltip(font,lines,left+4,y);
        }
    }
}
