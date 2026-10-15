package com.smartstreamlabs.buildedit.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

/** The server-authoritative BuildEdit axe endpoints for the owning client only. */
public record SelectionMarkersPayload(BlockPos pos1, BlockPos pos2) {
    public static SelectionMarkersPayload decode(FriendlyByteBuf buffer) {
        BlockPos pos1 = buffer.readBoolean() ? buffer.readBlockPos() : null;
        BlockPos pos2 = buffer.readBoolean() ? buffer.readBlockPos() : null;
        return new SelectionMarkersPayload(pos1, pos2);
    }

    public static void encode(SelectionMarkersPayload payload, FriendlyByteBuf buffer) {
        buffer.writeBoolean(payload.pos1 != null);
        if (payload.pos1 != null) {
            buffer.writeBlockPos(payload.pos1);
        }
        buffer.writeBoolean(payload.pos2 != null);
        if (payload.pos2 != null) {
            buffer.writeBlockPos(payload.pos2);
        }
    }
}
