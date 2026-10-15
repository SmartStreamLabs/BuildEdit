package com.smartstreamlabs.buildedit.terrain;

import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

/** Immutable output of a safe surface-smoothing analysis. */
public record TerrainSmoothPlan(SchematicData schematic, BlockPos anchor, ForestSelection selection,
                                int selectedColumns, int smoothableColumns, int changedColumns,
                                int changedBlocks, int protectedColumns, int waterColumns,
                                int invalidColumns, int treeLimitedColumns) {
}
