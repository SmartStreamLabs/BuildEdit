package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Cancels an interrupted client-side upload without waiting for the server timeout. */
public record UploadCancelPayload(UUID id) {
    public static UploadCancelPayload decode(FriendlyByteBuf buffer) {
        return new UploadCancelPayload(buffer.readUUID());
    }

    public static void encode(UploadCancelPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.id);
    }
}
