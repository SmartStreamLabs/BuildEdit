package com.smartstreamlabs.buildedit.schematic;

public record SchematicDebugInfo(
        boolean minecraftStructureNbt,
        Dimensions nbtSize,
        int paletteCount,
        int rawBlockCount,
        int nonAirBlockCount,
        int duplicateBlockCount,
        int skippedInvalidBlocks
) {
    public static final SchematicDebugInfo EMPTY = new SchematicDebugInfo(
            false,
            new Dimensions(0, 0, 0),
            0,
            0,
            0,
            0,
            0
    );
}

