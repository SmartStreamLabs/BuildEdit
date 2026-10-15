package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** Opens the isolated client Road Settings screen for a validated road material. */
public record RoadSettingsOpenPayload(ResourceLocation roadBlockId, long seed) {
    public static RoadSettingsOpenPayload decode(FriendlyByteBuf buffer) {
        return new RoadSettingsOpenPayload(buffer.readResourceLocation(), buffer.readLong());
    }

    public static void encode(RoadSettingsOpenPayload payload, FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(payload.roadBlockId());
        buffer.writeLong(payload.seed());
    }
}
