package com.smartstreamlabs.buildedit.undo;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.UUID;

public record UndoRecord(
        UUID buildId,
        String schematicName,
        ResourceKey<Level> dimension,
        long createdAtMillis,
        List<SavedBlock> blocks
) {
    public UndoRecord {
        blocks = List.copyOf(blocks);
    }
}

