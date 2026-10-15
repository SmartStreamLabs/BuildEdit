package com.smartstreamlabs.buildedit.undo;

import com.smartstreamlabs.buildedit.biome.BiomeUndoData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.UUID;

public record UndoRecord(
        UUID buildId,
        String schematicName,
        ResourceKey<Level> dimension,
        long createdAtMillis,
        List<SavedBlock> blocks,
        BiomeUndoData biomeData
) {
    public UndoRecord {
        blocks = List.copyOf(blocks);
        biomeData = biomeData == null ? BiomeUndoData.EMPTY : biomeData;
    }

    public UndoRecord(UUID buildId, String schematicName, ResourceKey<Level> dimension, long createdAtMillis,
                      List<SavedBlock> blocks) {
        this(buildId, schematicName, dimension, createdAtMillis, blocks, BiomeUndoData.EMPTY);
    }
}

