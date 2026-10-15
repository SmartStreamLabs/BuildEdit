package com.smartstreamlabs.buildedit.river;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bounded 2D terrain-aware river planner. It deliberately plans columns rather than doing
 * expensive 3D pathfinding, then emits one ordinary BuildEdit change set.
 */
public final class RiverPlanner {
    private static final int GRID_STEP = 4;
    private static final int MAX_ROUTE_LENGTH = 1_600;
    private static final int MAX_CORRIDOR = 128;
    private static final int MIN_CHANNEL_WIDTH = 12;
    private static final int MAX_CHANNEL_WIDTH = 24;

    public RiverPlan plan(ServerLevel level, BlockPos first, BlockPos second) throws BuildEditException {
        return plan(level, first, second, 0);
    }

    /** X/Z inputs are sampled at the destination; height is a bounded intentional offset. */
    public RiverPlan plan(ServerLevel level, BlockPos first, BlockPos second, int heightOffset) throws BuildEditException {
        if (first.distSqr(second) < 16 * 16) {
            throw new BuildEditException("River endpoints must be at least 16 blocks apart.");
        }
        SurfaceCache surfaces = new SurfaceCache(level);
        Surface firstSurface = surfaces.get(first.getX(), first.getZ());
        Surface secondSurface = surfaces.get(second.getX(), second.getZ());
        BlockPos upstream = firstSurface.y() >= secondSurface.y() ? first : second;
        BlockPos downstream = upstream == first ? second : first;

        List<Point> route = findRoute(surfaces, upstream, downstream);
        if (route.size() < 2) {
            throw new BuildEditException("No safe terrain-aware river route was found between these endpoints.");
        }
        List<Station> stations = stations(surfaces, route, upstream, downstream, level.getMinBuildHeight() + 1, heightOffset);
        RiverBuild build = buildRiver(level, surfaces, stations);
        if (build.changes().isEmpty() && build.air().isEmpty()) {
            throw new BuildEditException("River route is fully blocked by protected structures.");
        }
        CompiledRiver compiled = toSchematic(build, "river/" + upstream.getX() + "_" + upstream.getZ());
        int routeLength = (int) Math.round(routeLength(route));
        int averageWidth = (int) Math.round(stations.stream().mapToInt(Station::width).average().orElse(0.0D));
        int maxDepth = stations.stream().mapToInt(Station::depth).max().orElse(0);
        return new RiverPlan(compiled.schematic(), compiled.anchor(), upstream, downstream, surfaces.size(), stations.size(),
                routeLength, averageWidth, maxDepth, build.waterBlocks(), build.bankBlocks(), build.bedBlocks(), build.vegetationBlocks(),
                build.protectedColumns(), List.copyOf(build.crossings()));
    }

