package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

/** Requests the current authoritative BuildEdit configuration from the connected server. */
public record ConfigSnapshotRequestPayload() {
    public static ConfigSnapshotRequestPayload decode(FriendlyByteBuf buffer) {
        return new ConfigSnapshotRequestPayload();
    }

    public static void encode(ConfigSnapshotRequestPayload payload, FriendlyByteBuf buffer) {
        // The server derives all state from its own registered BuildEdit configuration.
    }
}
