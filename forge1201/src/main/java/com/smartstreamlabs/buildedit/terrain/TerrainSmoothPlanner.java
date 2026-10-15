package com.smartstreamlabs.buildedit.terrain;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Plans a bounded, surface-only terrain delta without mutating the world during analysis. */
public final class TerrainSmoothPlanner {
    private static final int RADIUS = 4;
    private static final int ITERATIONS = 2;
    private static final int MAX_HEIGHT_CHANGE = 5;
    private static final int MAX_SURFACE_SEARCH = 40;
    private final TerrainClassifier classifier = new TerrainClassifier();

    public TerrainSmoothPlan plan(ServerLevel level, ForestSelection selection) throws BuildEditException {
        if (selection.surfaceArea() > BuildEditConfig.maxForestSurfaceArea()) {
            throw new BuildEditException("Terrain selection surface " + selection.surfaceArea()
                    + " exceeds the configured safe terrain limit " + BuildEditConfig.maxForestSurfaceArea() + ".");
        }
        int width = selection.width();
        int depth = selection.depth();
        Column[] columns = new Column[width * depth];
        Counters counters = new Counters(columns.length);
        for (int localX = 0; localX < width; localX++) {
            for (int localZ = 0; localZ < depth; localZ++) {
                Column column = sampleColumn(level, selection.min().getX() + localX, selection.min().getZ() + localZ);
                columns[index(localX, localZ, depth)] = column;
                counters.record(column);
            }
        }

        int[] rawHeights = new int[columns.length];
        int[] targetHeights = new int[columns.length];
        for (int index = 0; index < columns.length; index++) {
            Column column = columns[index];
            rawHeights[index] = column != null && column.kind == ColumnKind.SMOOTHABLE
                    ? column.surfaceY : Integer.MIN_VALUE;
            targetHeights[index] = rawHeights[index];
        }
        smoothHeights(rawHeights, targetHeights, width, depth);

        Map<BlockPos, BlockState> desired = new HashMap<>();
        int changedColumns = 0;
        int treeLimited = 0;
        for (int localX = 0; localX < width; localX++) {
            for (int localZ = 0; localZ < depth; localZ++) {
                int columnIndex = index(localX, localZ, depth);
                Column column = columns[columnIndex];
                if (column == null || column.kind != ColumnKind.SMOOTHABLE) continue;
                int target = targetHeights[columnIndex];
                if (column.treeAbove && Math.abs(target - column.surfaceY) > 1) {
                    target = column.surfaceY;
                    treeLimited++;
                }
                if (target == column.surfaceY) continue;
                appendColumnDelta(level, column, target, desired);
                changedColumns++;
            }
        }

        BuildEdit.LOGGER.debug("BuildEdit Terrain Smooth: selected={}, smoothable={}, protected={} (blockEntity={}, constructed={}, unknown={}), water={}, invalid={}, treesLimited={}, changedColumns={}, changedBlocks={}",
                counters.selected, counters.smoothable, counters.protectedColumns, counters.blockEntityProtected,
                counters.constructedProtected, counters.unknownProtected, counters.water, counters.invalid,
                treeLimited, changedColumns, desired.size());
        if (desired.isEmpty()) throw new BuildEditException("Terrain is already smooth enough in this selection.");

        int minY = desired.keySet().stream().mapToInt(BlockPos::getY).min().orElse(selection.min().getY());
        int maxY = desired.keySet().stream().mapToInt(BlockPos::getY).max().orElse(minY);
        BlockPos anchor = new BlockPos(selection.min().getX(), minY, selection.min().getZ());
        Dimensions dimensions = new Dimensions(width, maxY - minY + 1, depth);
        List<SchematicBlock> blocks = new ArrayList<>();
        IntCollector airCells = new IntCollector();
        for (Map.Entry<BlockPos, BlockState> entry : desired.entrySet()) {
            BlockPos position = entry.getKey();
            BlockState state = entry.getValue();
            int localX = position.getX() - anchor.getX();
            int localY = position.getY() - anchor.getY();
            int localZ = position.getZ() - anchor.getZ();
            if (state.isAir()) airCells.add(packLinear(localX, localY, localZ, dimensions));
            else blocks.add(new SchematicBlock(localX, localY, localZ, state, null));
        }
        SchematicData schematic = new SchematicData("terrain/smooth", dimensions, blocks, dimensions.volume(), null, airCells.toArray());
        return new TerrainSmoothPlan(schematic, anchor, selection, counters.selected, counters.smoothable,
                changedColumns, desired.size(), counters.protectedColumns, counters.water, counters.invalid, treeLimited);
    }

