package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.LinkedHashMap;
import java.util.Map;

/** Authoritative settings snapshot sent only to the requesting BuildEdit client. */
public record ConfigSnapshotPayload(boolean editable, String status, Map<String, String> values) {
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_KEY_LENGTH = 128;
    private static final int MAX_VALUE_LENGTH = 4_096;
    private static final int MAX_STATUS_LENGTH = 512;

    public ConfigSnapshotPayload {
        status = status == null ? "" : status;
        values = Map.copyOf(values);
    }

    public static ConfigSnapshotPayload decode(FriendlyByteBuf buffer) {
        boolean editable = buffer.readBoolean();
        String status = buffer.readUtf(MAX_STATUS_LENGTH);
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid BuildEdit config snapshot size.");
        }
        Map<String, String> values = new LinkedHashMap<>(count);
        for (int index = 0; index < count; index++) {
            values.put(buffer.readUtf(MAX_KEY_LENGTH), buffer.readUtf(MAX_VALUE_LENGTH));
        }
        return new ConfigSnapshotPayload(editable, status, values);
    }

    public static void encode(ConfigSnapshotPayload payload, FriendlyByteBuf buffer) {
        buffer.writeBoolean(payload.editable());
        buffer.writeUtf(payload.status(), MAX_STATUS_LENGTH);
        buffer.writeVarInt(payload.values().size());
        for (Map.Entry<String, String> entry : payload.values().entrySet()) {
            buffer.writeUtf(entry.getKey(), MAX_KEY_LENGTH);
            buffer.writeUtf(entry.getValue(), MAX_VALUE_LENGTH);
        }
    }
}
