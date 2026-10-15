package com.smartstreamlabs.buildedit.schematic;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.nbt.CompoundTag;

public record PlacementBlock(int x, int y, int z, BlockState state, CompoundTag blockEntityTag) {
    public PlacementBlock {
        blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }
}

