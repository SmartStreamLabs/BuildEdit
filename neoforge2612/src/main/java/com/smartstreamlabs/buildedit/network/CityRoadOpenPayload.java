package com.smartstreamlabs.buildedit.network;

/** Opens the client-only CityRoad designer; generation remains server-authoritative. */
public record CityRoadOpenPayload(long seed) {
    public static CityRoadOpenPayload decode(net.minecraft.network.FriendlyByteBuf b) { return new CityRoadOpenPayload(b.readLong()); }
    public static void encode(CityRoadOpenPayload p, net.minecraft.network.FriendlyByteBuf b) { b.writeLong(p.seed()); }
}
