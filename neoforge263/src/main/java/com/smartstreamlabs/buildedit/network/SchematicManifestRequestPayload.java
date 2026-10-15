package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

/** Client request for the authenticated player's private-library content hashes. */
public record SchematicManifestRequestPayload() {
    public static SchematicManifestRequestPayload decode(FriendlyByteBuf buffer) {
        return new SchematicManifestRequestPayload();
    }

    public static void encode(SchematicManifestRequestPayload payload, FriendlyByteBuf buffer) {
    }
}
