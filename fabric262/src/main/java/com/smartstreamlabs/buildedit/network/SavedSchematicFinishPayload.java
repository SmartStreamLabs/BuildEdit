package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Marks the end of an owner-only saved schematic transfer. */
public record SavedSchematicFinishPayload(UUID id) {
    public static SavedSchematicFinishPayload decode(FriendlyByteBuf buffer) {
        return new SavedSchematicFinishPayload(buffer.readUUID());
    }

    public static void encode(SavedSchematicFinishPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.id);
    }
}
