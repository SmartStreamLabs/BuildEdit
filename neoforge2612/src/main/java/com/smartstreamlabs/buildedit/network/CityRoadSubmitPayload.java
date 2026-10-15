package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.cityroad.CityRoadIntersection;
import com.smartstreamlabs.buildedit.cityroad.CityRoadPreset;
import com.smartstreamlabs.buildedit.cityroad.CityRoadSettings;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** Client choices for CityRoad. The server validates all values before it creates a preview. */
public record CityRoadSubmitPayload(CityRoadPreset preset, int lanes, int laneWidth, boolean curved,
                                    boolean sidewalks, boolean bikes, boolean parking, boolean median,
                                    boolean lights, boolean trees, CityRoadIntersection intersection, int diameter,
                                    Identifier road, Identifier sidewalk, Identifier bike,
                                    Identifier curb, Identifier marking, Identifier medianMaterial,
                                    Identifier foundation, long seed) {
    public static CityRoadSubmitPayload decode(FriendlyByteBuf b) { return new CityRoadSubmitPayload(value(CityRoadPreset.values(),b.readVarInt()),b.readVarInt(),b.readVarInt(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),value(CityRoadIntersection.values(),b.readVarInt()),b.readVarInt(),b.readIdentifier(),b.readIdentifier(),b.readIdentifier(),b.readIdentifier(),b.readIdentifier(),b.readIdentifier(),b.readIdentifier(),b.readLong()); }
    public static void encode(CityRoadSubmitPayload p, FriendlyByteBuf b) { b.writeVarInt(p.preset.ordinal());b.writeVarInt(p.lanes);b.writeVarInt(p.laneWidth);b.writeBoolean(p.curved);b.writeBoolean(p.sidewalks);b.writeBoolean(p.bikes);b.writeBoolean(p.parking);b.writeBoolean(p.median);b.writeBoolean(p.lights);b.writeBoolean(p.trees);b.writeVarInt(p.intersection.ordinal());b.writeVarInt(p.diameter);b.writeIdentifier(p.road);b.writeIdentifier(p.sidewalk);b.writeIdentifier(p.bike);b.writeIdentifier(p.curb);b.writeIdentifier(p.marking);b.writeIdentifier(p.medianMaterial);b.writeIdentifier(p.foundation);b.writeLong(p.seed); }
    public CityRoadSettings settings() { return new CityRoadSettings(preset,lanes,laneWidth,curved,sidewalks,bikes,parking,median,lights,trees,intersection,diameter,road,sidewalk,bike,curb,marking,medianMaterial,foundation,seed); }
    private static <T> T value(T[] v,int i){return v[Math.max(0,Math.min(v.length-1,i))];}
}
