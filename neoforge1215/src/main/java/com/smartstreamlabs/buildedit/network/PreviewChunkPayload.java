package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record PreviewChunkPayload(UUID previewId, List<PreviewBlock> blocks) implements CustomPacketPayload {
    public static final Type<PreviewChunkPayload> TYPE = new Type<>(BuildEdit.id("preview_chunk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PreviewChunkPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PreviewChunkPayload decode(RegistryFriendlyByteBuf buffer) {
            UUID previewId = buffer.readUUID();
            int count = buffer.readVarInt();
            List<PreviewBlock> blocks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                blocks.add(PreviewBlock.read(buffer));
            }
            return new PreviewChunkPayload(previewId, blocks);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, PreviewChunkPayload payload) {
            buffer.writeUUID(payload.previewId);
            buffer.writeVarInt(payload.blocks.size());
            for (PreviewBlock block : payload.blocks) {
                block.write(buffer);
            }
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
