package com.smartstreamlabs.buildedit.road;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Produces a bounded, server-side road change set. It never edits the world itself: the result is
 * handed to BuildEdit's usual preview, confirmation, scheduler, and undo pipeline.
 */
public final class RoadPlanner {
    private static final double SAMPLE_SPACING = 0.5D;
    private static final double WIDTH_SAMPLE_SPACING = 0.25D;
    private static final int MAX_HORIZONTAL_LENGTH = 16_384;
    private static final int MAX_PLANNED_BLOCKS = 1_000_000;

    public RoadPlan plan(ServerLevel level, ForestSelectionManager.Endpoints endpoints, RoadSettings settings)
            throws BuildEditException {
        settings.validate();
        validateEndpoints(level, endpoints);

        List<PathSample> path = createPath(endpoints, settings);
        int[] heights = createHeightProfile(level, endpoints, path, settings);
        PlannedBlocks planned = new PlannedBlocks();
        Map<Long, SurfaceColumn> roadColumns = rasterizeRoad(path, heights, settings.width());
        Map<Long, SurfaceColumn> sidewalkColumns = settings.sidewalk()
                ? rasterizeSidewalk(path, heights, settings, roadColumns)
                : Map.of();

        BlockState roadState = settings.roadBlock().defaultBlockState();
        BlockState sidewalkState = settings.sidewalkBlock().defaultBlockState();
        BlockState foundationState = settings.foundationBlock().defaultBlockState();
        for (SurfaceColumn column : roadColumns.values()) {
            addRoadSurface(level, planned, column.position(), roadState, settings, foundationState, RoadPart.ROAD);
        }
        for (SurfaceColumn column : sidewalkColumns.values()) {
            addRoadSurface(level, planned, column.position(), sidewalkState, settings, foundationState, RoadPart.SIDEWALK);
        }
        if (settings.streetlights()) {
            addStreetlights(level, planned, path, heights, settings, roadColumns, sidewalkColumns);
        }
        if (planned.blocks.size() > MAX_PLANNED_BLOCKS) {
            throw new BuildEditException("Road preview would contain " + planned.blocks.size()
                    + " blocks; limit is " + MAX_PLANNED_BLOCKS + ".");
        }
        if (planned.blocks.isEmpty()) {
            throw new BuildEditException("Road generator produced no safe blocks to preview.");
        }

        BlockPos origin = minimum(planned.blocks.keySet());
        BlockPos maximum = maximum(planned.blocks.keySet());
        List<SchematicBlock> blocks = planned.blocks.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> entry) -> entry.getKey().getY())
                        .thenComparingInt(entry -> entry.getKey().getX())
                        .thenComparingInt(entry -> entry.getKey().getZ()))
                .map(entry -> new SchematicBlock(
                        entry.getKey().getX() - origin.getX(),
                        entry.getKey().getY() - origin.getY(),
                        entry.getKey().getZ() - origin.getZ(),
                        entry.getValue(), null))
                .toList();
        Dimensions size = new Dimensions(
                maximum.getX() - origin.getX() + 1,
                maximum.getY() - origin.getY() + 1,
                maximum.getZ() - origin.getZ() + 1);
        SchematicData schematic = new SchematicData(
                "road/" + settings.roadBlockId() + "/" + settings.seed(), size, blocks,
                (long) size.getX() * size.getY() * size.getZ());
        return new RoadPlan(schematic, origin, endpoints, settings, path.size(), planned.roadBlocks,
                planned.sidewalkBlocks, planned.supportBlocks, planned.clearedBlocks, planned.lampBlocks);
    }

    private static void validateEndpoints(ServerLevel level, ForestSelectionManager.Endpoints endpoints)
            throws BuildEditException {
        if (endpoints == null || endpoints.pos1() == null || endpoints.pos2() == null) {
            throw new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe first.");
        }
        if (level.isOutsideBuildHeight(endpoints.pos1()) || level.isOutsideBuildHeight(endpoints.pos2())) {
            throw new BuildEditException("Road endpoints must be inside the world's build height.");
        }
        if (!level.getWorldBorder().isWithinBounds(endpoints.pos1())
                || !level.getWorldBorder().isWithinBounds(endpoints.pos2())) {
            throw new BuildEditException("Road endpoints must be inside the world border.");
        }
        double horizontalDistance = horizontalDistance(endpoints.pos1(), endpoints.pos2());
        if (horizontalDistance > MAX_HORIZONTAL_LENGTH) {
            throw new BuildEditException("Road endpoint distance " + Math.round(horizontalDistance)
                    + " exceeds the " + MAX_HORIZONTAL_LENGTH + " block safety limit.");
        }
    }

    private static List<PathSample> createPath(ForestSelectionManager.Endpoints endpoints, RoadSettings settings) {
        BlockPos start = endpoints.pos1();
        BlockPos end = endpoints.pos2();
        double dx = end.getX() - start.getX();
        double dz = end.getZ() - start.getZ();
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);
        int sampleCount = Math.max(1, (int) Math.ceil(Math.max(horizontalLength,
                Math.abs(end.getY() - start.getY())) / SAMPLE_SPACING));
        double unitX = horizontalLength < 0.001D ? 1.0D : dx / horizontalLength;
        double unitZ = horizontalLength < 0.001D ? 0.0D : dz / horizontalLength;
        double curveAmplitude = settings.pathMode() == RoadPathMode.NATURAL
                ? Math.min(10.0D, horizontalLength * 0.10D) : 0.0D;
        double phase = ((settings.seed() & 0xFFFFL) / 65535.0D) * Math.PI * 2.0D;
        List<MutablePathPoint> points = new ArrayList<>(sampleCount + 1);
        for (int index = 0; index <= sampleCount; index++) {
            double t = index / (double) sampleCount;
            // A zero-at-both-ends smooth offset keeps a natural route deterministic and bounded.
            double offset = curveAmplitude * Math.sin(Math.PI * t) * Math.sin(2.0D * Math.PI * t + phase);
            points.add(new MutablePathPoint(
                    start.getX() + dx * t - unitZ * offset,
                    start.getZ() + dz * t + unitX * offset));
        }

        List<PathSample> path = new ArrayList<>(points.size());
        double distance = 0.0D;
        for (int index = 0; index < points.size(); index++) {
            MutablePathPoint current = points.get(index);
            MutablePathPoint previous = points.get(Math.max(0, index - 1));
            MutablePathPoint next = points.get(Math.min(points.size() - 1, index + 1));
            double tangentX = next.x - previous.x;
            double tangentZ = next.z - previous.z;
            double length = Math.sqrt(tangentX * tangentX + tangentZ * tangentZ);
            if (length < 0.001D) {
                tangentX = unitX;
                tangentZ = unitZ;
                length = 1.0D;
            }
            if (index > 0) {
                MutablePathPoint before = points.get(index - 1);
                distance += Math.sqrt(square(current.x - before.x) + square(current.z - before.z));
            }
            path.add(new PathSample(current.x, current.z, tangentX / length, tangentZ / length, distance));
        }
        return path;
    }

    private static int[] createHeightProfile(ServerLevel level, ForestSelectionManager.Endpoints endpoints,
                                             List<PathSample> path, RoadSettings settings) {
        int[] rawHeights = new int[path.size()];
        for (int index = 0; index < path.size(); index++) {
            PathSample sample = path.get(index);
            rawHeights[index] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.round(sample.x), (int) Math.round(sample.z)) - 1;
        }
        double[] target = new double[path.size()];
        double totalDistance = Math.max(0.001D, path.get(path.size() - 1).distance);
        for (int index = 0; index < path.size(); index++) {
            double t = path.get(index).distance / totalDistance;
            target[index] = switch (settings.terrainMode()) {
                case FOLLOW_TERRAIN -> rawHeights[index];
                case SMOOTH -> smoothedHeight(rawHeights, index, 8);
                case STRAIGHT_SLOPE -> lerp(endpoints.pos1().getY(), endpoints.pos2().getY(), t);
                case FLAT -> endpoints.pos1().getY();
            };
        }
        if (settings.terrainMode() == RoadTerrainMode.FOLLOW_TERRAIN || settings.terrainMode() == RoadTerrainMode.SMOOTH) {
            applySlopeLimit(target, path, settings.maxSlopeRun());
        }
        int[] result = new int[target.length];
        for (int index = 0; index < target.length; index++) {
            result[index] = (int) Math.round(target[index]);
        }
        return result;
    }

    private static void applySlopeLimit(double[] heights, List<PathSample> path, int runPerRise) {
        for (int index = 1; index < heights.length; index++) {
            double maximumDelta = Math.max(0.02D, (path.get(index).distance - path.get(index - 1).distance) / runPerRise);
            heights[index] = clamp(heights[index], heights[index - 1] - maximumDelta, heights[index - 1] + maximumDelta);
        }
        for (int index = heights.length - 2; index >= 0; index--) {
            double maximumDelta = Math.max(0.02D, (path.get(index + 1).distance - path.get(index).distance) / runPerRise);
            heights[index] = clamp(heights[index], heights[index + 1] - maximumDelta, heights[index + 1] + maximumDelta);
        }
    }

    private static Map<Long, SurfaceColumn> rasterizeRoad(List<PathSample> path, int[] heights, int width) {
        Map<Long, SurfaceColumn> columns = new LinkedHashMap<>();
        double halfWidth = (width - 1) / 2.0D;
        for (int index = 0; index < path.size(); index++) {
            addCrossSection(columns, path.get(index), heights[index], -halfWidth, halfWidth);
        }
        return columns;
    }

    private static Map<Long, SurfaceColumn> rasterizeSidewalk(List<PathSample> path, int[] heights,
                                                                RoadSettings settings,
                                                                Map<Long, SurfaceColumn> roadColumns) {
        Map<Long, SurfaceColumn> columns = new LinkedHashMap<>();
        double halfWidth = (settings.width() - 1) / 2.0D;
        for (int index = 0; index < path.size(); index++) {
            PathSample sample = path.get(index);
            addCrossSection(columns, sample, heights[index], -halfWidth - settings.sidewalkWidth(), -halfWidth - 1.0D);
            addCrossSection(columns, sample, heights[index], halfWidth + 1.0D, halfWidth + settings.sidewalkWidth());
        }
        roadColumns.keySet().forEach(columns::remove);
        return columns;
    }

    private static void addCrossSection(Map<Long, SurfaceColumn> columns, PathSample sample, int y,
                                        double firstOffset, double lastOffset) {
        double perpendicularX = -sample.directionZ;
        double perpendicularZ = sample.directionX;
        for (double offset = firstOffset; offset <= lastOffset + 0.001D; offset += WIDTH_SAMPLE_SPACING) {
            int x = (int) Math.round(sample.x + perpendicularX * offset);
            int z = (int) Math.round(sample.z + perpendicularZ * offset);
            long key = columnKey(x, z);
            SurfaceColumn existing = columns.get(key);
            if (existing == null || Math.abs(existing.pathDistance - sample.distance) > SAMPLE_SPACING * 0.75D) {
                columns.put(key, new SurfaceColumn(new BlockPos(x, y, z), sample.directionX, sample.directionZ, sample.distance));
            }
        }
    }

    private static void addRoadSurface(ServerLevel level, PlannedBlocks planned, BlockPos position, BlockState state,
                                       RoadSettings settings, BlockState foundationState, RoadPart part)
            throws BuildEditException {
        validateWorldPosition(level, position);
        BlockState existing = level.getBlockState(position);
        if (!canPaveOver(level, position, existing)) {
            throw protectedRoute(position);
        }
        planned.put(position, state, part);
        if (settings.cutTerrain()) {
            clearNaturalClearance(level, planned, position, settings.clearanceHeight());
        }
        if (settings.supportFill() && settings.maxFillDepth() > 0) {
            addFoundation(level, planned, position, foundationState, settings.maxFillDepth());
        }
    }

    private static void clearNaturalClearance(ServerLevel level, PlannedBlocks planned, BlockPos road,
                                              int clearanceHeight) throws BuildEditException {
        for (int offset = 1; offset <= clearanceHeight; offset++) {
            BlockPos position = road.above(offset);
            validateWorldPosition(level, position);
            if (planned.blocks.containsKey(position)) {
                continue;
            }
            BlockState existing = level.getBlockState(position);
            if (existing.isAir()) {
                continue;
            }
            if (!isNaturalReplaceable(level, position, existing)) {
                throw protectedRoute(position);
            }
            planned.put(position, Blocks.AIR.defaultBlockState(), RoadPart.CLEAR);
        }
    }

    private static void addFoundation(ServerLevel level, PlannedBlocks planned, BlockPos road, BlockState foundation,
                                      int maximumDepth) throws BuildEditException {
        for (int offset = 1; offset <= maximumDepth; offset++) {
            BlockPos below = road.below(offset);
            validateWorldPosition(level, below);
            if (planned.blocks.containsKey(below)) {
                continue;
            }
            BlockState existing = level.getBlockState(below);
            if (!existing.isAir() && !existing.canBeReplaced()) {
                return;
            }
            planned.put(below, foundation, RoadPart.SUPPORT);
        }
    }

    private static void addStreetlights(ServerLevel level, PlannedBlocks planned, List<PathSample> path, int[] heights,
                                        RoadSettings settings, Map<Long, SurfaceColumn> roadColumns,
                                        Map<Long, SurfaceColumn> sidewalkColumns) throws BuildEditException {
        double nextLampDistance = settings.lampSpacing() * 0.5D;
        double sideOffset = (settings.width() - 1) / 2.0D + (settings.sidewalk() ? settings.sidewalkWidth() : 0) + 2.0D;
        for (int index = 0; index < path.size(); index++) {
            PathSample sample = path.get(index);
            if (sample.distance + 0.001D < nextLampDistance) {
                continue;
            }
            nextLampDistance += settings.lampSpacing();
            int x = (int) Math.round(sample.x - sample.directionZ * sideOffset);
            int z = (int) Math.round(sample.z + sample.directionX * sideOffset);
            long columnKey = columnKey(x, z);
            if (roadColumns.containsKey(columnKey) || sidewalkColumns.containsKey(columnKey)) {
                continue;
            }
            BlockPos base = new BlockPos(x, heights[index] + 1, z);
            for (int height = 0; height < 3; height++) {
                addDecoration(level, planned, base.above(height), Blocks.IRON_BARS.defaultBlockState());
            }
            addDecoration(level, planned, base.above(3), Blocks.LANTERN.defaultBlockState());
        }
    }

    private static void addDecoration(ServerLevel level, PlannedBlocks planned, BlockPos position, BlockState state)
            throws BuildEditException {
        validateWorldPosition(level, position);
        BlockState existing = level.getBlockState(position);
        if (!existing.isAir() && !existing.canBeReplaced() && !isNaturalReplaceable(level, position, existing)) {
            throw protectedRoute(position);
        }
        planned.put(position, state, RoadPart.LAMP);
    }

    private static void validateWorldPosition(ServerLevel level, BlockPos position) throws BuildEditException {
        if (level.isOutsideBuildHeight(position) || !level.getWorldBorder().isWithinBounds(position)) {
            throw new BuildEditException("Road route leaves the world's legal build area.");
        }
    }

    private static BuildEditException protectedRoute(BlockPos position) {
        return new BuildEditException("Road route intersects protected blocks near "
                + position.getX() + ", " + position.getY() + ", " + position.getZ() + ".");
    }

    private static boolean canPaveOver(ServerLevel level, BlockPos position, BlockState state) {
        return state.isAir() || state.canBeReplaced() || isNaturalReplaceable(level, position, state);
    }

    private static boolean isNaturalReplaceable(ServerLevel level, BlockPos position, BlockState state) {
        return level.getBlockEntity(position) == null
                && (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.LEAVES)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK)
                || state.getBlock() instanceof BushBlock
                || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.MYCELIUM) || state.is(Blocks.PODZOL)
                || state.isFaceSturdy(level, position, Direction.UP) && state.is(Blocks.CLAY));
    }

    private static BlockPos minimum(Iterable<BlockPos> positions) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (BlockPos position : positions) {
            minX = Math.min(minX, position.getX());
            minY = Math.min(minY, position.getY());
            minZ = Math.min(minZ, position.getZ());
        }
        return new BlockPos(minX, minY, minZ);
    }

    private static BlockPos maximum(Iterable<BlockPos> positions) {
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos position : positions) {
            maxX = Math.max(maxX, position.getX());
            maxY = Math.max(maxY, position.getY());
            maxZ = Math.max(maxZ, position.getZ());
        }
        return new BlockPos(maxX, maxY, maxZ);
    }

    private static double smoothedHeight(int[] values, int index, int radius) {
        int first = Math.max(0, index - radius);
        int last = Math.min(values.length - 1, index + radius);
        double total = 0.0D;
        double weight = 0.0D;
        for (int cursor = first; cursor <= last; cursor++) {
            double localWeight = radius + 1 - Math.abs(cursor - index);
            total += values[cursor] * localWeight;
            weight += localWeight;
        }
        return total / weight;
    }

    private static double horizontalDistance(BlockPos first, BlockPos second) {
        return Math.sqrt(square(second.getX() - first.getX()) + square(second.getZ() - first.getZ()));
    }

    private static double square(double value) {
        return value * value;
    }

    private static double lerp(double first, double second, double amount) {
        return first + (second - first) * amount;
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private record MutablePathPoint(double x, double z) {
    }

    private record PathSample(double x, double z, double directionX, double directionZ, double distance) {
    }

    private record SurfaceColumn(BlockPos position, double directionX, double directionZ, double pathDistance) {
    }

    private enum RoadPart {
        ROAD,
        SIDEWALK,
        SUPPORT,
        CLEAR,
        LAMP
    }

    private static final class PlannedBlocks {
        private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        private int roadBlocks;
        private int sidewalkBlocks;
        private int supportBlocks;
        private int clearedBlocks;
        private int lampBlocks;

        private void put(BlockPos position, BlockState state, RoadPart part) throws BuildEditException {
            BlockState previous = blocks.put(position.immutable(), state);
            if (previous != null || blocks.size() <= MAX_PLANNED_BLOCKS) {
                if (previous == null) {
                    switch (part) {
                        case ROAD -> roadBlocks++;
                        case SIDEWALK -> sidewalkBlocks++;
                        case SUPPORT -> supportBlocks++;
                        case CLEAR -> clearedBlocks++;
                        case LAMP -> lampBlocks++;
                    }
                }
                return;
            }
            throw new BuildEditException("Road preview exceeds the " + MAX_PLANNED_BLOCKS + " block safety limit.");
        }
    }
}
