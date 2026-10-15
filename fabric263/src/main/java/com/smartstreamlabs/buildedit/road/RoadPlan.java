package com.smartstreamlabs.buildedit.road;

import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

/** A completed in-memory road change set, ready for BuildEdit's normal preview transaction. */
public record RoadPlan(
        SchematicData schematic,
        BlockPos origin,
        ForestSelectionManager.Endpoints endpoints,
        RoadSettings settings,
        int pathSamples,
        int roadBlocks,
        int sidewalkBlocks,
        int supportBlocks,
        int clearedBlocks,
        int lampBlocks
) {
    public boolean containsAirChanges() {
        return clearedBlocks > 0;
    }
}
