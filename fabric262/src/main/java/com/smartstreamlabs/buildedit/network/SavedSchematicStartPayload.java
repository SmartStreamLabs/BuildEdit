package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Begins an owner-only server-to-client copy of a freshly saved schematic. */
public record SavedSchematicStartPayload(UUID id, String fileName, BuildEditFileType type, long totalBytes, String sha256) {
    public static final long MAX_FILE_BYTES = 512L * 1024L * 1024L;

    public SavedSchematicStartPayload {
        if (id == null || type == null || !safeFileName(fileName) || !type.acceptsFileName(fileName)
                || totalBytes <= 0 || totalBytes > MAX_FILE_BYTES
                || sha256 == null || !sha256.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("Invalid saved schematic transfer.");
        }
    }

    public static SavedSchematicStartPayload decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        String fileName = buffer.readUtf(128);
        int typeId = buffer.readVarInt();
        BuildEditFileType[] types = BuildEditFileType.values();
        if (typeId < 0 || typeId >= types.length) {
            throw new IllegalArgumentException("Invalid saved schematic type.");
        }
        return new SavedSchematicStartPayload(id, fileName, types[typeId], buffer.readLong(), buffer.readUtf(64));
    }

    public static void encode(SavedSchematicStartPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.id);
        buffer.writeUtf(payload.fileName, 128);
        buffer.writeVarInt(payload.type.ordinal());
        buffer.writeLong(payload.totalBytes);
        buffer.writeUtf(payload.sha256, 64);
    }

    private static boolean safeFileName(String fileName) {
        return fileName != null && !fileName.isBlank() && fileName.length() <= 128
                && !fileName.contains("..") && fileName.indexOf('/') < 0 && fileName.indexOf('\\') < 0
                && fileName.indexOf(':') < 0 && fileName.chars().noneMatch(Character::isISOControl);
    }
}
