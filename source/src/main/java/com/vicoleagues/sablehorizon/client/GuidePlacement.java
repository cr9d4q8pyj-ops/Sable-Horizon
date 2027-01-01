package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.airport.Runway;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Snap new points to the constraints between both neighbours, including the stand and bends. */
final class GuidePlacement {
    private final List<Runway.Guide> anchors;
    private final int minOffset;

    GuidePlacement(Runway r){
        minOffset=Math.max(-24,r.width()+8-Math.abs(r.lane()));
        anchors=new ArrayList<>(r.guides());
        anchors.add(new Runway.Guide(r.entry(),0));
        anchors.add(new Runway.Guide(r.stand(),0));
        anchors.add(new Runway.Guide(r.exit(),0));
        anchors.sort(Comparator.comparingInt(Runway.Guide::s));
    }
    /** The add button uses the largest remaining stretch. Map clicks use the selected stretch. */
    Runway.Guide suggest(Runway.Guide target){
        Runway.Guide best=null;
        int longest=0;
        for(int i=1;i<anchors.size();i++){
            var a=anchors.get(i-1);
            var b=anchors.get(i);
            int gap=b.s()-a.s();
            if(gap<32 || gap<=longest || target!=null && (target.s()<=a.s() || target.s()>=b.s()))continue;
            int s=target==null?a.s()+gap/2:Math.clamp(target.s(),a.s()+16,b.s()-16);
            int from=(s-a.s())/3,to=(b.s()-s)/3;
            int lo=Math.max(minOffset,Math.max(a.offset()-from,b.offset()-to));
            int hi=Math.min(24,Math.min(a.offset()+from,b.offset()+to));
            if(lo>hi)continue;
            best=new Runway.Guide(s,Math.clamp(target==null?12:target.offset(),lo,hi));
            longest=gap;
        }
        return best;
    }
}
