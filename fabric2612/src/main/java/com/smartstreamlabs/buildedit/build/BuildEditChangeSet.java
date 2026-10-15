package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;

import java.util.List;

/**
 * Immutable server-side change input for every preview-confirmed BuildEdit operation.
 * Rendering consumes the preview separately; this data is only for world mutation.
 */
public record BuildEditChangeSet(String operationName, List<PlacementBlock> blocks,
                                 SchematicExternalData externalData) {
    public BuildEditChangeSet(String operationName, List<PlacementBlock> blocks) {
        this(operationName, blocks, SchematicExternalData.EMPTY);
    }

    public BuildEditChangeSet {
        blocks = List.copyOf(blocks);
        externalData = externalData == null ? SchematicExternalData.EMPTY : externalData;
    }
}
