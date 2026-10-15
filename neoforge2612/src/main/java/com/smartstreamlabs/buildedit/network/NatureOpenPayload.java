package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

/** Minimal server-authoritative context required to open the client-only Nature designer. */
public record NatureOpenPayload(int width, int height, int depth, long seed) {
    public static NatureOpenPayload decode(FriendlyByteBuf buffer) {
        return new NatureOpenPayload(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readLong());
    }

    public static void encode(NatureOpenPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.width());
        buffer.writeVarInt(payload.height());
        buffer.writeVarInt(payload.depth());
        buffer.writeLong(payload.seed());
    }
}
