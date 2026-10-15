package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public record PreviewBlock(int x, int y, int z, BlockState state) {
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
                Block.stateById(buffer.readVarInt())
        );
    }

    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(x);
        buffer.writeVarInt(y);
        buffer.writeVarInt(z);
        buffer.writeVarInt(Block.getId(state));
    }
}
