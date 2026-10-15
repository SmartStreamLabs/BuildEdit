package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record SchematicMissingBlocksPayload(UUID requestId, String schematicName, List<Entry> entries) {
    private static final int MAX_ENTRIES = 4096;

    public SchematicMissingBlocksPayload {
        entries = List.copyOf(entries);
        if (requestId == null || schematicName == null || schematicName.length() > 256
                || entries.isEmpty() || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid missing-block payload.");
        }
    }

    public static void encode(SchematicMissingBlocksPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.requestId);
        buffer.writeUtf(payload.schematicName, 256);
        buffer.writeVarInt(payload.entries.size());
        for (Entry entry : payload.entries) {
            buffer.writeUtf(entry.blockId, 256);
            buffer.writeVarLong(entry.positions);
        }
    }

    public static SchematicMissingBlocksPayload decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        String name = buffer.readUtf(256);
        int size = buffer.readVarInt();
        if (size <= 0 || size > MAX_ENTRIES) throw new IllegalArgumentException("Invalid missing-block count.");
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) entries.add(new Entry(buffer.readUtf(256), buffer.readVarLong()));
        return new SchematicMissingBlocksPayload(id, name, entries);
    }

    public record Entry(String blockId, long positions) {
        public Entry {
            if (blockId == null || blockId.isBlank() || blockId.length() > 256 || positions <= 0) {
                throw new IllegalArgumentException("Invalid missing-block entry.");
            }
        }
    }
}
