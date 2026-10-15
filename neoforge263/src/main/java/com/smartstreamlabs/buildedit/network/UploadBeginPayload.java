package com.smartstreamlabs.buildedit.network;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.network.FriendlyByteBuf;
import java.util.UUID;
public record UploadBeginPayload(UUID id, String fileName, BuildEditFileType type, long bytes, String sha256) {
    public static UploadBeginPayload decode(FriendlyByteBuf b) {
        UUID id = b.readUUID();
        String fileName = b.readUtf(128);
        int typeIndex = b.readVarInt();
        BuildEditFileType[] types = BuildEditFileType.values();
        if (typeIndex < 0 || typeIndex >= types.length) throw new IllegalArgumentException("Invalid BuildEdit file type.");
        return new UploadBeginPayload(id, fileName, types[typeIndex], b.readLong(), b.readUtf(64));
    }
    public static void encode(UploadBeginPayload p, FriendlyByteBuf b) { b.writeUUID(p.id); b.writeUtf(p.fileName,128); b.writeVarInt(p.type.ordinal()); b.writeLong(p.bytes); b.writeUtf(p.sha256,64); }
}
