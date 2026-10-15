package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public record PreviewBlock(int x, int y, int z, BlockState state, CompoundTag blockEntityTag) {
    public PreviewBlock {
        blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
    }

    public PreviewBlock(int x, int y, int z, BlockState state) {
        this(x, y, z, state, null);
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

    public static PreviewBlock read(FriendlyByteBuf buffer) {
        return new PreviewBlock(
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                Block.stateById(buffer.readVarInt()),
                buffer.readNbt()
        );
    }

    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(x);
        buffer.writeVarInt(y);
        buffer.writeVarInt(z);
        buffer.writeVarInt(Block.getId(state));
        buffer.writeNbt(blockEntityTag);
    }
}
