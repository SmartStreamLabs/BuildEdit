package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.network.FriendlyByteBuf;

/** Server acknowledgement for a private-library removal request. */
public record SchematicRemoveStatusPayload(BuildEditFileType type, String fileName, boolean accepted,
                                           boolean removed, String message) {
    public static SchematicRemoveStatusPayload decode(FriendlyByteBuf buffer) {
        int typeId = buffer.readVarInt();
        BuildEditFileType[] types = BuildEditFileType.values();
        if (typeId < 0 || typeId >= types.length) {
            throw new IllegalArgumentException("Invalid schematic removal status file type.");
        }
        return new SchematicRemoveStatusPayload(types[typeId], buffer.readUtf(128), buffer.readBoolean(),
                buffer.readBoolean(), buffer.readUtf(256));
    }

    public static void encode(SchematicRemoveStatusPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.type.ordinal());
        buffer.writeUtf(payload.fileName, 128);
        buffer.writeBoolean(payload.accepted);
        buffer.writeBoolean(payload.removed);
        buffer.writeUtf(payload.message, 256);
    }
}
