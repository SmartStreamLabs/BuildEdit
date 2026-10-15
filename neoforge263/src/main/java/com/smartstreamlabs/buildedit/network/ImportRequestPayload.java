package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

/** Server command trigger: discovery remains entirely client-side. */
public record ImportRequestPayload(String requestedFile) {
    public ImportRequestPayload {
        requestedFile = requestedFile == null ? "" : requestedFile;
    }

    public static ImportRequestPayload decode(FriendlyByteBuf buffer) {
        return new ImportRequestPayload(buffer.readUtf(128));
    }

    public static void encode(ImportRequestPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUtf(payload.requestedFile, 128);
    }
}
