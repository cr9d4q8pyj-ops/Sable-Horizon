package com.vicoleagues.sablehorizon.compat.simurail;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.vicoleagues.sablehorizon.navigation.RailPlatform;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import static com.vicoleagues.sablehorizon.compat.simurail.RailConsist.fault;

/** A directed leg in the draft. An outlet click changes only the proposed path.
 * Nothing here reserves a block or switches the rails under another train. */
record RailDrawing(RailPath.Start start,RailPlatform goal,RailPath.Route route) {
    static RailDrawing solve(RailPath.Start start,RailPlatform goal,CompoundTag tape) {
        return checked(start,goal,RailPath.find(start,goal.track(),goal.direction(),Map.of(),tape,0));
    }
    private static RailDrawing checked(RailPath.Start start,RailPlatform goal,RailPath.Route route) {
        if(!(route.distance()>.05) || route.distance()>8192)throw fault("path");
        return new RailDrawing(start,goal,route);
    }
    RailDrawing bypass(RailPlatform pass) {
        var route=RailPath.find(start,goal.track(),goal.direction(),Map.of(),null,0,pass);
        return checked(start,goal,route);
    }
    int[] points(int limit){return RailSketch.points(start,route,limit);}
    private boolean fork(int i){
        return RailJunctions.exits(start.graph(),route.edges().get(i)).size()>1;
    }
    CompoundTag tape() {
        var tape=new CompoundTag();
        tape.putInt("Version",1);
        tape.put("Moves",new ListTag());
        var edges=route.edges();
        for(int i=0;i+1<edges.size();i++)if(fork(i))RailPath.record(tape,edges.get(i),edges.get(i+1));
        return tape;
    }
    /** For a stationary train between marks, only resume a matching prefix.
     * Never infer passage from straight-line distance to a turnout. */
    int passed(RailPath.Start lead){
        if(lead.graph()!=start.graph())return 0;
        int index=0;
        var edges=route.edges();
        for(int i=0;i<edges.size();i++){
            if(edges.get(i)==lead.edge() && (i!=0 || lead.position()>=start.position()-.5))return index;
            if(i+1<edges.size() && fork(i))index++;
        }
        return 0;
    }
    int[] junctions(){
        int[] values=new int[RailPath.MAX_MOVES*3];
        var edges=route.edges();
        int n=0;
        for(int i=0;i+1<edges.size() && n<values.length;i++)if(fork(i)){
            var edge=edges.get(i);
            var p=edge.node2.getLocation().getLocation();
            values[n++]=(int)Math.round(p.x*4);
            values[n++]=(int)Math.round(p.z*4);
            values[n++]=RailJunctions.side(edge,edges.get(i+1));
        }
        return Arrays.copyOf(values,n);
    }
    // Hold earlier choices fixed. Prefer keeping later choices if still reachable.
    RailDrawing alternative(int number) {
        var edges=route.edges();
        var choices=new HashMap<TrackNode,TrackNode>();
        int which=-1,count=0;
        for(int i=0;i+1<edges.size();i++)if(fork(i)){
            if(count++==number)which=i;
            choices.put(edges.get(i).node2,edges.get(i+1).node2);
        }
        if(which<0 || number<0)throw fault("input");
        var edge=edges.get(which);
        var current=edges.get(which+1);
        var options=RailJunctions.exits(start.graph(),edge).stream()
                .sorted(Comparator.comparingInt((Map.Entry<TrackNode,TrackEdge> e)->RailJunctions.side(edge,e.getValue()))
                        .thenComparing(e->e.getKey().getLocation().toString())).toList();
        int idx=0;
        while(idx<options.size() && options.get(idx).getValue()!=current)idx++;
        if(idx>=options.size())throw fault("stale");
        for(int trial=0;trial<2;trial++){
            for(int i=1;i<Math.min(9,options.size());i++){
                var option=options.get((idx+i)%options.size());
                choices.put(edge.node2,option.getKey());
                try{
                    var changed=RailPath.find(start,goal.track(),goal.direction(),choices,null,0);
                    if(changed.edges().size()<=which+1 || changed.edges().get(which+1)!=option.getValue())continue;
                    return checked(start,goal,changed);
                }catch(IllegalStateException unreachable){
                    if(!"sablehorizon.rail.path".equals(unreachable.getMessage()))throw unreachable;
                }
            }
            if(which+2>=edges.size())break;
            for(int i=which+1;i+1<edges.size();i++)choices.remove(edges.get(i).node2);
        }
        throw fault("no_exit");
    }
}
