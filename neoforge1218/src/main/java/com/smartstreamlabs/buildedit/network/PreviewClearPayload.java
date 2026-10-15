package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PreviewClearPayload() implements CustomPacketPayload {
    public static final Type<PreviewClearPayload> TYPE = new Type<>(BuildEdit.id("preview_clear"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PreviewClearPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PreviewClearPayload decode(RegistryFriendlyByteBuf buffer) {
            return new PreviewClearPayload();
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, PreviewClearPayload payload) {
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
