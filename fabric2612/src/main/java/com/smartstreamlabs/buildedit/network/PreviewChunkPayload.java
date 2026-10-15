package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record PreviewChunkPayload(UUID previewId, List<PreviewBlock> blocks) {
    public static PreviewChunkPayload decode(FriendlyByteBuf buffer) {
        UUID previewId = buffer.readUUID();
        int count = buffer.readVarInt();
        List<PreviewBlock> blocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            blocks.add(PreviewBlock.read(buffer));
        }
        return new PreviewChunkPayload(previewId, blocks);
    }

    public static void encode(PreviewChunkPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.previewId);
        buffer.writeVarInt(payload.blocks.size());
        for (PreviewBlock block : payload.blocks) {
            block.write(buffer);
        }
    }
}
