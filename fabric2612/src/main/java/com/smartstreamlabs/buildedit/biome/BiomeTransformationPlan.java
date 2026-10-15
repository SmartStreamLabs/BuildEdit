package com.smartstreamlabs.buildedit.biome;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/** Read-only result sent into the existing BuildEdit preview pipeline. */
public record BiomeTransformationPlan(
        Identifier targetBiome,
        long seed,
        SchematicData schematic,
        BlockPos origin,
        int surfaceColumns,
        int protectedColumns,
        int blockChanges,
        int vegetationPlacements,
        int treesPlanned,
        int estimatedQuartChanges,
        int affectedChunks
) {
}
