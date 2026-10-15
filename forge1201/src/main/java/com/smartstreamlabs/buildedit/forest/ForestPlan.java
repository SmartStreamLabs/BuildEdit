package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public record ForestPlan(SchematicData schematic, ResourceLocation biomeId, long seed, ForestSelection selection,
                         BlockPos origin, int treeCount, int plantCount, int usableTreeFeatures, int usablePlantFeatures) {
}
