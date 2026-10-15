package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.transform.BuildTransform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume,
                            SchematicDebugInfo debugInfo) {
    public SchematicData(String name, Dimensions size, List<SchematicBlock> blocks, long volume) {
        this(name, size, blocks, volume, SchematicDebugInfo.EMPTY);
    }

    public SchematicData {
        blocks = List.copyOf(blocks);
        debugInfo = debugInfo == null ? SchematicDebugInfo.EMPTY : debugInfo;
    }

    public List<PlacementBlock> transformedBlocks(BuildTransform transform, boolean ignoreAir) {
        List<PlacementBlock> transformed = new ArrayList<>(blocks.size());
        for (SchematicBlock block : blocks) {
            if (ignoreAir && block.state().isAir()) {
                continue;
            }
            transformed.add(transform.transform(block, size));
        }
        transformed.sort(Comparator.comparingInt(PlacementBlock::y)
                .thenComparingInt(PlacementBlock::x)
                .thenComparingInt(PlacementBlock::z));
        return transformed;
    }

    public Dimensions transformedSize(BuildTransform transform) {
        return transform.transformSize(size);
    }
}

