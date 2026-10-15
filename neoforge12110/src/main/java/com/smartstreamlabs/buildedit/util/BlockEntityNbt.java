package com.smartstreamlabs.buildedit.util;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class BlockEntityNbt {
    private BlockEntityNbt() {
    }

    public static CompoundTag save(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return null;
        }
        return blockEntity.saveWithFullMetadata(level.registryAccess());
    }

    public static void apply(ServerLevel level, BlockPos pos, CompoundTag tag) {
        if (tag == null) {
            return;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return;
        }

        CompoundTag copy = tag.copy();
        copy.putInt("x", pos.getX());
        copy.putInt("y", pos.getY());
        copy.putInt("z", pos.getZ());
        BlockEntity loaded = BlockEntity.loadStatic(pos, blockEntity.getBlockState(), copy, level.registryAccess());
        if (loaded == null) {
            return;
        }
        level.setBlockEntity(loaded);
        loaded.setChanged();
        level.sendBlockUpdated(pos, loaded.getBlockState(), loaded.getBlockState(), Block.UPDATE_ALL);
    }
}
