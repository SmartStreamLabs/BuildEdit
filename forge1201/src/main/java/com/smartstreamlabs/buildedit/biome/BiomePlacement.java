package com.smartstreamlabs.buildedit.biome;

import com.smartstreamlabs.buildedit.schematic.Dimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Immutable server-side metadata kept beside one existing BuildEdit placement job. */
public record BiomePlacement(
        ResourceKey<Level> dimension,
        ResourceLocation targetBiome,
        BlockPos anchor,
        Dimensions transformedSize,
        long seed
) {
}
