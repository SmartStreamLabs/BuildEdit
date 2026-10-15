package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.transform.BuildTransform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume,
                            SchematicDebugInfo debugInfo, int[] carveAirCells,
                            SchematicExternalData externalData) {
    public SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume) {
        this(name, size, blocks, volume, SchematicDebugInfo.EMPTY, new int[0], SchematicExternalData.EMPTY);
    }

    public SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume,
                         SchematicDebugInfo debugInfo) {
        this(name, size, blocks, volume, debugInfo, new int[0], SchematicExternalData.EMPTY);
    }

    public SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume,
                         SchematicDebugInfo debugInfo, int[] carveAirCells) {
        this(name, size, blocks, volume, debugInfo, carveAirCells, SchematicExternalData.EMPTY);
    }

    public SchematicData {
        blocks = List.copyOf(blocks);
        debugInfo = debugInfo == null ? SchematicDebugInfo.EMPTY : debugInfo;
        carveAirCells = carveAirCells == null ? new int[0] : carveAirCells.clone();
        externalData = externalData == null ? SchematicExternalData.EMPTY : externalData;
    }

    public List<PlacementBlock> transformedBlocks(BuildTransform transform, boolean carveTerrain) {
        List<PlacementBlock> transformed = new ArrayList<>(blocks.size() + (carveTerrain ? carveAirCells.length : 0));
        for (SchematicBlock block : blocks) {
            if (block.state().isAir()) {
                continue;
            }
            transformed.add(transform.transform(block, size));
        }
        if (carveTerrain) {
            for (int packed : carveAirCells) {
                int x = packed % size.getX();
                int remaining = packed / size.getX();
                int z = remaining % size.getZ();
                int y = remaining / size.getZ();
                transformed.add(transform.transformAir(x, y, z, size));
            }
        }
        // Preserve the visible bottom-to-top construction order while keeping adjacent work in
        // the same chunk together. This reduces unnecessary cross-chunk hopping in the scheduler.
        transformed.sort(Comparator.comparingInt(PlacementBlock::y)
                .thenComparingInt(block -> block.x() >> 4)
                .thenComparingInt(block -> block.z() >> 4)
                .thenComparingInt(PlacementBlock::x)
                .thenComparingInt(PlacementBlock::z));
        return transformed;
    }

    public Dimensions transformedSize(BuildTransform transform) {
        return transform.transformSize(size);
    }
}