    private void smoothHeights(int[] raw, int[] target, int width, int depth) {
        int[] working = raw.clone();
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            int[] next = working.clone();
            for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
                int current = working[index(x, z, depth)];
                if (current == Integer.MIN_VALUE) continue;
                double sum = 0.0D;
                double weight = 0.0D;
                int neighborRange = 0;
                for (int offsetX = -RADIUS; offsetX <= RADIUS; offsetX++) for (int offsetZ = -RADIUS; offsetZ <= RADIUS; offsetZ++) {
                    int sampleX = x + offsetX;
                    int sampleZ = z + offsetZ;
                    if (sampleX < 0 || sampleX >= width || sampleZ < 0 || sampleZ >= depth) continue;
                    int sample = working[index(sampleX, sampleZ, depth)];
                    if (sample == Integer.MIN_VALUE) continue;
                    double sampleWeight = 1.0D / (1.0D + offsetX * offsetX + offsetZ * offsetZ);
                    sum += sample * sampleWeight;
                    weight += sampleWeight;
                    if (offsetX != 0 || offsetZ != 0) neighborRange = Math.max(neighborRange, Math.abs(sample - current));
                }
                if (weight == 0.0D) continue;
                int edgeDistance = Math.min(Math.min(x, z), Math.min(width - 1 - x, depth - 1 - z));
                double edgeFalloff = Math.min(1.0D, (edgeDistance + 1.0D) / (RADIUS + 1.0D));
                double cliffPreservation = neighborRange >= 10 ? 0.45D : 0.85D;
                int adjustment = (int) Math.round(((sum / weight) - current) * cliffPreservation * edgeFalloff);
                next[index(x, z, depth)] = current + clamp(adjustment, -MAX_HEIGHT_CHANGE, MAX_HEIGHT_CHANGE);
            }
            working = next;
        }
        System.arraycopy(working, 0, target, 0, target.length);
    }

    private Column sampleColumn(ServerLevel level, int x, int z) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int minimum = Math.max(level.getMinBuildHeight(), top - MAX_SURFACE_SEARCH);
        boolean treeAbove = false;
        boolean constructedRun = false;
        boolean airBelowConstruction = false;
        TerrainClassifier.Kind firstProtection = null;
        ProtectionReason structureReason = null;
        for (int y = top; y >= minimum; y--) {
            BlockPos position = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(position);
            TerrainClassifier.Kind kind = classifier.classify(level, position, state);
            if (kind == TerrainClassifier.Kind.VEGETATION) {
                if (constructedRun) airBelowConstruction = true;
                continue;
            }
            if (kind == TerrainClassifier.Kind.TREE) { treeAbove = true; continue; }
            if (kind == TerrainClassifier.Kind.WATER) return new Column(x, z, y, state, state, ColumnKind.WATER, false, null);
            if (kind == TerrainClassifier.Kind.STRUCTURE) {
                constructedRun = true;
                firstProtection = firstProtection == null ? kind : firstProtection;
                if (structureReason == null) {
                    structureReason = level.getBlockEntity(position) != null
                            ? ProtectionReason.BLOCK_ENTITY : ProtectionReason.CONSTRUCTED;
                }
                continue;
            }
            if (kind == TerrainClassifier.Kind.NATURAL) {
                if (constructedRun && !airBelowConstruction) {
                    return new Column(x, z, y, state, fillerState(level, position, state), ColumnKind.PROTECTED,
                            treeAbove, structureReason);
                }
                return new Column(x, z, y, state, fillerState(level, position, state), ColumnKind.SMOOTHABLE, treeAbove, null);
            }
            if (constructedRun) airBelowConstruction = true;
            else if (firstProtection == null) firstProtection = kind;
        }
        return new Column(x, z, top, Blocks.AIR.defaultBlockState(), Blocks.AIR.defaultBlockState(),
                firstProtection == null ? ColumnKind.INVALID : ColumnKind.PROTECTED, treeAbove,
                firstProtection == TerrainClassifier.Kind.UNKNOWN ? ProtectionReason.UNKNOWN : ProtectionReason.CONSTRUCTED);
    }

    private void appendColumnDelta(ServerLevel level, Column column, int targetY, Map<BlockPos, BlockState> desired) {
        if (targetY > column.surfaceY) {
            for (int y = column.surfaceY + 1; y <= targetY; y++) {
                BlockPos position = new BlockPos(column.x, y, column.z);
                putIfChanged(level, desired, position, y == targetY ? column.surfaceState : column.fillerState);
            }
            return;
        }
        for (int y = targetY + 1; y <= column.surfaceY; y++) {
            putIfChanged(level, desired, new BlockPos(column.x, y, column.z), Blocks.AIR.defaultBlockState());
        }
        BlockPos newSurface = new BlockPos(column.x, targetY, column.z);
        BlockState existing = level.getBlockState(newSurface);
        if (!classifier.isNatural(level, newSurface, existing)) putIfChanged(level, desired, newSurface, column.fillerState);
    }

    private static void putIfChanged(ServerLevel level, Map<BlockPos, BlockState> desired, BlockPos position, BlockState target) {
        if (!level.getBlockState(position).equals(target)) desired.put(position, target);
    }
    private BlockState fillerState(ServerLevel level, BlockPos surface, BlockState fallback) {
        for (int depth = 1; depth <= 4; depth++) {
            BlockPos below = surface.below(depth);
            BlockState candidate = level.getBlockState(below);
            if (classifier.isNatural(level, below, candidate)) return candidate;
        }
        return fallback;
    }
    private static int index(int x, int z, int depth) { return x * depth + z; }
    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private static int packLinear(int x, int y, int z, Dimensions dimensions) { return x + dimensions.x() * (z + dimensions.z() * y); }

    private enum ColumnKind { SMOOTHABLE, PROTECTED, WATER, INVALID }
    private enum ProtectionReason { BLOCK_ENTITY, CONSTRUCTED, UNKNOWN }
    private record Column(int x, int z, int surfaceY, BlockState surfaceState, BlockState fillerState,
                          ColumnKind kind, boolean treeAbove, ProtectionReason protectionReason) { }
    private static final class Counters {
        private final int selected;
        private int smoothable, protectedColumns, water, invalid, blockEntityProtected, constructedProtected, unknownProtected;
        private Counters(int selected) { this.selected = selected; }
        private void record(Column column) {
            if (column == null) { invalid++; return; }
            switch (column.kind) {
                case SMOOTHABLE -> smoothable++;
                case WATER -> water++;
                case INVALID -> invalid++;
                case PROTECTED -> { protectedColumns++; if (column.protectionReason == ProtectionReason.BLOCK_ENTITY) blockEntityProtected++; else if (column.protectionReason == ProtectionReason.UNKNOWN) unknownProtected++; else constructedProtected++; }
            }
        }
    }
    private static final class IntCollector {
        private int[] values = new int[64]; private int size;
        private void add(int value) { if (size == values.length) { int[] grown = new int[values.length * 2]; System.arraycopy(values, 0, grown, 0, values.length); values = grown; } values[size++] = value; }
        private int[] toArray() { int[] result = new int[size]; System.arraycopy(values, 0, result, 0, size); return result; }
    }
}
