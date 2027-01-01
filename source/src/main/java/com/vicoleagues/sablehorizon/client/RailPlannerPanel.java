package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.navigation.NavigationMenu;
import com.vicoleagues.sablehorizon.navigation.RailProfile;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import static com.vicoleagues.sablehorizon.navigation.RailPlan.*;

/** One non-pausing editor for a local cab or the train selected on a radar. */
final class RailPlannerPanel extends RailPanel {
    private final List<AbstractWidget> schedule=new ArrayList<>(),path=new ArrayList<>(),catalog=new ArrayList<>();
    private final Button[] tabs=new Button[3],source=new Button[3];
    private final RailDiagram diagram;
    private Button undo,copy,apply,dwell,signal,mark,priority,limit,platform,branch,forkBack,forkNext,
            previous,next,placement,go,fit,segment,area,up,down,pass,remove,close;
    private EditBox seconds,cap,cruise;
    private Button reinstate;
    private String token="";
    private int tab,confirmation,offset,stationOffset,fork;
    private boolean inserting,dragging,moved,sliding,closeUp;
    private int lastIndex=-1,lastWait=-1,lastSpeed=-1,lastCruise=-1;
    private String lastStop="";
    private double downX,downY;
    RailPlannerPanel(NavigationMenu m,Font f,RailDispatchDesk.Send s,Runnable back){
        super(m,f,s,back);diagram=new RailDiagram(f);
    }
    private CompoundTag data(){return menu.display.getCompound("Plan");}
    private ListTag legs(){return list(data(),"Legs");}
    private ListTag marks(){return list(data(),"Marks");}
    private int index(){return data().getInt("Selected");}
    private CompoundTag current(){return legs().getCompound(index());}
    private int forks(){return current().getIntArray("Forks").length/3;}
    private int col(){return w-Math.clamp((int)(w*.36),139,224)-11;}
    private int rows(){return Math.max(1,(h-(tab==2?124:162))/16);}
    private boolean writable(){return data().getBoolean("Editable");}
    private boolean valid(EditBox f){
        int n=read(f,true);return RailProfile.valid(n) && (f==cruise || n!=RailProfile.UNLIMITED);
    }
    private void edit(int op,int value){
        confirmation=0;
        send.action(NavigationMenu.PLAN_EDIT,token,op,value);
    }
    private void confirm(int op){
        if(confirmation!=op){confirmation=op;tick();return;}
        edit(op,0);
    }
    void close(){
        if((data().getBoolean("Dirty") || pending()) && confirmation!=-1){confirmation=-1;tick();return;}
        back.run();
    }
    private void page(int i){
        tab=i;
        seconds.setFocused(false);cap.setFocused(false);cruise.setFocused(false);
        confirmation=0;tick();
    }
    private void select(int row){
        if(row>=0 && row<legs().size())edit(SELECT,row);
    }
    private void focus(){closeUp=false;diagram.fit(true);tick();}
    private void junction(){closeUp=true;page(1);diagram.junction(fork);}
    private static String show(int n){return n==RailProfile.UNLIMITED?"MAX":one(n/10.);}
    private int top(){return Math.clamp((int)Math.ceil(data().getDouble("Top")*10),RailProfile.MIN+1,RailProfile.MAX);}
    private int slider(){return 19+font.width(label("all_speed"));}
    private int length(){return col()-slider()-103;}
    private void slide(double px){
        double ratio=Math.clamp((px-x-slider())/length(),0,1);
        int value=ratio>=.985?RailProfile.UNLIMITED:
                RailProfile.MIN+(int)Math.round((top()-RailProfile.MIN)*Math.min(1,ratio/.98));
        cruise.setValue(show(value));confirmation=0;tick();
    }
    private boolean pending(){
        return writable() && (read(cruise,true)!=lastCruise || !legs().isEmpty()
                && (read(seconds,false)!=lastWait || read(cap,true)!=lastSpeed));
    }
    boolean enter(EditBox field){
        if(field==cap && limit.active)edit(LIMIT,read(cap,true));
        else if(field==seconds && dwell.active)edit(DWELL,read(seconds,false));
        else if(field==cruise && go.active)edit(CRUISE,read(cruise,true));
        else return false;
        return true;
    }
    private void step(int d){
        fork=Math.floorMod(fork+d,Math.max(1,forks()));junction();
    }
    @Override void build(){
        schedule.clear();path.clear();catalog.clear();
        int u=col(),span=w-11-u,a=span/3,half=span/2;
        undo=button("undo",w-173,6,45,()->edit(UNDO,0));
        copy=tip(button("copy",w-125,6,55,()->edit(COPY,0)),"copy_tip");
        close=button("plan_back",w-67,6,55,this::close);
        literal("−",12,32,19,()->diagram.zoom(diagram.x+diagram.w/2.,diagram.y+diagram.h/2.,-1));
        literal("+",33,32,19,()->diagram.zoom(diagram.x+diagram.w/2.,diagram.y+diagram.h/2.,1));
        int b=Math.min(74,(u-66)/3);
        fit=button("whole",55,32,b,()->{closeUp=false;diagram.fit(false);tick();});
        segment=button("segment",57+b,32,b,this::focus);
        area=tip(button("area",59+2*b,32,b,this::junction),"area_tip");
        String[] labels={"visits","leg","add"};
        for(int i=0;i<3;i++){
            int t=i;
            tabs[i]=button(labels[i],u+i*a,32,a-2,()->page(t));
        }
        diagram.bounds(x+12,y+55,u-20,h-119);
        int v=h-105;
        up=literal("↑",u,v,19,()->edit(UP,0));
        down=literal("↓",u+21,v,19,()->edit(DOWN,0));
        int left=(span-44)/2;
        pass=tip(button("pass",u+42,v,left,()->edit(PASS,0)),"pass_tip");
        remove=button("delete",u+44+left,v,left,()->edit(REMOVE,0));
        seconds=field(u+1,v+21,a-4,"dwell_tip","",false);
        dwell=button("seconds",u+a,v+21,a-2,()->edit(DWELL,read(seconds,false)));
        signal=tip(button("rs",u+a*2,v+21,a-2,()->edit(SIGNAL,0)),"rs_tip");
        priority=tip(button("priority",u,v+42,half-2,()->edit(PRIORITY,(data().getInt("Priority")+1)%4)),"priority_tip");
        mark=button("set_next",u+half,v+42,half-1,()->edit(NEXT,0));
        schedule.addAll(List.of(up,down,pass,remove,seconds,dwell,signal,priority,mark));
        for(int i=0;i<3;i++){
            int choice=i;
            source[i]=tip(button("source_"+i,u+i*a,72,a-2,()->edit(SOURCE,choice)),"source_help_"+i);
            path.add(source[i]);
        }
        cap=field(u+1,94,a-4,"limit_tip","",true);
        limit=button("set_limit",u+a,94,a-2,()->edit(LIMIT,read(cap,true)));
        var inherit=button("inherit",u+a*2,94,a-2,()->edit(LIMIT,0));
        platform=tip(button("platform",u,116,span-2,()->edit(PLATFORM,0)),"platform_tip");
        reinstate=tip(button("reinstate",u+half,116,half-2,()->edit(REINSTATE,0)),"reinstate_tip");
        forkBack=literal("‹",u,138,19,()->step(-1));
        forkNext=literal("›",u+span-21,138,19,()->step(1));
        branch=button("switch",u+21,138,span-44,()->edit(BRANCH,fork));
        path.addAll(List.of(cap,limit,inherit,platform,reinstate,branch,forkBack,forkNext));
        previous=literal("‹",u,h-63,19,()->edit(PAGE,data().getInt("Page")-1));
        placement=button("append",u+21,h-63,span-44,()->{inserting=!inserting;tick();});
        next=literal("›",u+span-21,h-63,19,()->edit(PAGE,data().getInt("Page")+1));
        catalog.addAll(List.of(previous,placement,next));
        cruise=field(u-94,h-39,43,"cruise_tip","",true);
        go=button("set",u-48,h-39,41,()->edit(CRUISE,read(cruise,true)));
        apply=button("apply",u,h-39,span-1,()->confirm(APPLY));
        token="";lastIndex=-1;lastCruise=-1;sliding=dragging=moved=false;
    }
    private void sync(){
        String next=data().getString("Token");
        if(next.isEmpty() || next.equals(token))return;
        token=next;confirmation=0;
        var t=current();
        int train=data().getInt("Cruise"),wait=t.getInt("Wait");
        int speed=t.getInt("Speed")>0?t.getInt("Speed"):train;
        boolean changed=lastIndex!=index() || !lastStop.equals(t.getString("Name"));
        // A reply to one field must not destroy a numeric edit in another.
        if(changed || lastWait!=wait)seconds.setValue(Integer.toString(wait));
        if(changed || lastSpeed!=speed && read(cap,true)==lastSpeed || t.getInt("Speed")>0 && lastSpeed!=speed)
            cap.setValue(show(speed));
        if(lastCruise!=train && !sliding)cruise.setValue(show(train));
        if(changed){fork=0;closeUp=false;}
        lastIndex=index();lastStop=t.getString("Name");lastWait=wait;lastSpeed=speed;lastCruise=train;
        if(index()<offset || index()>=offset+rows())offset=Math.max(0,index()-rows()/2);
        diagram.data(data());
        if(closeUp && forks()>0)diagram.junction(Math.min(fork,forks()-1));
    }
    @Override void tick() {
        sync();
        var d=data();var t=current();
        boolean active=writable(),any=!legs().isEmpty();
        int i=index();
        offset=Math.clamp(offset,0,Math.max(0,legs().size()-rows()));
        stationOffset=Math.clamp(stationOffset,0,Math.max(0,marks().size()-rows()));
        undo.active=active&&d.getBoolean("Dirty");
        copy.active=any && d.getBoolean("Valid") && !pending();
        close.setMessage(tr(confirmation==-1?"discard":"plan_back"));
        fit.active=true;segment.active=any;
        for(int n=0;n<3;n++)tabs[n].active=tab!=n;
        for(var widget:schedule){widget.visible=tab==0;widget.active=active&&any;}
        for(var widget:path){widget.visible=tab==1;widget.active=active&&any;}
        for(var widget:catalog)widget.visible=tab==2;
        up.active=active && i>0;down.active=active && i+1<legs().size();
        pass.active=active && legs().size()>=3;
        signal.setMessage(Component.literal(t.getBoolean("Signal")?"RS +":"RS −"));
        dwell.active=active && any && read(seconds,false)>=0 && read(seconds,false)<=600;
        priority.setMessage(tr("priority",d.getInt("Priority")));
        mark.active=active && any && i!=d.getInt("Next");
        mark.setMessage(tr(i==d.getInt("Next")?"is_next":"set_next"));
        for(int n=0;n<3;n++)source[n].active=active && any && t.getInt("Source")!=n && (n!=TAUGHT || t.getBoolean("Taught"));
        limit.active=active && any && valid(cap);
        platform.active=active && any && (t.getBoolean("Flexible") || !t.getString("Group").isEmpty());
        boolean via=t.contains("Pass");
        int span=w-col()-11;
        reinstate.visible=tab==1 && via;
        platform.setWidth((via?span/2:span)-2);
        String key=t.getBoolean("Flexible")?"flexible":"fixed";
        platform.setMessage(tr(via?key+"_short":key));
        int count=forks();
        fork=Math.clamp(fork,0,Math.max(count-1,0));
        area.active=count>0;
        forkNext.active=forkBack.active=count>1;
        branch.active=active && count>0;
        branch.setMessage(count==0?tr("no_fork"):tr("switch",fork+1,count));
        previous.active=d.getInt("Page")>0;next.active=d.getInt("Page")+1<d.getInt("Pages");
        placement.setMessage(tr(inserting?"insert":"append"));
        go.active=active && valid(cruise);
        cruise.active=active;
        apply.setMessage(tr(confirmation==APPLY?"apply_twice":"apply"));
        apply.active=active && d.getBoolean("Valid") && d.getBoolean("Dirty") && !pending();
    }
    private int itemAt(double mx,double my) {
        if(tab==1 || mx<x+col() || mx>x+w-12 || my<y+55)return -1;
        int row=((int)my-y-55)/16;
        if(row>=rows())return -1;
        int index=(tab==2?stationOffset:offset)+row;
        return index<(tab==2?marks():legs()).size()?index:-1;
    }
    @Override boolean click(double px,double py,int button){
        if(button==0 && writable() && length()>=20 && Math.abs(py-y-h+30)<=8 &&
                px>=x+slider()-3 && px<=x+slider()+length()+3) {
            sliding=true;slide(px);return true;
        }
        if(diagram.inside(px,py) && (button==0||button==1)){
            dragging=true;moved=false;downX=px;downY=py;return true;
        }
        int i=itemAt(px,py);
        if(button!=0 || i<0)return false;
        if(tab==0)select(i);
        else if(writable())edit(inserting?INSERT:APPEND,i);
        return true;
    }
    @Override boolean drag(double px,double py,int button,double dx,double dy){
        if(sliding){slide(px);return true;}
        if(!dragging)return false;
        if(Math.abs(px-downX)+Math.abs(py-downY)>2)moved=true;
        if(moved)diagram.move(dx,dy);
        return true;
    }
    @Override boolean release(double px,double py,int button){
        if(sliding){
            sliding=false;slide(px);
            if(read(cruise,true)!=lastCruise)edit(CRUISE,read(cruise,true));
            return true;
        }
        if(!dragging)return false;
        dragging=false;if(moved){moved=false;return true;}
        var hit=diagram.hit(px,py);
        if(hit==null)return true;
        if(hit.fork()==-2 && writable()){
            if(tab!=1)page(1);
            edit(REINSTATE,0);
        }else if(hit.fork()>=0){
            page(1);fork=hit.fork();
            if(writable())edit(BRANCH,fork);
        }else if(hit.leg()>=0 && tab!=2 && button==0){
            if(tab!=0)page(0);select(hit.leg());
        }else if(hit.station()>=0 && writable())edit(inserting || button==1?INSERT:APPEND,hit.station());
        return true;
    }
    @Override boolean scroll(double px,double py,double delta) {
        if(diagram.inside(px,py)){diagram.zoom(px,py,delta);return true;}
        if(px<x+col() || px>=x+w || py<y+52 || py>=y+h-41)return false;
        int n=delta<0?1:-1;
        if(tab==2)stationOffset+=n;else if(tab==0)offset+=n;else step(n);
        tick();return true;
    }
    private void table(GuiGraphics g,int mx,int my) {
        var values=tab==2?marks():legs();
        int start=tab==2?stationOffset:offset,span=w-col()-12,u=col();
        fill(g,u,54,span,rows()*16+1,INK);
        int hover=itemAt(mx,my);
        for(int j=0;j<rows() && j+start<values.size();j++){
            int i=j+start,v=55+j*16;
            var t=values.getCompound(i);
            boolean selected=tab==0&&i==index();
            fill(g,u,v,span-3,15,selected?0xff5b472b:i==hover?GRID:j%2==0?PANEL:INK);
            if(tab==0 && i==data().getInt("Next"))fill(g,u,v,2,15,TEAL);
            String side=tab==2?label("to_"+t.getString("Entry")):t.contains("Issue")?"!":
                    (t.getBoolean("Signal")?"+":"")+t.getInt("Wait")+"s";
            String name=(tab==0?(i+1)+"  ":t.getInt("Visit")>0?"•  ":"+  ")+t.getString("Name");
            text(g,name,u+5,v+4,span-19-font.width(side),selected?GOLD:TEXT);
            right(g,side,w-18,v+4,span/3,t.contains("Issue")?STOP:TEAL);
        }
        if(values.size()>rows())fill(g,w-14,55+start*16*rows()/values.size(),2,16*rows()*rows()/values.size(),MUTED);
        if(values.isEmpty())text(g,label(tab==2?"empty_catalog":"empty_plan"),u+4,60,span-8,MUTED);
    }
    private String stationTitle(){
        var t=current();
        if(t.isEmpty())return label("empty_plan");
        var last=legs().getCompound(Math.floorMod(index()-1,legs().size()));
        return (legs().size()==1?label("single"):last.getString("Name")+" → ")+t.getString("Name")
                +"  ·  "+t.getInt("Metres")+" m";
    }
    @Override void draw(GuiGraphics g,int mx,int my) {
        var t=current();int span=w-col()-12,u=col();
        frame(g,label("route_map")+"   /   "+data().getString("Name"),w-177);
        diagram.draw(g,tab==2,tab==1?fork:-1);
        if(tab!=1)table(g,mx,my);
        else {
            text(g,(index()+1)+"  "+t.getString("Name"),u+3,59,span-6,GOLD);
            if(h>222)text(g,label("leg_info",label("source_"+t.getInt("Source")),
                    t.getInt("Speed")==0?label("inherit"):one(t.getInt("Speed")/10.)),u+3,164,span-6,TEAL);
            if(h>=244)text(g,t.contains("Pass")?label("via",t.getString("Pass")):label("entry_limit",t.getInt("Limit")),u+3,180,span-6,MUTED);
            if(h>=270)text(g,label("switch_tip"),u+3,197,span-6,MUTED);
        }
        text(g,t.contains("Issue")?Component.translatable(t.getString("Issue")).getString():stationTitle(),
                13,h-57,u-23,t.contains("Issue")?STOP:GOLD);
        text(g,label("all_speed"),13,h-34,u-112,TEAL);
        if(length()>=20) {
            int value=read(cruise,true);
            int width=value==RailProfile.UNLIMITED?length():(int)(.98*(Math.clamp(value,RailProfile.MIN,top())-RailProfile.MIN)*length()/(top()-RailProfile.MIN));
            fill(g,slider(),h-32,length(),4,GRID);
            fill(g,slider(),h-32,width,4,writable()?TEAL:MUTED);
            for(int i=1;i<6;i++)fill(g,slider()+i*length()/6,h-32,1,4,INK);
            fill(g,slider()+length()-2,h-35,4,10,GOLD);
            fill(g,slider()+width-2,h-35,5,10,sliding?GOLD:TEXT);
        }
        String msg=confirmation==-1?label("discard_tip"):confirmation==APPLY?label("commit_tip"):
                !writable()?label("read_only"):tab==2?label("add_tip",data().getInt("Page")+1,data().getInt("Pages")):
                label(tab==1?"path_tip":"plan_tip");
        if(confirmation==0 && pending() && !sliding) {
            String which=read(cruise,true)!=lastCruise?"set":read(seconds,false)!=lastWait?"seconds":"set_limit";
            text(g,label("edit_pending",label(which)),12,h-14,w-24,GOLD);
        }else message(g,msg,confirmation!=0?GOLD:MUTED);
    }
    @Override void tooltip(GuiGraphics g,int mx,int my) {
        var hit=diagram.hit(mx,my);
        if(hit!=null && !moved)g.renderTooltip(font,Component.literal(hit.hint()),mx,my);
        int i=itemAt(mx,my);
        if(i>=0) {
            var row=(tab==2?marks():legs()).getCompound(i);
            g.renderTooltip(font,Component.literal(row.getString("Name")+"   X "+row.getInt("X")+"  Z "+row.getInt("Z")),mx,my);
        }
    }
}
