package com.smartstreamlabs.buildedit.river;

import net.minecraft.core.BlockPos;

/** A protected piece of infrastructure encountered by a river route. */
public record RiverCrossing(Type type, BlockPos position, int riverWidth) {
    public enum Type { ROAD, RAIL, STRUCTURE }
}
