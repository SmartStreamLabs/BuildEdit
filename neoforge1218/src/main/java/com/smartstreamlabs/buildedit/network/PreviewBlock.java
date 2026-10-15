package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public record PreviewBlock(int x, int y, int z, BlockState state) {
    public static PreviewBlock read(RegistryFriendlyByteBuf buffer) {
        return new PreviewBlock(
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                Block.stateById(buffer.readVarInt())
        );
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(x);
        buffer.writeVarInt(y);
        buffer.writeVarInt(z);
        buffer.writeVarInt(Block.getId(state));
    }
}
