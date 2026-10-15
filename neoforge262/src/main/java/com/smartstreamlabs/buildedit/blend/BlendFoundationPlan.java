package com.smartstreamlabs.buildedit.blend;

import com.smartstreamlabs.buildedit.schematic.SchematicData;

/** Combined preview data and concise diagnostics for the simple Blend underside-fill toggle. */
public record BlendFoundationPlan(SchematicData schematic, int verticalShift, int fillBlocks, int occupiedColumns,
                                  int columnsWithGaps, int maxFillDepth, int fluidPositions) {
}