    private List<Point> findRoute(SurfaceCache surfaces, BlockPos start, BlockPos end) throws BuildEditException {
        double dx = end.getX() - start.getX();
        double dz = end.getZ() - start.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length > MAX_ROUTE_LENGTH) {
            throw new BuildEditException("River endpoints are too far apart (maximum " + MAX_ROUTE_LENGTH + " blocks).");
        }
        double forwardX = dx / length;
        double forwardZ = dz / length;
        double sideX = -forwardZ;
        double sideZ = forwardX;
        int columns = Math.max(2, (int) Math.ceil(length / GRID_STEP) + 1);
        int half = Math.max(3, Math.min(MAX_CORRIDOR / GRID_STEP, (int) Math.ceil((16 + length * 0.16D) / GRID_STEP)));
        int span = half * 2 + 1;
        double[][] costs = new double[columns][span];
        int[][] parent = new int[columns][span];
        for (int i = 0; i < columns; i++) {
            java.util.Arrays.fill(costs[i], Double.POSITIVE_INFINITY);
            java.util.Arrays.fill(parent[i], -1);
        }
        int middle = half;
        costs[0][middle] = 0.0D;
        double sourceHeight = surfaces.get(start.getX(), start.getZ()).y();
        double mouthHeight = surfaces.get(end.getX(), end.getZ()).y();
        for (int i = 1; i < columns; i++) {
            double progress = i / (double) (columns - 1);
            for (int offset = 0; offset < span; offset++) {
                Point candidate = gridPoint(start, forwardX, forwardZ, sideX, sideZ, i, offset - half);
                Surface current = surfaces.get(candidate.x(), candidate.z());
                double desired = sourceHeight + (mouthHeight - sourceHeight) * progress;
                for (int previous = Math.max(0, offset - 1); previous <= Math.min(span - 1, offset + 1); previous++) {
                    if (!Double.isFinite(costs[i - 1][previous])) continue;
                    Point priorPoint = gridPoint(start, forwardX, forwardZ, sideX, sideZ, i - 1, previous - half);
                    Surface prior = surfaces.get(priorPoint.x(), priorPoint.z());
                    double rise = Math.max(0, current.y() - prior.y());
                    double slope = Math.abs(current.y() - prior.y());
                    double lateral = Math.abs(offset - middle) * 0.13D;
                    double grade = Math.abs(current.y() - desired) * 0.11D;
                    double valley = current.y() * 0.012D;
                    double obstacle = current.protectedColumn() ? 2_500D : 0.0D;
                    double candidateCost = costs[i - 1][previous] + 4.0D + lateral + grade + valley
                            + rise * 9.0D + slope * 0.75D + obstacle + Math.abs(offset - previous) * 1.4D;
                    if (candidateCost < costs[i][offset]) {
                        costs[i][offset] = candidateCost;
                        parent[i][offset] = previous;
                    }
                }
            }
        }
        int best = middle;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int offset = 0; offset < span; offset++) {
            double finishBias = Math.abs(offset - middle) * 20.0D;
            if (costs[columns - 1][offset] + finishBias < bestCost) {
                bestCost = costs[columns - 1][offset] + finishBias;
                best = offset;
            }
        }
        if (!Double.isFinite(bestCost)) {
            throw new BuildEditException("No safe terrain-aware river route was found.");
        }
        List<Point> raw = new ArrayList<>();
        for (int i = columns - 1, offset = best; i >= 0; i--) {
            raw.add(gridPoint(start, forwardX, forwardZ, sideX, sideZ, i, offset - half));
            offset = i == 0 ? middle : parent[i][offset];
            if (offset < 0) throw new BuildEditException("River route reconstruction failed.");
        }
        Collections.reverse(raw);
        raw.set(0, new Point(start.getX(), start.getZ()));
        raw.set(raw.size() - 1, new Point(end.getX(), end.getZ()));
        return densify(addNaturalMeander(surfaces, smooth(raw)));
    }

    private static Point gridPoint(BlockPos start, double forwardX, double forwardZ, double sideX, double sideZ,
                                   int forward, int side) {
        return new Point((int) Math.round(start.getX() + forwardX * forward * GRID_STEP + sideX * side * GRID_STEP),
                (int) Math.round(start.getZ() + forwardZ * forward * GRID_STEP + sideZ * side * GRID_STEP));
    }

    private static List<Point> smooth(List<Point> raw) {
        List<Point> result = new ArrayList<>(raw.size());
        result.add(raw.get(0));
        for (int i = 1; i < raw.size() - 1; i++) {
            Point a = raw.get(i - 1);
            Point b = raw.get(i);
            Point c = raw.get(i + 1);
            result.add(new Point((a.x() + 2 * b.x() + c.x()) / 4, (a.z() + 2 * b.z() + c.z()) / 4));
        }
        result.add(raw.get(raw.size() - 1));
        return result;
    }

    /** Adds broad, terrain-safe bends before emitting a dense one-block centerline. */
    private static List<Point> addNaturalMeander(SurfaceCache surfaces, List<Point> route) {
        if (route.size() < 4) return route;
        List<Point> result = new ArrayList<>(route.size());
        double amplitude = Math.max(1.5D, Math.min(8.0D, routeLength(route) * 0.055D));
        for (int index = 0; index < route.size(); index++) {
            if (index == 0 || index == route.size() - 1) {
                result.add(route.get(index));
                continue;
            }
            Point before = route.get(index - 1);
            Point current = route.get(index);
            Point after = route.get(index + 1);
            double dx = after.x() - before.x();
            double dz = after.z() - before.z();
            double norm = Math.max(0.001D, Math.hypot(dx, dz));
            double progress = index / (double) (route.size() - 1);
            double offset = Math.sin(Math.PI * progress) * Math.sin(Math.PI * 2.5D * progress) * amplitude;
            Point candidate = new Point((int) Math.round(current.x() - dz / norm * offset),
                    (int) Math.round(current.z() + dx / norm * offset));
            Surface candidateSurface = surfaces.get(candidate.x(), candidate.z());
            Surface originalSurface = surfaces.get(current.x(), current.z());
            result.add(!candidateSurface.protectedColumn() && Math.abs(candidateSurface.y() - originalSurface.y()) <= 8
                    ? candidate : current);
        }
        return result;
    }

    private static List<Point> densify(List<Point> route) {
        List<Point> result = new ArrayList<>();
        for (int index = 0; index < route.size() - 1; index++) {
            Point from = route.get(index);
            Point to = route.get(index + 1);
            int steps = Math.max(1, (int) Math.ceil(from.distance(to)));
            for (int step = 0; step < steps; step++) {
                double progress = step / (double) steps;
                Point point = new Point((int) Math.round(from.x() + (to.x() - from.x()) * progress),
                        (int) Math.round(from.z() + (to.z() - from.z()) * progress));
                if (result.isEmpty() || !result.get(result.size() - 1).equals(point)) result.add(point);
            }
        }
        Point last = route.get(route.size() - 1);
        if (result.isEmpty() || !result.get(result.size() - 1).equals(last)) result.add(last);
        return result;
    }

    private static double routeLength(List<Point> route) {
        double result = 0.0D;
        for (int index = 1; index < route.size(); index++) result += route.get(index - 1).distance(route.get(index));
        return result;
    }

    private List<Station> stations(SurfaceCache surfaces, List<Point> route, BlockPos upstream, BlockPos downstream,
                                   int minimumWaterY, int heightOffset) {
        List<Station> result = new ArrayList<>();
        double travelled = 0.0D;
        int previousWater = Math.max(minimumWaterY, surfaces.get(upstream.getX(), upstream.getZ()).y() - 1 + heightOffset);
        for (int index = 0; index < route.size(); index++) {
            Point point = route.get(index);
            if (index > 0) travelled += route.get(index - 1).distance(point);
            Point before = route.get(Math.max(0, index - 1));
            Point after = route.get(Math.min(route.size() - 1, index + 1));
            double dx = after.x() - before.x();
            double dz = after.z() - before.z();
            double norm = Math.max(0.001D, Math.sqrt(dx * dx + dz * dz));
            Surface surface = surfaces.get(point.x(), point.z());
            int terrainY = surface.y();
            int desiredWater = Math.max(minimumWaterY, Math.min(previousWater, terrainY - 1 + heightOffset));
            int dropStep = Math.max(8, route.size() / 12);
            int waterY = index == 0 ? desiredWater : Math.max(desiredWater,
                    previousWater - (index % dropStep == 0 ? 1 : 0));
            previousWater = waterY;
            double progress = index / (double) Math.max(1, route.size() - 1);
            double variation = Math.sin(progress * Math.PI * 2.0D) * 0.8D
                    + Math.sin(progress * Math.PI * 5.0D) * 0.35D;
            // Start with a useful river rather than a one-person stream. Longer routes widen
            // naturally, while the small variation keeps both banks from reading as a trench.
            int width = Math.max(MIN_CHANNEL_WIDTH, Math.min(MAX_CHANNEL_WIDTH,
                    12 + (int) (routeLength(route) / 150.0D) + (int) Math.round(variation)));
            int depth = Math.max(2, Math.min(5, 2 + width / 7 + (int) Math.round(Math.max(0.0D, variation))));
            result.add(new Station(point.x(), point.z(), terrainY, waterY, width, depth, dx / norm, dz / norm,
                    travelled, surface));
        }
        return result;
    }

    /**
     * Rasterizes one complete distance field for the whole centerline. No station is allowed to
     * create its own local hole; every world column is shaped exactly once from this field.
     */
    private RiverBuild buildRiver(ServerLevel level, SurfaceCache surfaces, List<Station> stations) throws BuildEditException {
        CorridorField corridor = rasterizeCorridor(stations);
        ChangeCollector changes = new ChangeCollector(level);
        Set<Long> protectedColumns = new HashSet<>();
        Map<Long, RiverCrossing> crossings = new LinkedHashMap<>();
        Set<Long> waterColumns = new HashSet<>();
        int[] counts = new int[3]; // water, banks, bed

        for (FieldCell cell : corridor.cells().values()) {
            Surface surface = surfaces.get(cell.x(), cell.z());
            if (surface.protectedColumn()) {
                long key = columnKey(cell.x(), cell.z());
                protectedColumns.add(key);
                crossings.putIfAbsent(key, new RiverCrossing(surface.crossingType(),
                        new BlockPos(cell.x(), surface.y(), cell.z()), (int) Math.round(cell.width())));
                continue;
            }
            rasterizeColumn(level, changes, waterColumns, counts, cell, surface);
        }

        WidthStats widths = validateChannelWidths(stations, corridor, waterColumns);
        int components = validateChannelConnectivity(waterColumns);
        validateWaterContainment(changes, waterColumns);
        BuildEdit.LOGGER.info("BuildEdit River corridor: samples={}, fieldColumns={}, waterComponents={}, "
                        + "plannedWidth={}/{}/{}, actualWidth={}/{}/{}",
                stations.size(), corridor.cells().size(), components,
                widths.plannedMin(), widths.plannedAverage(), widths.plannedMax(),
                widths.actualMin(), widths.actualAverage(), widths.actualMax());
        return new RiverBuild(changes.blocks(), changes.air(), counts[0], counts[1], counts[2], 0,
                protectedColumns.size(), new ArrayList<>(crossings.values()));
    }

    private static CorridorField rasterizeCorridor(List<Station> stations) {
        Map<Long, FieldCell> cells = new LinkedHashMap<>();
        for (int index = 0; index < stations.size() - 1; index++) {
            Station start = stations.get(index);
            Station end = stations.get(index + 1);
            double dx = end.x() - start.x();
            double dz = end.z() - start.z();
            double lengthSquared = Math.max(0.0001D, dx * dx + dz * dz);
            double radius = Math.max(start.width(), end.width()) * 0.5D + 4.5D;
            int minX = (int) Math.floor(Math.min(start.x(), end.x()) - radius);
            int maxX = (int) Math.ceil(Math.max(start.x(), end.x()) + radius);
            int minZ = (int) Math.floor(Math.min(start.z(), end.z()) - radius);
            int maxZ = (int) Math.ceil(Math.max(start.z(), end.z()) + radius);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double pointX = x + 0.5D;
                    double pointZ = z + 0.5D;
                    double t = clamp(((pointX - start.x()) * dx + (pointZ - start.z()) * dz) / lengthSquared, 0.0D, 1.0D);
                    double centerX = lerp(start.x(), end.x(), t);
                    double centerZ = lerp(start.z(), end.z(), t);
                    double width = lerp(start.width(), end.width(), t);
                    double influence = width * 0.5D + 4.5D;
                    double distance = Math.hypot(pointX - centerX, pointZ - centerZ);
                    if (distance > influence) continue;
                    FieldCell candidate = new FieldCell(x, z, distance, width,
                            lerp(start.depth(), end.depth(), t), lerp(start.waterY(), end.waterY(), t),
                            distance / influence);
                    long key = columnKey(x, z);
                    FieldCell existing = cells.get(key);
                    if (existing == null || candidate.influenceDistance() < existing.influenceDistance()) {
                        cells.put(key, candidate);
                    }
                }
            }
        }
        return new CorridorField(cells);
    }

    private void rasterizeColumn(ServerLevel level, ChangeCollector changes, Set<Long> waterColumns, int[] counts,
                                 FieldCell cell, Surface surface) {
        double halfWidth = cell.width() * 0.5D;
        int x = cell.x();
        int z = cell.z();
        int waterY = Math.max(level.getMinBuildHeight() + 1, (int) Math.round(cell.waterY()));
        if (cell.distance() <= halfWidth) {
            double normalized = clamp(cell.distance() / Math.max(1.0D, halfWidth), 0.0D, 1.0D);
            int depth = Math.max(1, (int) Math.round(1.0D + (cell.depth() - 1.0D) * (1.0D - normalized * normalized)));
            int bedY = Math.max(level.getMinBuildHeight(), waterY - depth);
            clearAbove(changes, x, z, bedY + 1, Math.max(surface.y() + 8, waterY + 2));
            changes.set(new BlockPos(x, bedY, z), bedMaterial(surface, x, z));
            counts[2]++;
            for (int y = bedY + 1; y <= waterY; y++) {
                changes.set(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                counts[0]++;
            }
            waterColumns.add(columnKey(x, z));
            return;
        }

        double bankProgress = clamp((cell.distance() - halfWidth) / 4.5D, 0.0D, 1.0D);
        if (bankProgress >= 0.999D) return; // preserve the outer boundary exactly
        int waterline = waterY + 1;
        int targetY = (int) Math.round(waterline + (surface.y() - waterline) * smoothStep(bankProgress));
        targetY = Math.max(waterline, Math.min(surface.y() + 3, targetY));
        if (targetY < surface.y()) {
            clearAbove(changes, x, z, targetY + 1, surface.y() + 6);
            changes.set(new BlockPos(x, targetY, z), bankMaterial(surface, bankProgress));
            counts[1]++;
        } else if (targetY > surface.y()) {
            for (int y = surface.y() + 1; y <= targetY; y++) {
                changes.set(new BlockPos(x, y, z), bankMaterial(surface, bankProgress));
                counts[1]++;
            }
        }
    }

    private static WidthStats validateChannelWidths(List<Station> stations, CorridorField field,
                                                    Set<Long> waterColumns) throws BuildEditException {
        int plannedMin = Integer.MAX_VALUE;
        int plannedMax = 0;
        int actualMin = Integer.MAX_VALUE;
        int actualMax = 0;
        int plannedTotal = 0;
        int actualTotal = 0;
        for (Station station : stations) {
            double normalX = -station.directionZ();
            double normalZ = station.directionX();
            int radius = (int) Math.ceil(station.width() * 0.5D + 1.0D);
            Set<Long> slice = new HashSet<>();
            for (int lateral = -radius; lateral <= radius; lateral++) {
                int x = (int) Math.round(station.x() + normalX * lateral);
                int z = (int) Math.round(station.z() + normalZ * lateral);
                long key = columnKey(x, z);
                FieldCell cell = field.cells().get(key);
                if (cell != null && cell.distance() <= cell.width() * 0.5D && waterColumns.contains(key)) slice.add(key);
            }
            int actual = slice.size();
            // A diagonal cross-section visits rounded block positions, so it cannot be judged
            // against its mathematical width one-for-one. It must still retain a substantial,
            // walkable water channel at every station.
            int required = Math.max(5, (int) Math.floor(station.width() * 0.45D));
            if (actual < required) {
                throw new BuildEditException("River corridor validation failed: expected about " + station.width()
                        + " water blocks wide but rasterized only " + actual + ".");
            }
            plannedMin = Math.min(plannedMin, station.width());
            plannedMax = Math.max(plannedMax, station.width());
            actualMin = Math.min(actualMin, actual);
            actualMax = Math.max(actualMax, actual);
            plannedTotal += station.width();
            actualTotal += actual;
        }
        int count = Math.max(1, stations.size());
        return new WidthStats(plannedMin, Math.round(plannedTotal / (float) count), plannedMax,
                actualMin, Math.round(actualTotal / (float) count), actualMax);
    }

    private static int validateChannelConnectivity(Set<Long> waterColumns) throws BuildEditException {
        if (waterColumns.isEmpty()) throw new BuildEditException("River corridor validation failed: no water channel was rasterized.");
        Set<Long> remaining = new HashSet<>(waterColumns);
        int components = 0;
        while (!remaining.isEmpty()) {
            components++;
            long start = remaining.iterator().next();
            java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>();
            queue.add(start);
            remaining.remove(start);
            while (!queue.isEmpty()) {
                long key = queue.removeFirst();
                int x = (int) (key >> 32);
                int z = (int) key;
                for (int[] direction : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    long neighbour = columnKey(x + direction[0], z + direction[1]);
                    if (remaining.remove(neighbour)) queue.addLast(neighbour);
                }
            }
        }
        if (components != 1) {
            throw new BuildEditException("River corridor validation failed: water rasterized into " + components + " disconnected sections.");
        }
        return components;
    }

    /**
     * A naturally stepped river can have adjacent channel columns whose water surface differs
     * by one block. At the higher surface that neighbour is AIR, but it is still part of the
     * planned river and is therefore not a bank leak. Only AIR outside the water footprint is
     * an uncontained edge.
     */
    private static void validateWaterContainment(ChangeCollector changes, Set<Long> waterColumns)
            throws BuildEditException {
        for (Map.Entry<BlockPos, BlockState> entry : changes.blocks().entrySet()) {
            if (!entry.getValue().is(Blocks.WATER)) continue;
            BlockPos water = entry.getKey();
            for (int[] direction : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                BlockPos neighbourPos = water.offset(direction[0], 0, direction[1]);
                if (waterColumns.contains(columnKey(neighbourPos.getX(), neighbourPos.getZ()))) continue;
                BlockState neighbour = changes.finalState(neighbourPos);
                if (neighbour.isAir()) {
                    throw new BuildEditException("River flood validation failed: water would escape the planned corridor.");
                }
            }
        }
    }

    private static void clearAbove(ChangeCollector changes, int x, int z, int fromY, int toY) {
        for (int y = fromY; y <= toY; y++) changes.clear(new BlockPos(x, y, z));
    }

    private BlockState bedMaterial(Surface surface, int x, int z) {
        String biome = surface.biome();
        // Eight-block patches keep the bed coherent instead of producing per-block noise.
        int patch = Math.floorMod(Math.floorDiv(x, 8) * 31 + Math.floorDiv(z, 8) * 17, 19);
        if (biome.contains("desert") || biome.contains("beach")) return patch < 13 ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        if (biome.contains("swamp")) return patch < 10 ? Blocks.MUD.defaultBlockState() : Blocks.CLAY.defaultBlockState();
        if (biome.contains("snow") || biome.contains("frozen")) return patch < 9 ? Blocks.GRAVEL.defaultBlockState() : Blocks.STONE.defaultBlockState();
        if (patch < 8) return Blocks.GRAVEL.defaultBlockState();
        if (patch < 13) return Blocks.SAND.defaultBlockState();
        if (patch < 16) return Blocks.CLAY.defaultBlockState();
        return localRock(surface);
    }

    private BlockState bankMaterial(Surface surface, double progress) {
        String biome = surface.biome();
        if (biome.contains("desert") || biome.contains("beach")) return progress < 0.55D ? Blocks.SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
        if (biome.contains("snow") || biome.contains("frozen")) return progress < 0.5D ? Blocks.DIRT.defaultBlockState() : Blocks.SNOW_BLOCK.defaultBlockState();
        if (biome.contains("swamp")) return progress < 0.6D ? Blocks.MUD.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        BlockState sampled = surface.ground();
        if (sampled.is(Blocks.GRASS_BLOCK) || sampled.is(Blocks.DIRT) || sampled.is(Blocks.COARSE_DIRT)
                || sampled.is(Blocks.PODZOL) || sampled.is(Blocks.MUD) || sampled.is(Blocks.SAND)
                || sampled.is(Blocks.RED_SAND) || sampled.is(Blocks.GRAVEL)) {
            return sampled.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : sampled;
        }
        return Blocks.DIRT.defaultBlockState();
    }

    private static BlockState naturalBankMaterial(Surface surface) {
        BlockState sampled = surface.ground();
        return sampled.isAir() || !sampled.getFluidState().isEmpty() ? Blocks.DIRT.defaultBlockState() : sampled;
    }

    private static BlockState localRock(Surface surface) {
        BlockState ground = surface.ground();
        return ground.is(Blocks.SAND) || ground.is(Blocks.DIRT) || ground.is(Blocks.GRASS_BLOCK)
                ? Blocks.STONE.defaultBlockState() : ground;
    }

    private static double lerp(double start, double end, double progress) {
        return start + (end - start) * progress;
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static double smoothStep(double value) {
        double clamped = clamp(value, 0.0D, 1.0D);
        return clamped * clamped * (3.0D - 2.0D * clamped);
    }

    private static BlockState vegetation(Station station, int index, int lateral) {
        String biome = station.surface().biome();
        if (biome.contains("desert") || biome.contains("snow") || biome.contains("frozen")) return null;
        int value = Math.floorMod(index * 11 + lateral * 5, 7);
        if (biome.contains("swamp")) return value == 0 ? Blocks.FERN.defaultBlockState() : Blocks.SHORT_GRASS.defaultBlockState();
        return value == 0 ? Blocks.FERN.defaultBlockState() : Blocks.SHORT_GRASS.defaultBlockState();
    }

    private static CompiledRiver toSchematic(RiverBuild build, String name) throws BuildEditException {
        List<BlockPos> positions = new ArrayList<>();
        positions.addAll(build.changes().keySet());
        positions.addAll(build.air());
        if (positions.isEmpty()) throw new BuildEditException("River plan contains no changes.");
        int minX = positions.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int minY = positions.stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int minZ = positions.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int maxX = positions.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int maxY = positions.stream().mapToInt(BlockPos::getY).max().orElseThrow();
        int maxZ = positions.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        Dimensions size = new Dimensions(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        List<SchematicBlock> blocks = new ArrayList<>(build.changes().size());
        for (Map.Entry<BlockPos, BlockState> entry : build.changes().entrySet()) {
            BlockPos p = entry.getKey();
            blocks.add(new SchematicBlock(p.getX() - minX, p.getY() - minY, p.getZ() - minZ, entry.getValue(), null));
        }
        int[] air = new int[build.air().size()];
        int index = 0;
        for (BlockPos p : build.air()) {
            air[index++] = (p.getX() - minX) + size.x() * ((p.getZ() - minZ) + size.z() * (p.getY() - minY));
        }
        return new CompiledRiver(new SchematicData(name, size, blocks, size.volume(), null, air),
                new BlockPos(minX, minY, minZ));
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private final class SurfaceCache {
        private final ServerLevel level;
        private final Map<Long, Surface> surfaces = new HashMap<>();

        private SurfaceCache(ServerLevel level) { this.level = level; }

        private Surface get(int x, int z) {
            return surfaces.computeIfAbsent(columnKey(x, z), ignored -> sample(x, z));
        }

        private Surface sample(int x, int z) {
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            boolean protectedColumn = false;
            RiverCrossing.Type type = RiverCrossing.Type.STRUCTURE;
            for (int depth = 0; depth <= 5; depth++) {
                BlockPos check = pos.below(depth);
                BlockState candidate = level.getBlockState(check);
                if (level.getBlockEntity(check) != null || isProtectedConstruction(candidate)) {
                    protectedColumn = true;
                    type = crossingType(candidate);
                    break;
                }
            }
            String biome = level.getBiome(pos).unwrapKey().map(key -> key.location().getPath()).orElse("plains");
            return new Surface(y, state, biome, protectedColumn, type);
        }

        private int size() { return surfaces.size(); }
    }

    private static RiverCrossing.Type crossingType(BlockState state) {
        String path = state.getBlock().builtInRegistryHolder().key().location().getPath();
        if (path.contains("rail")) return RiverCrossing.Type.RAIL;
        if (path.contains("road") || path.contains("asphalt") || path.contains("pavement")
                || path.contains("concrete") || state.is(Blocks.DIRT_PATH)) return RiverCrossing.Type.ROAD;
        return RiverCrossing.Type.STRUCTURE;
    }

    /** Keep protection conservative: natural terrain must never become an accidental building. */
    private static boolean isProtectedConstruction(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced()
                || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY) || state.is(Blocks.MUD) || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.BEDROCK)) {
            return false;
        }
        String path = state.getBlock().builtInRegistryHolder().key().location().getPath();
        return path.contains("rail") || path.contains("road") || path.contains("asphalt")
                || path.contains("pavement") || path.contains("concrete") || path.contains("plank")
                || path.contains("brick") || path.contains("glass") || path.contains("door")
                || path.contains("fence") || path.contains("wall") || path.contains("chest")
                || path.contains("barrel") || path.contains("furnace") || path.contains("machine");
    }

    private static final class ChangeCollector {
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        private final Set<BlockPos> air = new HashSet<>();

        private ChangeCollector(ServerLevel level) { this.level = level; }

        private void set(BlockPos position, BlockState state) {
            if (position.getY() < level.getMinBuildHeight() || position.getY() >= level.getMaxBuildHeight()) return;
            if (level.getBlockState(position).equals(state)) {
                blocks.remove(position);
                air.remove(position);
                return;
            }
            blocks.put(position.immutable(), state);
            air.remove(position);
        }

        private void clear(BlockPos position) {
            if (position.getY() < level.getMinBuildHeight() || position.getY() >= level.getMaxBuildHeight()) return;
            if (level.getBlockState(position).isAir()) {
                blocks.remove(position);
                air.remove(position);
                return;
            }
            blocks.remove(position);
            air.add(position.immutable());
        }

        private Map<BlockPos, BlockState> blocks() { return blocks; }
        private Set<BlockPos> air() { return air; }

        private BlockState finalState(BlockPos position) {
            BlockState changed = blocks.get(position);
            if (changed != null) return changed;
            if (air.contains(position)) return Blocks.AIR.defaultBlockState();
            return level.getBlockState(position);
        }
    }

    private record Point(int x, int z) {
        private double distance(Point other) { return Math.hypot(other.x - x, other.z - z); }
    }

    private record Surface(int y, BlockState ground, String biome, boolean protectedColumn, RiverCrossing.Type crossingType) { }

    private record Station(int x, int z, int terrainY, int waterY, int width, int depth,
                           double directionX, double directionZ, double travelled, Surface surface) { }

    /** One immutable result of the global segment-distance rasterization for a world X/Z column. */
    private record FieldCell(int x, int z, double distance, double width, double depth, double waterY,
                             double influenceDistance) { }

    private record CorridorField(Map<Long, FieldCell> cells) { }

    private record WidthStats(int plannedMin, int plannedAverage, int plannedMax,
                              int actualMin, int actualAverage, int actualMax) { }

    private record RiverBuild(Map<BlockPos, BlockState> changes, Set<BlockPos> air, int waterBlocks, int bankBlocks,
                              int bedBlocks, int vegetationBlocks, int protectedColumns,
                              List<RiverCrossing> crossings) { }

    private record CompiledRiver(SchematicData schematic, BlockPos anchor) { }
}
