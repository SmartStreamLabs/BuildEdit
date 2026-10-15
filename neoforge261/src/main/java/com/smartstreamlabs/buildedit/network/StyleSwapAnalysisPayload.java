package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import java.util.UUID;

public record StyleSwapAnalysisPayload(UUID previewId, Identifier source, Identifier replacement,
                                       long positions, boolean allowed, String behavior) {
    public StyleSwapAnalysisPayload { if(previewId==null||source==null||replacement==null||positions<0||behavior==null||behavior.length()>1024)throw new IllegalArgumentException("Invalid Style Swap analysis."); }
    public static void encode(StyleSwapAnalysisPayload p,FriendlyByteBuf b){b.writeUUID(p.previewId);b.writeIdentifier(p.source);b.writeIdentifier(p.replacement);b.writeVarLong(p.positions);b.writeBoolean(p.allowed);b.writeUtf(p.behavior,1024);}
    public static StyleSwapAnalysisPayload decode(FriendlyByteBuf b){return new StyleSwapAnalysisPayload(b.readUUID(),b.readIdentifier(),b.readIdentifier(),b.readVarLong(),b.readBoolean(),b.readUtf(1024));}
}
