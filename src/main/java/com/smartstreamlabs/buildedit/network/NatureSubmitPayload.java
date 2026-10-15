package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.nature.NaturePreset;
import com.smartstreamlabs.buildedit.nature.NatureSettings;
import net.minecraft.network.FriendlyByteBuf;

/** Client-selected high-level settings; coordinates are intentionally never accepted from the client. */
public record NatureSubmitPayload(int preset, int years, long seed, int vegetation, int moss, int vines, int trees,
                                  int damage, int rubble, boolean protectFunctionalBlocks, boolean interiorGrowth) {
    public static NatureSubmitPayload decode(FriendlyByteBuf buffer) {
        return new NatureSubmitPayload(buffer.readVarInt(), buffer.readVarInt(), buffer.readLong(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean());
    }

    public static void encode(NatureSubmitPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.preset());
        buffer.writeVarInt(payload.years());
        buffer.writeLong(payload.seed());
        buffer.writeVarInt(payload.vegetation());
        buffer.writeVarInt(payload.moss());
        buffer.writeVarInt(payload.vines());
        buffer.writeVarInt(payload.trees());
        buffer.writeVarInt(payload.damage());
        buffer.writeVarInt(payload.rubble());
        buffer.writeBoolean(payload.protectFunctionalBlocks());
        buffer.writeBoolean(payload.interiorGrowth());
    }

    public NatureSettings settings() {
        NaturePreset[] presets = NaturePreset.values();
        NaturePreset selected = presets[Math.max(0, Math.min(presets.length - 1, preset))];
        return new NatureSettings(selected, years, seed, vegetation, moss, vines, trees, damage, rubble,
                protectFunctionalBlocks, interiorGrowth);
    }
}
