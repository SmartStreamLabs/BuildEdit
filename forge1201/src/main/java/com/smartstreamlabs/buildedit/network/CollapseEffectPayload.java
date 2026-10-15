package com.smartstreamlabs.buildedit.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Bounded visual-only collapse event. World mutation remains server authoritative. */
public record CollapseEffectPayload(UUID jobId, BlockPos origin, float impulseX, float impulseZ,
                                    float strength, int dustColor, List<VisualBlock> blocks) {
    public static final int MAX_BLOCKS = 48;

    public CollapseEffectPayload {
        blocks = List.copyOf(blocks.subList(0, Math.min(MAX_BLOCKS, blocks.size())));
        strength = Math.max(0.1F, Math.min(12.0F, strength));
    }

    public static CollapseEffectPayload decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        BlockPos origin = buffer.readBlockPos();
        float x = buffer.readFloat();
        float z = buffer.readFloat();
        float strength = buffer.readFloat();
        int color = buffer.readInt();
        int count = Math.min(MAX_BLOCKS, buffer.readVarInt());
        List<VisualBlock> blocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            blocks.add(new VisualBlock(buffer.readByte(), buffer.readByte(), buffer.readByte(), buffer.readVarInt()));
        }
        return new CollapseEffectPayload(id, origin, x, z, strength, color, blocks);
    }

    public static void encode(CollapseEffectPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.jobId);
        buffer.writeBlockPos(payload.origin);
        buffer.writeFloat(payload.impulseX);
        buffer.writeFloat(payload.impulseZ);
        buffer.writeFloat(payload.strength);
        buffer.writeInt(payload.dustColor);
        buffer.writeVarInt(payload.blocks.size());
        for (VisualBlock block : payload.blocks) {
            buffer.writeByte(block.x);
            buffer.writeByte(block.y);
            buffer.writeByte(block.z);
            buffer.writeVarInt(block.stateId);
        }
    }

    public record VisualBlock(int x, int y, int z, int stateId) {}
}
