package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.file.Path;

/** Authenticated request to remove one locally managed file from the caller's private library. */
public record SchematicRemovePayload(BuildEditFileType type, String fileName) {
    public SchematicRemovePayload {
        if (!isValid(type, fileName)) {
            throw new IllegalArgumentException("Invalid schematic removal request.");
        }
    }

    public static SchematicRemovePayload decode(FriendlyByteBuf buffer) {
        int typeId = buffer.readVarInt();
        BuildEditFileType[] types = BuildEditFileType.values();
        if (typeId < 0 || typeId >= types.length) {
            throw new IllegalArgumentException("Invalid schematic removal file type.");
        }
        return new SchematicRemovePayload(types[typeId], buffer.readUtf(128));
    }

    public static void encode(SchematicRemovePayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.type.ordinal());
        buffer.writeUtf(payload.fileName, 128);
    }

    private static boolean isValid(BuildEditFileType type, String fileName) {
        if (type == null || fileName == null || fileName.isBlank() || fileName.length() > 128
                || !type.acceptsFileName(fileName) || fileName.contains("..")
                || fileName.contains("/") || fileName.contains("\\")) {
            return false;
        }
        try {
            Path path = Path.of(fileName);
            return !path.isAbsolute() && path.getNameCount() == 1;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
