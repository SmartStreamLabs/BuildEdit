package com.smartstreamlabs.buildedit.undo;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.state.BlockState;

public record SavedBlock(BlockPos pos, BlockState state, FluidState fluidState,
                         CompoundTag blockEntityTag, boolean wasAir, BlockState placedState) {
    public SavedBlock {
        blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
    }
}

