package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record PreviewCompletePayload(UUID previewId) {
    public static PreviewCompletePayload decode(FriendlyByteBuf buffer) {
        return new PreviewCompletePayload(buffer.readUUID());
    }

    public static void encode(PreviewCompletePayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.previewId);
    }
}
