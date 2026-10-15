package com.smartstreamlabs.buildedit.forest;

import net.minecraft.core.BlockPos;

/** A closed BuildEdit selection used by procedural operations. */
public record ForestSelection(BlockPos min, BlockPos max) {
    public ForestSelection {
        BlockPos lower = new BlockPos(Math.min(min.getX(), max.getX()), Math.min(min.getY(), max.getY()), Math.min(min.getZ(), max.getZ()));
        BlockPos upper = new BlockPos(Math.max(min.getX(), max.getX()), Math.max(min.getY(), max.getY()), Math.max(min.getZ(), max.getZ()));
        min = lower;
        max = upper;
    }

    public int width() {
        return max.getX() - min.getX() + 1;
    }

    public int height() {
        return max.getY() - min.getY() + 1;
    }

    public int depth() {
        return max.getZ() - min.getZ() + 1;
    }

    public long surfaceArea() {
        return (long) width() * depth();
    }

    public long volume() {
        return surfaceArea() * height();
    }

    public boolean contains(BlockPos position) {
        return position.getX() >= min.getX() && position.getX() <= max.getX()
                && position.getY() >= min.getY() && position.getY() <= max.getY()
                && position.getZ() >= min.getZ() && position.getZ() <= max.getZ();
    }

    /** Forest operations use the selection as a horizontal terrain footprint. */
    public boolean containsColumn(BlockPos position) {
        return position.getX() >= min.getX() && position.getX() <= max.getX()
                && position.getZ() >= min.getZ() && position.getZ() <= max.getZ();
    }
}
