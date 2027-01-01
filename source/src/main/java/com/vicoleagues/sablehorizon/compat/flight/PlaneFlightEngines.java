package com.vicoleagues.sablehorizon.compat.flight;

import ace.flight.api.IFCCThruster;
import ace.flight.block.SmartVectorThrusterBlockEntity;
import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirplaneDrive;
import com.vicoleagues.sablehorizon.cockpit.EngineControlState;
import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;

/** FC 0.6.2 only. The cockpit owns the one physical impulse, even for linked engines. */
final class PlaneFlightEngines {
    private static final String PROP = "dev.eriksonn.aeronautics.content.blocks.propeller.";
    private Set<BlockEntity> engines = Set.of();
    private ServerSubLevel body;
    private BlockPos owner;
    private long scanned = Long.MIN_VALUE;

    boolean contains(ServerSubLevel sub, BlockEntity engine) {
        return body==sub && engines.contains(engine);
    }

    void step(FlightCockpit cab, ServerSubLevel sub, AirplaneDrive drive, boolean throttle) {
        if (body != sub || !cab.getBlockPos().equals(owner)) {
            release();
            body = sub;
            owner = cab.getBlockPos().immutable();
        }
        long now = sub.getLevel().getGameTime();
        if (now != scanned) scan(sub, now);
        for (var be : engines) {
            if (be.isRemoved()) continue;
            var pos = be.getBlockPos();
            if (NavigationAccess.entity(sub.getLevel(), pos) != be
                    || NavigationAccess.subAt(sub.getLevel(), pos) != sub || !EngineControlState.enabled(be)) {
                release(be);
                continue;
            }
            if (be instanceof SmartVectorThrusterBlockEntity smart) {
                // Linking a swivel-mounted engine would silently unlink its mount.
                if (smart.isClusterMember() || smart.getLinkedSwivelMountPos() != null) {
                    release(be);
                    continue;
                }
                if (smart.getLinkedComputerPos() == null) smart.setLinkedComputer(pos, owner);
                if (!owner.equals(smart.getLinkedComputerPos())) continue;
                var direction = smart.getNozzleDirection().getOpposite();
                var axis = new Vector3d(direction.getStepX(), direction.getStepY(), direction.getStepZ());
                double capacity = throttle && smart.active && smart.hasPropellantForThrust()
                        ? smart.getEffectiveMaxThrustForComputer() : 0;
                double force = drive.addEngine(arm(pos, smart.getBodyThrustCenterOffset()), axis, capacity);
                // Linked Smart engines suppress direct redstone force but bill fuel against this vector.
                drive.reportOutput(force, f -> smart.setAllocatedForce(new double[]{axis.x * f, axis.y * f, axis.z * f}));
            } else {
                var engine = (IFCCThruster) be;
                if (!engine.isFCCLinked()) engine.setFCCLinked(pos, owner);
                if (!engine.isFCCLinked() || !owner.equals(engine.getFCCLinkedComputerPos())) continue;
                // Clearing a link would restore uncontrolled shaft power, even at idle.
                if (!engine.isFCCLinkConfigurationValid()) {
                    silence(engine);
                    continue;
                }
                var axis = new Vector3d(engine.getFCCForceDirection());
                double capacity = throttle && engine.isFCCActive() ? engine.getFCCMaxThrust() : 0;
                // Some implementations return the forward rating by default
                // even when reverse is unsupported. Require both capability and permission.
                if (throttle && drive.reversing() && engine.isFCCActive()
                        && axis.x * drive.forward().getStepX() + axis.z * drive.forward().getStepZ() > 0
                        && engine.isFCCReversible() && engine.isFCCReverseAllowed()) {
                    axis.set(engine.getFCCReverseForceDirection());
                    capacity = engine.getFCCReverseMaxThrust();
                }
                double force=drive.addEngine(arm(pos,engine.getFCCThrustCenterOffset()),axis,capacity);
                if (be instanceof FlightCockpit.DrivenPropeller && force>0) {
                    // Wait for the whole-aircraft reverse limiter before asking FC for a signed rotor speed.
                    double rating=capacity;
                    drive.reportOutput(force, delivered -> {
                        engine.setFCCAllocatedForce(new double[]{axis.x*delivered,axis.y*delivered,axis.z*delivered});
                        engine.setFCCControlActive(true);
                        engine.setFCCThrottle((float)Math.clamp(delivered/rating,0,1));
                    });
                } else silence(engine);
            }
        }
    }

    private Vector3d arm(BlockPos pos, float[] offset) {
        return new Vector3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5)
                .add(offset[0], offset[1], offset[2]).sub(body.getMassTracker().getCenterOfMass());
    }

    private void scan(ServerSubLevel sub, long tick) {
        var chunks = sub.getPlot().getLoadedChunks();
        if (chunks.size() > 512) throw new IllegalStateException("SCAN_BUDGET_EXCEEDED");
        var next = new LinkedHashSet<BlockEntity>();
        int nativeCount = NativeEngine.Layout.read(sub).engines().size();
        int visited = 0;
        for (var holder : chunks) for (var be : holder.getChunk().getBlockEntities().values()) {
            if (++visited > 4096) throw new IllegalStateException("SCAN_BUDGET_EXCEEDED");
            if (be.isRemoved() || be instanceof NativeEngine) continue;
            if (be instanceof SmartVectorThrusterBlockEntity smart) {
                // FC computes shared fuel and aggregate capacity on the cluster controller.
                if (smart.isClusterMember() || smart.getLinkedSwivelMountPos() != null) continue;
            } else if (!(be instanceof IFCCThruster) || !fixedEngine(be)) continue;
            next.add(be);
            if (nativeCount + next.size() > 128) throw new IllegalStateException("ENGINE_LIMIT_EXCEEDED");
        }
        for (var be : engines) if (!next.contains(be)) release(be);
        engines = next;
        scanned = tick;
    }

    // IFCCThruster's default control and throttle methods are no-ops. Only accept audited implementations.
    private static boolean fixedEngine(BlockEntity be) {
        return switch (be.getClass().getName()) {
            case "com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity",
                 PROP + "small.andesite.AndesitePropellerBlockEntity",
                 PROP + "small.wooden.WoodenPropellerBlockEntity",
                 PROP + "small.smart_propeller.SmartPropellerBlockEntity",
                 PROP + "bearing.propeller_bearing.PropellerBearingBlockEntity" -> true;
            default -> false;
        };
    }

    private static void silence(IFCCThruster engine) {
        engine.setFCCAllocatedForce(new double[3]);
        engine.setFCCControlActive(false);
        engine.setFCCThrottle(0);
    }

    private void release(BlockEntity be) {
        if (be.isRemoved()) return;
        try {
            if (be instanceof SmartVectorThrusterBlockEntity smart) {
                if (!owner.equals(smart.getLinkedComputerPos())) return;
                smart.setAllocatedForce(new double[3]);
                smart.clearLinkedComputer();
            } else if (be instanceof IFCCThruster engine && owner.equals(engine.getFCCLinkedComputerPos())) {
                silence(engine);
                engine.clearFCCLinked();
            }
        } catch (RuntimeException failure) {
            SableHorizon.LOG.warn("Could not release airplane engine at {}", be.getBlockPos(), failure);
        }
    }

    void release() {
        for (var be : engines) release(be);
        engines = Set.of();
        scanned = Long.MIN_VALUE;
        body = null;
        owner = null;
    }
}
