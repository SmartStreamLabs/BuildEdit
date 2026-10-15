package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Keeps the established packet payload classes and their wire format intact while
 * adapting them to Minecraft 1.21.1's CustomPacketPayload transport.
 */
public final class LegacyPacketCodec {
    private LegacyPacketCodec() {
    }

    private record Entry<T>(Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                            Function<FriendlyByteBuf, T> decoder) {
        private void encode(Object message, FriendlyByteBuf buffer) {
            encoder.accept(type.cast(message), buffer);
        }
    }

    private static <T> Entry<T> entry(Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                      Function<FriendlyByteBuf, T> decoder) {
        return new Entry<>(type, encoder, decoder);
    }

    private static final List<Entry<?>> CLIENTBOUND = List.of(
            entry(PreviewStartPayload.class, PreviewStartPayload::encode, PreviewStartPayload::decode),
            entry(PreviewChunkPayload.class, PreviewChunkPayload::encode, PreviewChunkPayload::decode),
            entry(PreviewCompletePayload.class, PreviewCompletePayload::encode, PreviewCompletePayload::decode),
            entry(PreviewClearPayload.class, PreviewClearPayload::encode, PreviewClearPayload::decode),
            entry(RoadSettingsOpenPayload.class, RoadSettingsOpenPayload::encode, RoadSettingsOpenPayload::decode),
            entry(CityRoadOpenPayload.class, CityRoadOpenPayload::encode, CityRoadOpenPayload::decode),
            entry(CliffOpenPayload.class, CliffOpenPayload::encode, CliffOpenPayload::decode),
            entry(NatureOpenPayload.class, NatureOpenPayload::encode, NatureOpenPayload::decode),
            entry(OpenBuildEditFolderPayload.class, OpenBuildEditFolderPayload::encode, OpenBuildEditFolderPayload::decode),
            entry(ConfigSnapshotPayload.class, ConfigSnapshotPayload::encode, ConfigSnapshotPayload::decode),
            entry(SelectionMarkersPayload.class, SelectionMarkersPayload::encode, SelectionMarkersPayload::decode),
            entry(ImportRequestPayload.class, ImportRequestPayload::encode, ImportRequestPayload::decode),
            entry(UploadStatusPayload.class, UploadStatusPayload::encode, UploadStatusPayload::decode),
            entry(SchematicRemoveStatusPayload.class, SchematicRemoveStatusPayload::encode, SchematicRemoveStatusPayload::decode),
            entry(SchematicManifestPayload.class, SchematicManifestPayload::encode, SchematicManifestPayload::decode),
            entry(SavedSchematicStartPayload.class, SavedSchematicStartPayload::encode, SavedSchematicStartPayload::decode),
            entry(SavedSchematicChunkPayload.class, SavedSchematicChunkPayload::encode, SavedSchematicChunkPayload::decode),
            entry(SavedSchematicFinishPayload.class, SavedSchematicFinishPayload::encode, SavedSchematicFinishPayload::decode),
            entry(WorldEditProgressPayload.class, WorldEditProgressPayload::encode, WorldEditProgressPayload::decode),
            entry(MaterialListPayload.class, MaterialListPayload::encode, MaterialListPayload::decode),
            entry(StyleSwapOpenPayload.class, StyleSwapOpenPayload::encode, StyleSwapOpenPayload::decode),
            entry(StyleSwapAnalysisPayload.class, StyleSwapAnalysisPayload::encode, StyleSwapAnalysisPayload::decode),
            entry(SchematicMissingBlocksPayload.class, SchematicMissingBlocksPayload::encode, SchematicMissingBlocksPayload::decode),
            entry(CollapseEffectPayload.class, CollapseEffectPayload::encode, CollapseEffectPayload::decode)
    );

