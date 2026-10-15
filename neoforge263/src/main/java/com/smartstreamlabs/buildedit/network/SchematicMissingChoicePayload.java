package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public record SchematicMissingChoicePayload(UUID requestId, boolean deleteBlocks) {
    public static void encode(SchematicMissingChoicePayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.requestId);
        buffer.writeBoolean(payload.deleteBlocks);
    }

    public static SchematicMissingChoicePayload decode(FriendlyByteBuf buffer) {
        return new SchematicMissingChoicePayload(buffer.readUUID(), buffer.readBoolean());
    }
}
