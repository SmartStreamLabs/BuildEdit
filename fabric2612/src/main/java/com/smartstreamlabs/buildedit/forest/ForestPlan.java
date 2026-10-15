package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

public record ForestPlan(SchematicData schematic, Identifier biomeId, long seed, ForestSelection selection,
                         BlockPos origin, int treeCount, int plantCount, int usableTreeFeatures, int usablePlantFeatures) {
}
