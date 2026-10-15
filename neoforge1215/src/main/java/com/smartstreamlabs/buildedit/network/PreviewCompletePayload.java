package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record PreviewCompletePayload(UUID previewId) implements CustomPacketPayload {
    public static final Type<PreviewCompletePayload> TYPE = new Type<>(BuildEdit.id("preview_complete"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PreviewCompletePayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PreviewCompletePayload decode(RegistryFriendlyByteBuf buffer) {
            return new PreviewCompletePayload(buffer.readUUID());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, PreviewCompletePayload payload) {
            buffer.writeUUID(payload.previewId);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
