package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Lightweight content manifest used to avoid re-uploading unchanged local files. */
public record SchematicManifestPayload(List<Entry> entries) {
    private static final int MAX_ENTRIES = 4_096;

    public SchematicManifestPayload {
        entries = List.copyOf(entries);
        if (entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Too many schematic manifest entries.");
        }
    }

    public static SchematicManifestPayload decode(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid schematic manifest size.");
        }
        List<Entry> entries = new ArrayList<>(count);
        BuildEditFileType[] types = BuildEditFileType.values();
        for (int index = 0; index < count; index++) {
            String fileName = buffer.readUtf(128);
            int typeId = buffer.readVarInt();
            if (typeId < 0 || typeId >= types.length) {
                throw new IllegalArgumentException("Invalid schematic manifest file type.");
            }
            String sha256 = buffer.readUtf(64);
            if (!types[typeId].acceptsFileName(fileName) || !sha256.matches("[0-9a-fA-F]{64}")) {
                throw new IllegalArgumentException("Invalid schematic manifest entry.");
            }
            entries.add(new Entry(fileName, types[typeId], sha256));
        }
        return new SchematicManifestPayload(entries);
    }

    public static void encode(SchematicManifestPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.entries.size());
        for (Entry entry : payload.entries) {
            buffer.writeUtf(entry.fileName, 128);
            buffer.writeVarInt(entry.type.ordinal());
            buffer.writeUtf(entry.sha256, 64);
        }
    }

    public record Entry(String fileName, BuildEditFileType type, String sha256) {
        public Entry {
            if (fileName == null || !type.acceptsFileName(fileName) || sha256 == null
                    || !sha256.matches("[0-9a-fA-F]{64}")) {
                throw new IllegalArgumentException("Invalid schematic manifest entry.");
            }
        }
    }
}
