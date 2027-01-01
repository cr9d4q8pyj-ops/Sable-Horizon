package com.vicoleagues.sablehorizon.crew;

import com.vicoleagues.sablehorizon.airport.Runway;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import com.vicoleagues.sablehorizon.navigation.TransportMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/** NPC arrivals near a configured airport, independent of vanilla ambient mobs. */
final class AirportCrewSpawn {
    private static final int[] HEIGHTS = {2, 1, 0, 3, -1};
    private record Visit(ServerLevel level, Runway runway, double distance, List<Runway> fields) {}

    static void fillVacancies(MinecraftServer server, boolean captain, boolean officer) {
        List<Visit> visits = new ArrayList<>();
        var stations = NavigationData.get(server).stations.values();
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) continue;
            var fields = stations.stream().filter(s -> s.dimension().equals(level.dimension().location().toString())
                    && s.settings().mode() == TransportMode.AIRPLANE && s.settings().runway() != null)
                    .map(s -> s.settings().runway()).toList();
            for (var runway : fields) {
                double distance = level.players().stream().filter(p -> p.isAlive() && !p.isSpectator() && !(p instanceof FakePlayer))
                        .mapToDouble(p -> p.distanceToSqr(Vec3.atCenterOf(runway.pad()))).min().orElse(Double.MAX_VALUE);
                if (distance <= 96 * 96) visits.add(new Visit(level, runway, distance, fields));
            }
        }
        visits.sort(Comparator.comparingDouble(Visit::distance));
        for (var visit : visits) {
            if (captain && spawn(visit, Crew.CAPTAIN.get())) captain = false;
            if (officer && spawn(visit, Crew.FIRST_OFFICER.get())) officer = false;
            if (!captain && !officer) return;
        }
    }

    private static boolean spawn(Visit visit, EntityType<CrewAnimal> type) {
        var level = visit.level();
        var r = visit.runway();
        var crew = type.create(level);
        if (crew == null) return false;
        for (int attempt = 0; attempt < 32; attempt++) {
            // Start at the Pine Creek porch, then try the terminal side of the taxiway.
            int s = r.stand() + (attempt == 0 ? (crew.isCaptain() ? -18 : -17) : level.random.nextInt(41) - 20);
            int t = (int)Math.round(r.taxi(s)) + r.hand() * (r.margin() + (attempt == 0 ? 17 : 6 + level.random.nextInt(15)));
            var base = r.point(s, t);
            if (!level.areEntitiesLoaded(ChunkPos.asLong(base)) || onPavement(visit.fields(), base)) continue;
            for (int dy : HEIGHTS) {
                var pos = base.above(dy);
                if (!level.isInWorldBounds(pos.below()) || !level.isInWorldBounds(pos.above())
                        || !level.getWorldBorder().isWithinBounds(pos) || !level.isAreaLoaded(pos, 1)) continue;
                var floor = pos.below();
                if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                        || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) continue;
                Vec3 feet = Vec3.atBottomCenterOf(pos);
                float yaw = r.direction().getClockWise().toYRot() + (r.hand() > 0 ? 180 : 0);
                crew.moveTo(feet.x, feet.y, feet.z, yaw, 0);
                var box = crew.getBoundingBox();
                if (WalkNodeEvaluator.getPathTypeStatic(crew, pos) != PathType.WALKABLE
                        || !level.noCollision(crew, box) || !level.getEntities(crew, box, Entity::isAlive).isEmpty()
                        || level.hasNearbyAlivePlayer(feet.x, feet.y, feet.z, 4)) continue;
                crew.setYBodyRot(yaw);
                crew.setYHeadRot(yaw);
                crew.assignHome(pos);
                return level.addFreshEntity(crew);
            }
        }
        return false;
    }

    private static boolean onPavement(List<Runway> fields, BlockPos pos) {
        double x = pos.getX() + .5, z = pos.getZ() + .5;
        for (var r : fields)
            if (Math.abs(r.start().getY() - pos.getY()) <= 4
                    && r.pavement((int)r.along(x, z), (int)r.right(x, z))) return true;
        return false;
    }
}
