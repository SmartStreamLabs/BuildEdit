package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

/** Server request for the requesting player's client to open its local BuildEdit folder. */
public record OpenBuildEditFolderPayload() {
    public static OpenBuildEditFolderPayload decode(FriendlyByteBuf buffer) {
        return new OpenBuildEditFolderPayload();
    }

    public static void encode(OpenBuildEditFolderPayload payload, FriendlyByteBuf buffer) {
        // The client derives its own local config path; no server filesystem data is sent.
    }
}
