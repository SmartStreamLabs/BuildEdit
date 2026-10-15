package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** A schematic-only material summary. Contains no world or block-entity data. */
public record MaterialListPayload(String schematicName, long totalNonAir, List<Entry> entries) {
    private static final int MAX_NAME = 256;
    private static final int MAX_ENTRIES = 32_768;

    public MaterialListPayload {
        schematicName = schematicName == null ? "" : schematicName;
        entries = List.copyOf(entries);
        if (schematicName.length() > MAX_NAME || totalNonAir < 0 || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid material-list payload.");
        }
    }

    public static MaterialListPayload decode(FriendlyByteBuf buffer) {
        String name = buffer.readUtf(MAX_NAME);
        long total = buffer.readVarLong();
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_ENTRIES) throw new IllegalArgumentException("Invalid material entry count.");
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(new Entry(buffer.readResourceLocation(), buffer.readVarLong()));
        }
        return new MaterialListPayload(name, total, entries);
    }

    public static void encode(MaterialListPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUtf(payload.schematicName, MAX_NAME);
        buffer.writeVarLong(payload.totalNonAir);
        buffer.writeVarInt(payload.entries.size());
        for (Entry entry : payload.entries) {
            buffer.writeResourceLocation(entry.blockId);
            buffer.writeVarLong(entry.count);
        }
    }

    public record Entry(ResourceLocation blockId, long count) {
        public Entry {
            if (blockId == null || count <= 0) throw new IllegalArgumentException("Invalid material entry.");
        }
    }
}
