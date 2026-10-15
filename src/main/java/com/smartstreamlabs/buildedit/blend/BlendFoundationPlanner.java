package com.smartstreamlabs.buildedit.blend;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;
import com.smartstreamlabs.buildedit.terrain.TerrainClassifier;
import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Predictable per-column underside fill for a schematic preview. This intentionally has no
 * terrain smoothing, support inference, distance field, or bounding-box fill behaviour.
 */
public final class BlendFoundationPlanner {
    private static final int MAX_SCAN_DEPTH = 512;
    private static final BlockState FALLBACK_FILL = Blocks.STONE.defaultBlockState();

    private final TerrainClassifier terrain = new TerrainClassifier();

    public BlendFoundationPlan plan(ServerLevel level, SchematicData source, BlockPos logicalAnchor,
                                    BuildTransform transform) {
        Map<Long, Integer> lowestByColumn = new HashMap<>();
        for (PlacementBlock block : source.transformedBlocks(transform, false)) {
            if (block.state().isAir() || block.state().is(Blocks.STRUCTURE_VOID)) continue;
            long column = StructureColumn.key(block.x(), block.z());
            lowestByColumn.merge(column, block.y(), Math::min);
        }

        Map<BlockPos, BlockState> fillByWorldPosition = new HashMap<>();
        int fluidPositions = 0;
        int columnsWithGaps = 0;
        int maxFillDepth = 0;
        for (Map.Entry<Long, Integer> entry : lowestByColumn.entrySet()) {
            int localX = StructureColumn.x(entry.getKey());
            int localZ = StructureColumn.z(entry.getKey());
            int undersideY = logicalAnchor.getY() + entry.getValue() - 1;
            if (!level.hasChunk((logicalAnchor.getX() + localX) >> 4, (logicalAnchor.getZ() + localZ) >> 4)) {
                continue;
            }
            ColumnFill fill = scanColumn(level, logicalAnchor.getX() + localX, undersideY,
                    logicalAnchor.getZ() + localZ);
            if (fill == null) continue;
            columnsWithGaps++;
            maxFillDepth = Math.max(maxFillDepth, fill.positions().size());
            fluidPositions += fill.fluidPositions();
            for (BlockPos position : fill.positions()) {
                fillByWorldPosition.put(position, fill.material());
            }
        }

        SchematicData combined = combine(source, logicalAnchor, transform, fillByWorldPosition);
        BuildEdit.LOGGER.info("BuildEdit Placement: Blend=ON, schematicBlocks={}, occupiedFootprintColumns={}, "
                        + "columnsWithGaps={}, fillBlocks={}, maxFillDepth={}, fluidPositionsReplaced={}, "
                        + "totalOperationBlocks={}, boundingBoxFillUsed=NO",
                source.blocks().size(), lowestByColumn.size(), columnsWithGaps, fillByWorldPosition.size(),
                maxFillDepth, fluidPositions, combined.blocks().size());
        int verticalShift = Math.max(0, combined.size().y() - source.size().y());
        return new BlendFoundationPlan(combined, verticalShift, fillByWorldPosition.size(), lowestByColumn.size(),
                columnsWithGaps, maxFillDepth, fluidPositions);
    }

    private ColumnFill scanColumn(ServerLevel level, int worldX, int undersideY, int worldZ) {
        List<BlockPos> gap = new ArrayList<>();
        int fluidPositions = 0;
        int minY = Math.max(level.getMinBuildHeight(), undersideY - MAX_SCAN_DEPTH);
        for (int y = undersideY; y >= minY; y--) {
            BlockPos position = new BlockPos(worldX, y, worldZ);
            BlockState state = level.getBlockState(position);
            if (isFillableGap(state)) {
                gap.add(position);
                if (!state.getFluidState().isEmpty()) fluidPositions++;
                continue;
            }
            if (!state.isSolidRender(level, position)) {
                // A non-replaceable, non-solid block belongs to another build or mechanism.
                return null;
            }
            if (gap.isEmpty()) return null;
            return new ColumnFill(gap, fillMaterial(level, position, state), fluidPositions);
        }
        return null;
    }

    private boolean isFillableGap(BlockState state) {
        return state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced();
    }

