package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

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
) {
    public static PreviewStartPayload decode(FriendlyByteBuf buffer) {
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

    public static void encode(PreviewStartPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.previewId);
        buffer.writeUtf(payload.schematicName, 256);
        buffer.writeBlockPos(payload.anchor);
        buffer.writeVarInt(payload.size.getX());
        buffer.writeVarInt(payload.size.getY());
        buffer.writeVarInt(payload.size.getZ());
        buffer.writeVarInt(payload.totalBlocks);
        buffer.writeVarInt(payload.renderBlocks);
        buffer.writeVarInt(payload.mode.ordinal());
        buffer.writeVarInt(payload.selectedLayer);
        buffer.writeVarInt(payload.rotation);
        buffer.writeBoolean(payload.mirrorX);
        buffer.writeBoolean(payload.mirrorZ);
        buffer.writeBoolean(payload.minecraftStructureNbt);
        buffer.writeVarInt(payload.nbtSize.getX());
        buffer.writeVarInt(payload.nbtSize.getY());
        buffer.writeVarInt(payload.nbtSize.getZ());
        buffer.writeVarInt(payload.paletteCount);
        buffer.writeVarInt(payload.rawBlockCount);
        buffer.writeVarInt(payload.nonAirBlockCount);
        buffer.writeVarInt(payload.duplicatePreviewBlocks);
        buffer.writeVarInt(payload.skippedInvalidBlocks);
    }
}
