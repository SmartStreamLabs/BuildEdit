package com.smartstreamlabs.buildedit.nature;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

/** Immutable result of a read-only Nature analysis and planning pass. */
public record NaturePlan(
        SchematicData schematic,
        BlockPos origin,
        int analyzed,
        int surfaceCandidates,
        int protectedBlocks,
        int vegetationChanges,
        int mossChanges,
        int soilChanges,
        int bushChanges,
        int vineChanges,
        int treeCount,
        int treeChanges,
        int damageChanges,
        int rubbleChanges,
        NatureDebugInfo debug
) {
    public int changed() {
        return schematic.blocks().size() + schematic.carveAirCells().length;
    }
}
