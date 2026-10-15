package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.upload.SchematicUploadService;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** A bounded chunk in an owner-only saved schematic transfer. */
public record SavedSchematicChunkPayload(UUID id, byte[] data) {
    public SavedSchematicChunkPayload {
        if (id == null || data == null || data.length == 0 || data.length > SchematicUploadService.MAX_CHUNK_BYTES) {
            throw new IllegalArgumentException("Invalid saved schematic chunk.");
        }
    }

    public static SavedSchematicChunkPayload decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        int size = buffer.readVarInt();
        if (size <= 0 || size > SchematicUploadService.MAX_CHUNK_BYTES) {
            throw new IllegalArgumentException("Invalid saved schematic chunk size.");
        }
        byte[] data = new byte[size];
        buffer.readBytes(data);
        return new SavedSchematicChunkPayload(id, data);
    }

    public static void encode(SavedSchematicChunkPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.id);
        buffer.writeVarInt(payload.data.length);
        buffer.writeBytes(payload.data);
    }
}
