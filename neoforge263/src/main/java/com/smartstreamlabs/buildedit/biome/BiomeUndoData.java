package com.smartstreamlabs.buildedit.biome;

import java.util.List;

/** The biome half of a normal BuildEdit undo record. */
public record BiomeUndoData(List<BiomeQuartUndo> chunks) {
    public static final BiomeUndoData EMPTY = new BiomeUndoData(List.of());

    public BiomeUndoData {
        chunks = List.copyOf(chunks);
    }

    public boolean isEmpty() {
        return chunks.isEmpty();
    }

    public int quartCount() {
        return chunks.stream().mapToInt(BiomeQuartUndo::entryCount).sum();
    }
}
