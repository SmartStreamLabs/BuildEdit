package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** Opens the isolated client Road Settings screen for a validated road material. */
public record RoadSettingsOpenPayload(Identifier roadBlockId, long seed) {
    public static RoadSettingsOpenPayload decode(FriendlyByteBuf buffer) {
        return new RoadSettingsOpenPayload(buffer.readIdentifier(), buffer.readLong());
    }

    public static void encode(RoadSettingsOpenPayload payload, FriendlyByteBuf buffer) {
        buffer.writeIdentifier(payload.roadBlockId());
        buffer.writeLong(payload.seed());
    }
}
