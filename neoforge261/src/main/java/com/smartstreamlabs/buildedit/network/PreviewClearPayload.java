package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

public record PreviewClearPayload() {
    public static PreviewClearPayload decode(FriendlyByteBuf buffer) {
        return new PreviewClearPayload();
    }

    public static void encode(PreviewClearPayload payload, FriendlyByteBuf buffer) {
    }
}
