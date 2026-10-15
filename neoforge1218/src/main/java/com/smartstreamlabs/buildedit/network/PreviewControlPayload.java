package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PreviewControlPayload(PreviewControlAction action, int x, int y, int z) implements CustomPacketPayload {
    public static final Type<PreviewControlPayload> TYPE = new Type<>(BuildEdit.id("preview_control"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PreviewControlPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PreviewControlPayload decode(RegistryFriendlyByteBuf buffer) {
            return new PreviewControlPayload(
                    PreviewControlAction.values()[buffer.readVarInt()],
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, PreviewControlPayload payload) {
            buffer.writeVarInt(payload.action.ordinal());
            buffer.writeVarInt(payload.x);
            buffer.writeVarInt(payload.y);
            buffer.writeVarInt(payload.z);
        }
    };

    public static PreviewControlPayload move(int x, int y, int z) {
        return new PreviewControlPayload(PreviewControlAction.MOVE_DELTA, x, y, z);
    }

    public static PreviewControlPayload horizontalMove(int x, int z) {
        return new PreviewControlPayload(PreviewControlAction.MOVE_HORIZONTAL, x, 0, z);
    }

    public static PreviewControlPayload action(PreviewControlAction action) {
        return new PreviewControlPayload(action, 0, 0, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
