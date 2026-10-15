package com.smartstreamlabs.buildedit.path;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

/** Immutable planned natural path and useful generation statistics. */
public record PathPlan(SchematicData schematic, BlockPos anchor, long seed, int samples,
                       int examinedColumns, int changedBlocks, int avoidedObstacles,
                       int skippedWaterSegments) {
}
