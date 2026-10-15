package com.smartstreamlabs.buildedit.network;
import net.minecraft.network.FriendlyByteBuf;
import java.util.UUID;
public record UploadFinishPayload(UUID id) {
    public static UploadFinishPayload decode(FriendlyByteBuf b) { return new UploadFinishPayload(b.readUUID()); }
    public static void encode(UploadFinishPayload p, FriendlyByteBuf b) { b.writeUUID(p.id); }
}
