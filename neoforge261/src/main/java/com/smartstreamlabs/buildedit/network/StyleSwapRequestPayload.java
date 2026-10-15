package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import java.util.UUID;

public record StyleSwapRequestPayload(UUID previewId, byte action, Identifier source,
                                      Identifier replacement, String fileName) {
    public static final byte ANALYZE=0, APPLY=1, REVERT=2, CANCEL=3, SAVE=4;
    public StyleSwapRequestPayload { if(previewId==null||action<0||action>4||fileName==null||fileName.length()>128)throw new IllegalArgumentException("Invalid Style Swap request."); }
    public static void encode(StyleSwapRequestPayload p,FriendlyByteBuf b){b.writeUUID(p.previewId);b.writeByte(p.action);b.writeBoolean(p.source!=null);if(p.source!=null)b.writeIdentifier(p.source);b.writeBoolean(p.replacement!=null);if(p.replacement!=null)b.writeIdentifier(p.replacement);b.writeUtf(p.fileName,128);}
    public static StyleSwapRequestPayload decode(FriendlyByteBuf b){UUID id=b.readUUID();byte a=b.readByte();Identifier s=b.readBoolean()?b.readIdentifier():null;Identifier r=b.readBoolean()?b.readIdentifier():null;return new StyleSwapRequestPayload(id,a,s,r,b.readUtf(128));}
}
