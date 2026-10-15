package com.smartstreamlabs.buildedit.nature;

import net.minecraft.core.BlockPos;

import java.util.Set;

/** Primary Nature domain: exposed cells that belong to the selected constructed mass. */
final class StructureMask {
    private final Set<BlockPos> topSurfaces;
    private final Set<BlockPos> allSurfaces;

    StructureMask(Set<BlockPos> topSurfaces, Set<BlockPos> allSurfaces) {
        this.topSurfaces = Set.copyOf(topSurfaces);
        this.allSurfaces = Set.copyOf(allSurfaces);
    }

    boolean isTopSurface(BlockPos position) { return topSurfaces.contains(position); }
    boolean contains(BlockPos position) { return allSurfaces.contains(position); }
    boolean isEmpty() { return topSurfaces.isEmpty(); }
    int topCount() { return topSurfaces.size(); }
}
