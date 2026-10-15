package com.smartstreamlabs.buildedit.network;
import net.minecraft.network.FriendlyByteBuf;
import java.util.UUID;
public record UploadChunkPayload(UUID id, byte[] data) {
    public static UploadChunkPayload decode(FriendlyByteBuf b) { UUID id=b.readUUID(); int size=b.readVarInt(); if(size<0||size>com.smartstreamlabs.buildedit.upload.SchematicUploadService.MAX_CHUNK_BYTES) throw new IllegalArgumentException("Invalid upload chunk"); byte[] data=new byte[size]; b.readBytes(data); return new UploadChunkPayload(id,data); }
    public static void encode(UploadChunkPayload p, FriendlyByteBuf b) { b.writeUUID(p.id); b.writeVarInt(p.data.length); b.writeBytes(p.data); }
}
