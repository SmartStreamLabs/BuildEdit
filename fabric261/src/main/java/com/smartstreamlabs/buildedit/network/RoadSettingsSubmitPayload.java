package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.road.RoadPathMode;
import com.smartstreamlabs.buildedit.road.RoadSettings;
import com.smartstreamlabs.buildedit.road.RoadTerrainMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** Client-selected Road settings. Server code validates every field before generating a preview. */
public record RoadSettingsSubmitPayload(
        Identifier roadBlockId,
        int width,
        RoadPathMode pathMode,
        RoadTerrainMode terrainMode,
        int maxSlopeRun,
        boolean sidewalk,
        Identifier sidewalkBlockId,
        int sidewalkWidth,
        boolean supportFill,
        Identifier foundationBlockId,
        int maxFillDepth,
        boolean cutTerrain,
        int clearanceHeight,
        boolean streetlights,
        int lampSpacing,
        long seed
) {
    public static RoadSettingsSubmitPayload decode(FriendlyByteBuf buffer) {
        return new RoadSettingsSubmitPayload(
                buffer.readIdentifier(),
                buffer.readVarInt(),
                enumValue(RoadPathMode.values(), buffer.readVarInt()),
                enumValue(RoadTerrainMode.values(), buffer.readVarInt()),
                buffer.readVarInt(),
                buffer.readBoolean(),
                buffer.readIdentifier(),
                buffer.readVarInt(),
                buffer.readBoolean(),
                buffer.readIdentifier(),
                buffer.readVarInt(),
                buffer.readBoolean(),
                buffer.readVarInt(),
                buffer.readBoolean(),
                buffer.readVarInt(),
                buffer.readLong()
        );
    }

    public static void encode(RoadSettingsSubmitPayload payload, FriendlyByteBuf buffer) {
        buffer.writeIdentifier(payload.roadBlockId());
        buffer.writeVarInt(payload.width());
        buffer.writeVarInt(payload.pathMode().ordinal());
        buffer.writeVarInt(payload.terrainMode().ordinal());
        buffer.writeVarInt(payload.maxSlopeRun());
        buffer.writeBoolean(payload.sidewalk());
        buffer.writeIdentifier(payload.sidewalkBlockId());
        buffer.writeVarInt(payload.sidewalkWidth());
        buffer.writeBoolean(payload.supportFill());
        buffer.writeIdentifier(payload.foundationBlockId());
        buffer.writeVarInt(payload.maxFillDepth());
        buffer.writeBoolean(payload.cutTerrain());
        buffer.writeVarInt(payload.clearanceHeight());
        buffer.writeBoolean(payload.streetlights());
        buffer.writeVarInt(payload.lampSpacing());
        buffer.writeLong(payload.seed());
    }

    public RoadSettings settings() {
        return new RoadSettings(roadBlockId, width, pathMode, terrainMode, maxSlopeRun, sidewalk,
                sidewalkBlockId, sidewalkWidth, supportFill, foundationBlockId, maxFillDepth,
                cutTerrain, clearanceHeight, streetlights, lampSpacing, seed);
    }

    private static <T> T enumValue(T[] values, int index) {
        return values[Math.max(0, Math.min(values.length - 1, index))];
    }
}
