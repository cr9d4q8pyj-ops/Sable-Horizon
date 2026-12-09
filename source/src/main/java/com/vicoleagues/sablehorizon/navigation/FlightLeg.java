package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One server-tick state machine per leg. No world access or direct body mutation. */
public final class FlightLeg {
    public static final double TRANSIT_SPEED_TOLERANCE=0.5;
    public static final double TRANSIT_ATTITUDE_TOLERANCE=Math.toRadians(5);
    private static final double TRANSIT_ANGULAR_SPEED_TOLERANCE=0.1,DOCK_ANGULAR_SPEED_TOLERANCE=0.05;
    public enum Phase { CLIMBING, ALIGNING_DEPARTURE, CRUISING, ALIGNING_ARRIVAL, DESCENDING, HOLDING }
    public record Step(Vector3d target, String status, boolean arrived, boolean departed, boolean phaseChanged) {}
    private Phase phase=Phase.CLIMBING;
    private double departureX=Double.NaN,departureZ=Double.NaN;
    private int stable,waited;
    public Phase phase() { return phase; }
    public int waited() { return waited; }
    public void resetStability(){stable=0;}
    public void restart() { phase=Phase.CLIMBING;departureX=departureZ=Double.NaN;stable=waited=0; }
    public Vector3d target(Vector3dc point,int cruiseY,Vector3dc dock) {
        if(!Double.isFinite(departureX+departureZ)) { departureX=point.x();departureZ=point.z(); }
        return switch(phase) {
            case CLIMBING,ALIGNING_DEPARTURE -> new Vector3d(departureX,cruiseY,departureZ);
            case CRUISING,ALIGNING_ARRIVAL -> new Vector3d(dock.x(),cruiseY,dock.z());
            case DESCENDING,HOLDING -> new Vector3d(dock);
        };
    }
    public Step tick(Vector3dc point,Vector3dc velocity,Vector3dc omega,int cruiseY,Vector3dc dock,int waitTicks) {
        return tick(point,velocity,omega,cruiseY,dock,waitTicks,false,0);
    }
    public Step tick(Vector3dc point,Vector3dc velocity,Vector3dc omega,int cruiseY,Vector3dc dock,int waitTicks,
            boolean headingRequired,double angularError) {
        return tick(point,velocity,omega,cruiseY,dock,waitTicks,headingRequired,angularError,false,true);
    }
    public Step tick(Vector3dc point,Vector3dc velocity,Vector3dc omega,int cruiseY,Vector3dc dock,int waitTicks,
            boolean headingRequired,double angularError,boolean waypoint,boolean departureAllowed) {
        if(!point.isFinite()||!velocity.isFinite()||!omega.isFinite()||!dock.isFinite())throw new IllegalArgumentException("INVALID_FLIGHT_STATE");
        if(!Double.isFinite(angularError)||angularError<0)throw new IllegalArgumentException("INVALID_FLIGHT_ATTITUDE");
        if(!waypoint&&cruiseY<dock.y())throw new IllegalArgumentException("巡航高度必须不低于所有站点的停靠高度");
        Phase previous=phase;boolean arrived=false,departed=false;
        boolean settled=settled(point,velocity,omega,cruiseY,dock,angularError);
        stable=settled?Math.min(20,stable+1):0;
        switch(phase) {
            case CLIMBING,ALIGNING_DEPARTURE,CRUISING,ALIGNING_ARRIVAL -> {
                if(stable>=5) {
                    if(phase==Phase.CRUISING&&waypoint)return new Step(target(point,cruiseY,dock),"WAYPOINT",false,true,true);
                    phase=switch(phase){
                        case CLIMBING -> headingRequired?Phase.ALIGNING_DEPARTURE:Phase.CRUISING;
                        case ALIGNING_DEPARTURE -> Phase.CRUISING;
                        case CRUISING -> headingRequired?Phase.ALIGNING_ARRIVAL:Phase.DESCENDING;
                        case ALIGNING_ARRIVAL -> Phase.DESCENDING;
                        default -> throw new IllegalStateException("无效航段阶段");
                    };
                    stable=0;
                }
            }
            case DESCENDING -> {
                if(stable>=20) { phase=Phase.HOLDING;arrived=true;waited=0;departed=waitTicks==0&&departureAllowed; }
            }
            case HOLDING -> {
                // Arrival is an edge, never repeated when a docked vehicle drifts and settles again.
                // Drift pauses the dwell clock; it must not erase time already spent at the station.
                if(stable>=20)waited=Math.min(NavigationRoute.MAX_WAIT_TICKS,waited+1);
                departed=stable>=20&&waited>=waitTicks&&departureAllowed;
            }
        }
        String status=switch(phase) {
            case CLIMBING -> "CLIMBING";
            case ALIGNING_DEPARTURE -> "ALIGNING_DEPARTURE";
            case CRUISING -> "CRUISING";
            case ALIGNING_ARRIVAL -> "ALIGNING_ARRIVAL";
            case DESCENDING -> "DESCENDING";
            case HOLDING -> stable>=20?(waited>=waitTicks&&!departureAllowed?"WAITING_SIGNAL":"AT_STATION"):"APPROACHING";
        };
        return new Step(target(point,cruiseY,dock),status,arrived,departed,previous!=phase);
    }
    /** Transit gates allow residual motion while control keeps correcting to the same precise target. */
    public boolean settled(Vector3dc point,Vector3dc velocity,Vector3dc omega,int cruiseY,Vector3dc dock,double angularError) {
        boolean docking=phase==Phase.DESCENDING||phase==Phase.HOLDING;
        return point.distance(target(point,cruiseY,dock))<=NavigationService.POSITION_TOLERANCE
                &&velocity.length()<=(docking?NavigationService.SPEED_TOLERANCE:TRANSIT_SPEED_TOLERANCE)
                &&omega.length()<=(docking?DOCK_ANGULAR_SPEED_TOLERANCE:TRANSIT_ANGULAR_SPEED_TOLERANCE)
                &&angularError<=(docking?NavigationService.ATTITUDE_TOLERANCE:TRANSIT_ATTITUDE_TOLERANCE);
    }
    public CompoundTag save() {
        var tag=new CompoundTag();tag.putInt("Schema",2);tag.putString("Phase",phase.name());tag.putInt("Waited",waited);
        if(Double.isFinite(departureX+departureZ)) { tag.putDouble("DepartureX",departureX);tag.putDouble("DepartureZ",departureZ); }
        return tag;
    }
    public static FlightLeg load(CompoundTag tag) {
        var leg=new FlightLeg();
        // Older legs had no departure/arrival turn gates. Re-enter safely from
        // the current location rather than descending with a new heading target.
        if(tag.getInt("Schema")<2)return leg;
        try { leg.phase=Phase.valueOf(tag.getString("Phase")); }
        catch(IllegalArgumentException ignored) { return leg; }
        if(tag.contains("DepartureX")&&tag.contains("DepartureZ")) {
            leg.departureX=tag.getDouble("DepartureX");leg.departureZ=tag.getDouble("DepartureZ");
            if(!Double.isFinite(leg.departureX+leg.departureZ)) { leg.restart();return leg; }
        } else { leg.restart();return leg; }
        leg.waited=Math.clamp(tag.getInt("Waited"),0,NavigationRoute.MAX_WAIT_TICKS);
        // Stabilization is measured again after loading; HOLDING does not generate another arrival.
        return leg;
    }
}
