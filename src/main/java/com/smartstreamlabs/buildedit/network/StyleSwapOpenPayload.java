package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record StyleSwapOpenPayload(UUID previewId, String schematicName, int processed, int total,
                                   boolean busy, String message, List<Entry> materials, List<Swap> swaps) {
    private static final int MAX_ENTRIES = 32_768;
    public StyleSwapOpenPayload {
        if (previewId == null || schematicName == null || message == null || processed < 0 || total < 0
                || processed > total || materials == null || materials.size() > MAX_ENTRIES
                || swaps == null || swaps.size() > MAX_ENTRIES) throw new IllegalArgumentException("Invalid Style Swap data.");
        materials = List.copyOf(materials); swaps = List.copyOf(swaps);
    }
    public static void encode(StyleSwapOpenPayload p, FriendlyByteBuf b) {
        b.writeUUID(p.previewId); b.writeUtf(p.schematicName, 256); b.writeVarInt(p.processed); b.writeVarInt(p.total);
        b.writeBoolean(p.busy); b.writeUtf(p.message, 512); b.writeVarInt(p.materials.size());
        for (Entry e : p.materials) { b.writeResourceLocation(e.blockId); b.writeVarLong(e.count); b.writeBoolean(e.protectedData); b.writeUtf(e.reason, 128); }
        b.writeVarInt(p.swaps.size());
        for (Swap s : p.swaps) { b.writeResourceLocation(s.source); b.writeResourceLocation(s.replacement); b.writeVarLong(s.changed); }
    }
    public static StyleSwapOpenPayload decode(FriendlyByteBuf b) {
        UUID id=b.readUUID(); String name=b.readUtf(256); int processed=b.readVarInt(),total=b.readVarInt(); boolean busy=b.readBoolean(); String message=b.readUtf(512);
        int n=b.readVarInt(); if(n<0||n>MAX_ENTRIES)throw new IllegalArgumentException("Invalid Style Swap material count."); List<Entry> entries=new ArrayList<>(n);
        for(int i=0;i<n;i++)entries.add(new Entry(b.readResourceLocation(),b.readVarLong(),b.readBoolean(),b.readUtf(128)));
        int m=b.readVarInt(); if(m<0||m>MAX_ENTRIES)throw new IllegalArgumentException("Invalid Style Swap rule count."); List<Swap> swaps=new ArrayList<>(m);
        for(int i=0;i<m;i++)swaps.add(new Swap(b.readResourceLocation(),b.readResourceLocation(),b.readVarLong()));
        return new StyleSwapOpenPayload(id,name,processed,total,busy,message,entries,swaps);
    }
    public record Entry(ResourceLocation blockId,long count,boolean protectedData,String reason){public Entry{if(blockId==null||count<=0||reason==null)throw new IllegalArgumentException("Invalid Style Swap entry.");}}
    public record Swap(ResourceLocation source,ResourceLocation replacement,long changed){public Swap{if(source==null||replacement==null||changed<0)throw new IllegalArgumentException("Invalid Style Swap rule.");}}
}
