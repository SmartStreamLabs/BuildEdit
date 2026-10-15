package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record PreviewStartPayload(
        UUID previewId,
        String schematicName,
        BlockPos anchor,
        Dimensions size,
        int totalBlocks,
        int renderBlocks,
        PreviewMode mode,
        int selectedLayer,
        int rotation,
        boolean mirrorX,
        boolean mirrorZ,
        boolean minecraftStructureNbt,
        Dimensions nbtSize,
        int paletteCount,
        int rawBlockCount,
        int nonAirBlockCount,
        int duplicatePreviewBlocks,
        int skippedInvalidBlocks
) implements CustomPacketPayload {
    public static final Type<PreviewStartPayload> TYPE = new Type<>(BuildEdit.id("preview_start"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PreviewStartPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PreviewStartPayload decode(RegistryFriendlyByteBuf buffer) {
            return new PreviewStartPayload(
                    buffer.readUUID(),
                    buffer.readUtf(256),
                    buffer.readBlockPos(),
                    new Dimensions(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    PreviewMode.values()[buffer.readVarInt()],
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readBoolean(),
                    buffer.readBoolean(),
                    buffer.readBoolean(),
                    new Dimensions(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, PreviewStartPayload payload) {
            buffer.writeUUID(payload.previewId);
            buffer.writeUtf(payload.schematicName, 256);
            buffer.writeBlockPos(payload.anchor);
            buffer.writeVarInt(payload.size.x());
            buffer.writeVarInt(payload.size.y());
            buffer.writeVarInt(payload.size.z());
            buffer.writeVarInt(payload.totalBlocks);
            buffer.writeVarInt(payload.renderBlocks);
            buffer.writeVarInt(payload.mode.ordinal());
            buffer.writeVarInt(payload.selectedLayer);
            buffer.writeVarInt(payload.rotation);
            buffer.writeBoolean(payload.mirrorX);
            buffer.writeBoolean(payload.mirrorZ);
            buffer.writeBoolean(payload.minecraftStructureNbt);
            buffer.writeVarInt(payload.nbtSize.x());
            buffer.writeVarInt(payload.nbtSize.y());
            buffer.writeVarInt(payload.nbtSize.z());
            buffer.writeVarInt(payload.paletteCount);
            buffer.writeVarInt(payload.rawBlockCount);
            buffer.writeVarInt(payload.nonAirBlockCount);
            buffer.writeVarInt(payload.duplicatePreviewBlocks);
            buffer.writeVarInt(payload.skippedInvalidBlocks);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
