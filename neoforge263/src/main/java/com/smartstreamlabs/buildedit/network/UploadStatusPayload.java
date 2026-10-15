package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Upload status. readyForData is true only after the server owns an active temporary upload. */
public record UploadStatusPayload(UUID id, boolean accepted, boolean alreadyPresent, boolean readyForData, String message) {
    public static UploadStatusPayload decode(FriendlyByteBuf buffer) {
        return new UploadStatusPayload(buffer.readUUID(), buffer.readBoolean(), buffer.readBoolean(),
                buffer.readBoolean(), buffer.readUtf(256));
    }

    public static void encode(UploadStatusPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.id);
        buffer.writeBoolean(payload.accepted);
        buffer.writeBoolean(payload.alreadyPresent);
        buffer.writeBoolean(payload.readyForData);
        buffer.writeUtf(payload.message, 256);
    }
}