    private BlockState fillMaterial(ServerLevel level, BlockPos groundPosition, BlockState ground) {
        for (int depth = 1; depth <= 4; depth++) {
            BlockPos below = groundPosition.below(depth);
            BlockState candidate = level.getBlockState(below);
            if (!candidate.isAir() && candidate.getFluidState().isEmpty()
                    && candidate.isSolidRender(level, below) && terrain.isNatural(level, below, candidate)) {
                return candidate;
            }
        }
        if (terrain.isNatural(level, groundPosition, ground)) {
            return ground;
        }
        return FALLBACK_FILL;
    }

    private SchematicData combine(SchematicData source, BlockPos logicalAnchor, BuildTransform transform,
                                  Map<BlockPos, BlockState> fillByWorldPosition) {
        if (fillByWorldPosition.isEmpty()) return source;

        int minLocalY = 0;
        for (BlockPos position : fillByWorldPosition.keySet()) {
            minLocalY = Math.min(minLocalY, position.getY() - logicalAnchor.getY());
        }
        int verticalShift = -minLocalY;
        Dimensions originalSize = source.size();
        List<SchematicBlock> combined = new ArrayList<>(source.blocks().size() + fillByWorldPosition.size());
        for (SchematicBlock block : source.blocks()) {
            combined.add(new SchematicBlock(block.x(), block.y() + verticalShift, block.z(),
                    block.state(), block.blockEntityTag()));
        }
        for (Map.Entry<BlockPos, BlockState> entry : fillByWorldPosition.entrySet()) {
            BlockPos worldPosition = entry.getKey();
            SourceColumn sourceColumn = inverseColumn(worldPosition.getX() - logicalAnchor.getX(),
                    worldPosition.getZ() - logicalAnchor.getZ(), originalSize, transform);
            combined.add(new SchematicBlock(sourceColumn.x(), worldPosition.getY() - logicalAnchor.getY() + verticalShift,
                    sourceColumn.z(), entry.getValue(), null));
        }

        Dimensions size = new Dimensions(originalSize.x(), originalSize.y() + verticalShift, originalSize.z());
        return new SchematicData(source.name(), size, combined, size.volume(), source.debugInfo(),
                shiftAirCells(source, size, verticalShift), shiftExternalData(source, verticalShift));
    }

    private static SchematicExternalData shiftExternalData(SchematicData source, int verticalShift) {
        if (!source.externalData().hasRefinedStorageData() || verticalShift == 0) {
            return source.externalData();
        }
        List<SchematicExternalData.RefinedStorageDisk> shifted = new ArrayList<>();
        for (SchematicExternalData.RefinedStorageDisk disk : source.externalData().refinedStorageDisks()) {
            shifted.add(disk.withPosition(disk.x(), disk.y() + verticalShift, disk.z()));
        }
        return new SchematicExternalData(source.externalData().externalDataVersion(), shifted);
    }

    private static int[] shiftAirCells(SchematicData source, Dimensions shiftedSize, int verticalShift) {
        int[] original = source.carveAirCells();
        if (original.length == 0) return original;
        int[] shifted = new int[original.length];
        Dimensions originalSize = source.size();
        for (int index = 0; index < original.length; index++) {
            int packed = original[index];
            int x = packed % originalSize.x();
            int remainder = packed / originalSize.x();
            int z = remainder % originalSize.z();
            int y = remainder / originalSize.z();
            shifted[index] = x + shiftedSize.x() * (z + shiftedSize.z() * (y + verticalShift));
        }
        return shifted;
    }

    private static SourceColumn inverseColumn(int transformedX, int transformedZ, Dimensions size,
                                               BuildTransform transform) {
        int x;
        int z;
        switch (transform.rotation()) {
            case 90 -> {
                x = transformedZ;
                z = size.z() - 1 - transformedX;
            }
            case 180 -> {
                x = size.x() - 1 - transformedX;
                z = size.z() - 1 - transformedZ;
            }
            case 270 -> {
                x = size.x() - 1 - transformedZ;
                z = transformedX;
            }
            default -> {
                x = transformedX;
                z = transformedZ;
            }
        }
        if (transform.mirrorX()) x = size.x() - 1 - x;
        if (transform.mirrorZ()) z = size.z() - 1 - z;
        return new SourceColumn(x, z);
    }

    private record ColumnFill(List<BlockPos> positions, BlockState material, int fluidPositions) { }
    private record SourceColumn(int x, int z) { }

    private static final class StructureColumn {
        private static long key(int x, int z) {
            return ((long) x << 32) ^ (z & 0xffffffffL);
        }

        private static int x(long key) {
            return (int) (key >> 32);
        }

        private static int z(long key) {
            return (int) key;
        }
    }
}
