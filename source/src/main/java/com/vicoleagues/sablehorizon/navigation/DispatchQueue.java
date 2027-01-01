package com.vicoleagues.sablehorizon.navigation;

import java.util.Comparator;

/** Server ticks only. A committed route always wins. Thirty seconds of waiting earns
 * one priority step. The bonus for an operator's choice applies to one stop only. */
public final class DispatchQueue {
    public record Request(boolean locked,boolean first,int priority,long since,long eta,long serial) {
        private long score(long now) {
            return (first?4:0)+Math.clamp(priority,0,3)+Math.max(0,now-since)/600;
        }
    }
    public static Comparator<Request> order(long now) {
        return Comparator.comparing(Request::locked).reversed()
                .thenComparing(Comparator.comparingLong((Request r)->r.score(now)).reversed())
                .thenComparingLong(Request::eta).thenComparingLong(Request::since)
                .thenComparingLong(Request::serial);
    }
    public static boolean compatible(RailPlatform scheduled,RailPlatform candidate,int trainLength) {
        return scheduled!=null && candidate!=null && !scheduled.group().isEmpty()
                && scheduled.group().equals(candidate.group()) && scheduled.direction()==candidate.direction()
                && trainLength>0 && trainLength<=candidate.length();
    }
    private DispatchQueue() {}
}