    private static final List<Entry<?>> SERVERBOUND = List.of(
            entry(PreviewControlPayload.class, PreviewControlPayload::encode, PreviewControlPayload::decode),
            entry(RoadSettingsSubmitPayload.class, RoadSettingsSubmitPayload::encode, RoadSettingsSubmitPayload::decode),
            entry(CityRoadSubmitPayload.class, CityRoadSubmitPayload::encode, CityRoadSubmitPayload::decode),
            entry(CliffSubmitPayload.class, CliffSubmitPayload::encode, CliffSubmitPayload::decode),
            entry(NatureSubmitPayload.class, NatureSubmitPayload::encode, NatureSubmitPayload::decode),
            entry(ConfigSnapshotRequestPayload.class, ConfigSnapshotRequestPayload::encode, ConfigSnapshotRequestPayload::decode),
            entry(ConfigUpdatePayload.class, ConfigUpdatePayload::encode, ConfigUpdatePayload::decode),
            entry(UploadBeginPayload.class, UploadBeginPayload::encode, UploadBeginPayload::decode),
            entry(UploadChunkPayload.class, UploadChunkPayload::encode, UploadChunkPayload::decode),
            entry(UploadFinishPayload.class, UploadFinishPayload::encode, UploadFinishPayload::decode),
            entry(UploadCancelPayload.class, UploadCancelPayload::encode, UploadCancelPayload::decode),
            entry(SchematicRemovePayload.class, SchematicRemovePayload::encode, SchematicRemovePayload::decode),
            entry(SchematicManifestRequestPayload.class, SchematicManifestRequestPayload::encode, SchematicManifestRequestPayload::decode),
            entry(StyleSwapRequestPayload.class, StyleSwapRequestPayload::encode, StyleSwapRequestPayload::decode),
            entry(SchematicMissingChoicePayload.class, SchematicMissingChoicePayload::encode, SchematicMissingChoicePayload::decode)
    );

    private static void encode(List<Entry<?>> entries, Object message, FriendlyByteBuf buffer) {
        for (int index = 0; index < entries.size(); index++) {
            Entry<?> entry = entries.get(index);
            if (entry.type() == message.getClass()) {
                buffer.writeVarInt(index);
                entry.encode(message, buffer);
                return;
            }
        }
        throw new IllegalArgumentException("Unregistered BuildEdit packet " + message.getClass().getName());
    }

    private static Object decode(List<Entry<?>> entries, FriendlyByteBuf buffer) {
        int index = buffer.readVarInt();
        if (index < 0 || index >= entries.size()) {
            throw new IllegalArgumentException("Unknown BuildEdit packet id " + index);
        }
        return entries.get(index).decoder().apply(buffer);
    }

    public record Clientbound(Object message) implements CustomPacketPayload {
        public static final Type<Clientbound> TYPE = new Type<>(BuildEdit.id("clientbound"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Clientbound> STREAM_CODEC =
                StreamCodec.ofMember(Clientbound::encode, Clientbound::decode);

        private void encode(RegistryFriendlyByteBuf buffer) {
            LegacyPacketCodec.encode(CLIENTBOUND, message, buffer);
        }

        private static Clientbound decode(RegistryFriendlyByteBuf buffer) {
            return new Clientbound(LegacyPacketCodec.decode(CLIENTBOUND, buffer));
        }

        @Override
        public Type<Clientbound> type() {
            return TYPE;
        }
    }

    public record Serverbound(Object message) implements CustomPacketPayload {
        public static final Type<Serverbound> TYPE = new Type<>(BuildEdit.id("serverbound"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Serverbound> STREAM_CODEC =
                StreamCodec.ofMember(Serverbound::encode, Serverbound::decode);

        private void encode(RegistryFriendlyByteBuf buffer) {
            LegacyPacketCodec.encode(SERVERBOUND, message, buffer);
        }

        private static Serverbound decode(RegistryFriendlyByteBuf buffer) {
            return new Serverbound(LegacyPacketCodec.decode(SERVERBOUND, buffer));
        }

        @Override
        public Type<Serverbound> type() {
            return TYPE;
        }
    }
}
