package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

public record PreviewControlPayload(PreviewControlAction action, int x, int y, int z) {
    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    public static PreviewControlPayload decode(FriendlyByteBuf buffer) {
        return new PreviewControlPayload(
                PreviewControlAction.values()[buffer.readVarInt()],
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt()
        );
    }

    public static void encode(PreviewControlPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.action.ordinal());
        buffer.writeVarInt(payload.x);
        buffer.writeVarInt(payload.y);
        buffer.writeVarInt(payload.z);
    }

    public static PreviewControlPayload move(int x, int y, int z) {
        return new PreviewControlPayload(PreviewControlAction.MOVE_DELTA, x, y, z);
    }

    public static PreviewControlPayload horizontalMove(int x, int z) {
        return new PreviewControlPayload(PreviewControlAction.MOVE_HORIZONTAL, x, 0, z);
    }

    public static PreviewControlPayload action(PreviewControlAction action) {
        return new PreviewControlPayload(action, 0, 0, 0);
    }
}
