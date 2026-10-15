package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.LinkedHashMap;
import java.util.Map;

/** A bounded set of staged, typed-in-text values validated entirely by the server. */
public record ConfigUpdatePayload(Map<String, String> changes) {
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_KEY_LENGTH = 128;
    private static final int MAX_VALUE_LENGTH = 4_096;

    public ConfigUpdatePayload {
        changes = Map.copyOf(changes);
    }

    public static ConfigUpdatePayload decode(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid BuildEdit config update size.");
        }
        Map<String, String> changes = new LinkedHashMap<>(count);
        for (int index = 0; index < count; index++) {
            changes.put(buffer.readUtf(MAX_KEY_LENGTH), buffer.readUtf(MAX_VALUE_LENGTH));
        }
        return new ConfigUpdatePayload(changes);
    }

    public static void encode(ConfigUpdatePayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.changes().size());
        for (Map.Entry<String, String> entry : payload.changes().entrySet()) {
            buffer.writeUtf(entry.getKey(), MAX_KEY_LENGTH);
            buffer.writeUtf(entry.getValue(), MAX_VALUE_LENGTH);
        }
    }
}
