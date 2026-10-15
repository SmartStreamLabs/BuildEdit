package com.smartstreamlabs.buildedit.biome;

import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Compact biome-palette snapshot for one chunk. Each entry stores local quart x/y/z and an
 * index into the per-chunk source-biome palette; this avoids saving one biome id per block.
 */
public record BiomeQuartUndo(int chunkX, int chunkZ, List<ResourceLocation> palette, int[] entries) {
    public BiomeQuartUndo {
        palette = List.copyOf(palette);
        entries = entries.clone();
    }

    public int entryCount() {
        return entries.length;
    }
}
