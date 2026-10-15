package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.build.BuildJob;
import com.smartstreamlabs.buildedit.biome.BiomePlacement;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.selection.ClientSelectionMarkers;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.preview.PreviewOperationInfo;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.road.RoadPlan;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import com.smartstreamlabs.buildedit.schematic.PrivateLibraryService;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicDebugInfo;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

public final class BuildEditNetworking {
    private static final int PREVIEW_BLOCKS_PER_PACKET = 1_536;
    private static final int SAMPLE_TARGET_BLOCKS = 32_000;
    private static final int NBT_FULL_PREVIEW_BLOCKS = 1_000_000;
    private static final String PROTOCOL_VERSION = "18";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            BuildEdit.id("main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private BuildEditNetworking() {
    }

    public static void registerPayloads() {
        int id = 0;
        CHANNEL.registerMessage(id++, PreviewStartPayload.class, PreviewStartPayload::encode, PreviewStartPayload::decode,
                BuildEditNetworking::handlePreviewStart, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PreviewChunkPayload.class, PreviewChunkPayload::encode, PreviewChunkPayload::decode,
                BuildEditNetworking::handlePreviewChunk, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PreviewCompletePayload.class, PreviewCompletePayload::encode, PreviewCompletePayload::decode,
                BuildEditNetworking::handlePreviewComplete, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PreviewClearPayload.class, PreviewClearPayload::encode, PreviewClearPayload::decode,
                BuildEditNetworking::handlePreviewClear, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PreviewControlPayload.class, PreviewControlPayload::encode, PreviewControlPayload::decode,
                BuildEditNetworking::handlePreviewControl, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, RoadSettingsOpenPayload.class, RoadSettingsOpenPayload::encode, RoadSettingsOpenPayload::decode,
                BuildEditNetworking::handleRoadSettingsOpen, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, RoadSettingsSubmitPayload.class, RoadSettingsSubmitPayload::encode, RoadSettingsSubmitPayload::decode,
                BuildEditNetworking::handleRoadSettingsSubmit, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, CityRoadOpenPayload.class, CityRoadOpenPayload::encode, CityRoadOpenPayload::decode,
                BuildEditNetworking::handleCityRoadOpen, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, CityRoadSubmitPayload.class, CityRoadSubmitPayload::encode, CityRoadSubmitPayload::decode,
                BuildEditNetworking::handleCityRoadSubmit, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, CliffOpenPayload.class, CliffOpenPayload::encode, CliffOpenPayload::decode, BuildEditNetworking::handleCliffOpen, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, CliffSubmitPayload.class, CliffSubmitPayload::encode, CliffSubmitPayload::decode, BuildEditNetworking::handleCliffSubmit, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, NatureOpenPayload.class, NatureOpenPayload::encode, NatureOpenPayload::decode,
                BuildEditNetworking::handleNatureOpen, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, NatureSubmitPayload.class, NatureSubmitPayload::encode, NatureSubmitPayload::decode,
                BuildEditNetworking::handleNatureSubmit, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id, OpenBuildEditFolderPayload.class, OpenBuildEditFolderPayload::encode,
                OpenBuildEditFolderPayload::decode, BuildEditNetworking::handleOpenBuildEditFolder,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        id++;
        CHANNEL.registerMessage(id++, ConfigSnapshotRequestPayload.class, ConfigSnapshotRequestPayload::encode,
                ConfigSnapshotRequestPayload::decode, BuildEditNetworking::handleConfigSnapshotRequest,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, ConfigSnapshotPayload.class, ConfigSnapshotPayload::encode,
                ConfigSnapshotPayload::decode, BuildEditNetworking::handleConfigSnapshot,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id, ConfigUpdatePayload.class, ConfigUpdatePayload::encode, ConfigUpdatePayload::decode,
                BuildEditNetworking::handleConfigUpdate, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        id++;
        CHANNEL.registerMessage(id, SelectionMarkersPayload.class, SelectionMarkersPayload::encode,
                SelectionMarkersPayload::decode, BuildEditNetworking::handleSelectionMarkers,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        id++;
        CHANNEL.registerMessage(id++, ImportRequestPayload.class, ImportRequestPayload::encode, ImportRequestPayload::decode,
                BuildEditNetworking::handleImportRequest, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, UploadBeginPayload.class, UploadBeginPayload::encode, UploadBeginPayload::decode,
                BuildEditNetworking::handleUploadBegin, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, UploadChunkPayload.class, UploadChunkPayload::encode, UploadChunkPayload::decode,
                BuildEditNetworking::handleUploadChunk, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, UploadFinishPayload.class, UploadFinishPayload::encode, UploadFinishPayload::decode,
                BuildEditNetworking::handleUploadFinish, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, UploadCancelPayload.class, UploadCancelPayload::encode, UploadCancelPayload::decode,
                BuildEditNetworking::handleUploadCancel, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id, UploadStatusPayload.class, UploadStatusPayload::encode, UploadStatusPayload::decode,
                BuildEditNetworking::handleUploadStatus, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        id++;
        CHANNEL.registerMessage(id++, SchematicRemovePayload.class, SchematicRemovePayload::encode,
                SchematicRemovePayload::decode, BuildEditNetworking::handleSchematicRemove,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SchematicRemoveStatusPayload.class, SchematicRemoveStatusPayload::encode,
                SchematicRemoveStatusPayload::decode, BuildEditNetworking::handleSchematicRemoveStatus,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SchematicManifestRequestPayload.class, SchematicManifestRequestPayload::encode,
                SchematicManifestRequestPayload::decode, BuildEditNetworking::handleSchematicManifestRequest,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id, SchematicManifestPayload.class, SchematicManifestPayload::encode,
                SchematicManifestPayload::decode, BuildEditNetworking::handleSchematicManifest,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        id++;
        CHANNEL.registerMessage(id++, SavedSchematicStartPayload.class, SavedSchematicStartPayload::encode,
                SavedSchematicStartPayload::decode, BuildEditNetworking::handleSavedSchematicStart,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SavedSchematicChunkPayload.class, SavedSchematicChunkPayload::encode,
                SavedSchematicChunkPayload::decode, BuildEditNetworking::handleSavedSchematicChunk,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SavedSchematicFinishPayload.class, SavedSchematicFinishPayload::encode,
                SavedSchematicFinishPayload::decode, BuildEditNetworking::handleSavedSchematicFinish,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, WorldEditProgressPayload.class, WorldEditProgressPayload::encode,
                WorldEditProgressPayload::decode, BuildEditNetworking::handleWorldEditProgress,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MaterialListPayload.class, MaterialListPayload::encode,
                MaterialListPayload::decode, BuildEditNetworking::handleMaterialList,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, StyleSwapOpenPayload.class, StyleSwapOpenPayload::encode,
                StyleSwapOpenPayload::decode, BuildEditNetworking::handleStyleSwapOpen,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, StyleSwapAnalysisPayload.class, StyleSwapAnalysisPayload::encode,
                StyleSwapAnalysisPayload::decode, BuildEditNetworking::handleStyleSwapAnalysis,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, StyleSwapRequestPayload.class, StyleSwapRequestPayload::encode,
                StyleSwapRequestPayload::decode, BuildEditNetworking::handleStyleSwapRequest,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SchematicMissingBlocksPayload.class, SchematicMissingBlocksPayload::encode,
                SchematicMissingBlocksPayload::decode, BuildEditNetworking::handleMissingBlocks,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SchematicMissingChoicePayload.class, SchematicMissingChoicePayload::encode,
                SchematicMissingChoicePayload::decode, BuildEditNetworking::handleMissingBlockChoice,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id, CollapseEffectPayload.class, CollapseEffectPayload::encode,
                CollapseEffectPayload::decode, BuildEditNetworking::handleCollapseEffect,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview) {
        sendPreview(player, preview, PreviewOperationInfo.SCHEMATIC, true);
    }

    public static void sendMaterialList(ServerPlayer player, MaterialListPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendStyleSwapOpen(ServerPlayer player, StyleSwapOpenPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendStyleSwapAnalysis(ServerPlayer player, StyleSwapAnalysisPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendStyleSwapRequest(StyleSwapRequestPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    public static void sendMissingBlocks(ServerPlayer player, SchematicMissingBlocksPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendMissingBlockChoice(java.util.UUID requestId, boolean deleteBlocks) {
        CHANNEL.sendToServer(new SchematicMissingChoicePayload(requestId, deleteBlocks));
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview, boolean includeBlocks) {
        sendPreview(player, preview, PreviewOperationInfo.SCHEMATIC, includeBlocks);
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview, PreviewOperationInfo operation,
                                   boolean includeBlocks) {
        Dimensions size = previewBoundsSize(preview);
        PreviewSelection selection = includeBlocks ? previewBlocks(preview) : PreviewSelection.reuse(preview.mode());
        SchematicDebugInfo debugInfo = preview.schematic().debugInfo();
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PreviewStartPayload(
                preview.id(),
                preview.schematic().name(),
                operation.type(),
                operation.routeLength(),
                operation.averageWidth(),
                operation.maxDepth(),
                preview.anchor(),
                size,
                preview.schematic().size(),
                preview.placementBlockCount(),
                selection.blocks().size(),
                selection.mode(),
                preview.selectedLayer(),
                preview.transform().rotation(),
                preview.transform().mirrorX(),
                preview.transform().mirrorZ(),
                debugInfo.minecraftStructureNbt(),
                debugInfo.nbtSize(),
                debugInfo.paletteCount(),
                debugInfo.rawBlockCount(),
                debugInfo.nonAirBlockCount(),
                selection.duplicateBlocks() + debugInfo.duplicateBlockCount(),
                debugInfo.skippedInvalidBlocks()
        ));

        for (int start = 0; start < selection.blocks().size(); start += PREVIEW_BLOCKS_PER_PACKET) {
            int end = Math.min(start + PREVIEW_BLOCKS_PER_PACKET, selection.blocks().size());
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new PreviewChunkPayload(preview.id(), new ArrayList<>(selection.blocks().subList(start, end))));
        }

        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PreviewCompletePayload(preview.id()));
    }

    private static Dimensions previewBoundsSize(SchematicPreview preview) {
        return preview.transformedSize();
    }

    private static PreviewSelection previewBlocks(SchematicPreview preview) {
        List<SchematicBlock> sourceBlocks = preview.schematic().blocks();
        List<SchematicBlock> solidBlocks = new ArrayList<>(sourceBlocks.size());
        boolean minecraftStructureNbt = preview.schematic().debugInfo().minecraftStructureNbt();
        int nonAirBlocks = 0;
        for (SchematicBlock block : sourceBlocks) {
            if (!block.state().isAir()) {
                nonAirBlocks++;
                solidBlocks.add(block);
            }
        }

        if (nonAirBlocks <= 0) {
            return new PreviewSelection(PreviewMode.OUTLINE_ONLY, List.of(), 0);
        }

        int fullPreviewLimit = minecraftStructureNbt
                ? Math.max(BuildEditConfig.previewMaxRenderedBlocks(), NBT_FULL_PREVIEW_BLOCKS)
                : BuildEditConfig.previewMaxRenderedBlocks();
        if (nonAirBlocks <= fullPreviewLimit) {
            return PreviewSelection.of(PreviewMode.FULL, toPreviewBlocks(solidBlocks));
        }

        if (nonAirBlocks <= BuildEditConfig.shellPreviewMaxBlocks()) {
            PreviewSelection shell = PreviewSelection.of(PreviewMode.SHELL,
                    shellPreviewBlocks(solidBlocks, !minecraftStructureNbt));
            if (!shell.blocks().isEmpty()) {
                return shell;
            }
        }

        PreviewSelection sampled = PreviewSelection.of(PreviewMode.SAMPLE,
                samplePreviewBlocks(solidBlocks, !minecraftStructureNbt));
        if (!sampled.blocks().isEmpty()) {
            return sampled;
        }
        return new PreviewSelection(PreviewMode.OUTLINE_ONLY, List.of(), 0);
    }

    private static List<PreviewBlock> shellPreviewBlocks(List<SchematicBlock> solidBlocks, boolean includeGuideBlocks) {
        Set<Long> occupied = new HashSet<>(solidBlocks.size() * 2);
        for (SchematicBlock block : solidBlocks) {
            occupied.add(pack(block.getX(), block.getY(), block.getZ()));
        }

        List<PreviewBlock> shell = new ArrayList<>();
        Set<Long> emitted = new HashSet<>();
        for (SchematicBlock block : solidBlocks) {
            if (isExposed(block, occupied) || includeGuideBlocks && isStrongGuideBlock(block)) {
                long packed = pack(block.getX(), block.getY(), block.getZ());
                if (emitted.add(packed)) {
                    shell.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state(), block.blockEntityTag()));
                }
            }
        }
        return shell;
    }

    private static List<PreviewBlock> samplePreviewBlocks(List<SchematicBlock> solidBlocks, boolean includeGuideBlocks) {
        int step = Math.max(2, (int) Math.ceil(Math.cbrt((double) solidBlocks.size() / SAMPLE_TARGET_BLOCKS)));
        List<PreviewBlock> sampled = new ArrayList<>(Math.min(SAMPLE_TARGET_BLOCKS, solidBlocks.size()));
        Set<Long> emitted = new HashSet<>();
        for (SchematicBlock block : solidBlocks) {
            if (includeGuideBlocks && isStrongGuideBlock(block)
                    || (Math.floorMod(block.getX(), step) == 0
                    && Math.floorMod(block.getY(), step) == 0
                    && Math.floorMod(block.getZ(), step) == 0)) {
                long packed = pack(block.getX(), block.getY(), block.getZ());
                if (emitted.add(packed)) {
                    sampled.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state(), block.blockEntityTag()));
                }
            }
        }
        return sampled;
    }

    private static List<PreviewBlock> toPreviewBlocks(List<SchematicBlock> solidBlocks) {
        List<PreviewBlock> blocks = new ArrayList<>(solidBlocks.size());
        Set<Long> emitted = new HashSet<>(solidBlocks.size() * 2);
        for (SchematicBlock block : solidBlocks) {
            long packed = pack(block.getX(), block.getY(), block.getZ());
            if (emitted.add(packed)) {
                blocks.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state(), block.blockEntityTag()));
            }
        }
        return blocks;
    }

    private static boolean isExposed(SchematicBlock block, Set<Long> occupied) {
        return !occupied.contains(pack(block.getX() - 1, block.getY(), block.getZ()))
                || !occupied.contains(pack(block.getX() + 1, block.getY(), block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY() - 1, block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY() + 1, block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY(), block.getZ() - 1))
                || !occupied.contains(pack(block.getX(), block.getY(), block.getZ() + 1));
    }

    private static boolean isStrongGuideBlock(SchematicBlock block) {
        return Math.floorMod(block.getX(), 16) == 0
                && Math.floorMod(block.getZ(), 16) == 0
                && Math.floorMod(block.getY(), 8) == 0;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private record PreviewSelection(PreviewMode mode, List<PreviewBlock> blocks, int duplicateBlocks) {
        private static PreviewSelection of(PreviewMode mode, List<PreviewBlock> blocks) {
            Set<Long> seen = new HashSet<>(blocks.size() * 2);
            List<PreviewBlock> deduped = new ArrayList<>(blocks.size());
            int duplicates = 0;
            for (PreviewBlock block : blocks) {
                long packed = pack(block.getX(), block.getY(), block.getZ());
                if (seen.add(packed)) {
                    deduped.add(block);
                } else {
                    duplicates++;
                }
            }
            return new PreviewSelection(mode, deduped, duplicates);
        }

        private static PreviewSelection reuse(PreviewMode mode) {
            PreviewMode retainedMode = mode == PreviewMode.FULL || mode == PreviewMode.SHELL || mode == PreviewMode.SAMPLE
                    ? mode
                    : PreviewMode.OUTLINE_ONLY;
            return new PreviewSelection(retainedMode, List.of(), 0);
        }
    }

    public static void clearPreview(ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PreviewClearPayload());
    }

    public static void sendSelectionMarkers(ServerPlayer player, BlockPos pos1, BlockPos pos2) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SelectionMarkersPayload(pos1, pos2));
    }

    public static void sendControl(PreviewControlPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    public static void openRoadSettings(ServerPlayer player, ResourceLocation roadBlockId, long seed) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RoadSettingsOpenPayload(roadBlockId, seed));
    }

    public static void openCityRoadDesigner(ServerPlayer player, long seed) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CityRoadOpenPayload(seed));
    }

    public static void submitCityRoad(CityRoadSubmitPayload payload) {
        CHANNEL.sendToServer(payload);
    }
    public static void openCliffDesigner(ServerPlayer player,long seed){CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new CliffOpenPayload(seed));}
    public static void submitCliff(CliffSubmitPayload payload){CHANNEL.sendToServer(payload);}
    public static void openNatureDesigner(ServerPlayer player, com.smartstreamlabs.buildedit.forest.ForestSelection selection, long seed) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new NatureOpenPayload(selection.width(), selection.height(), selection.depth(), seed));
    }
    public static void submitNature(NatureSubmitPayload payload) { CHANNEL.sendToServer(payload); }

    public static void openBuildEditFolder(ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new OpenBuildEditFolderPayload());
    }

    public static void requestLocalImport(ServerPlayer player, String requestedFile) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ImportRequestPayload(requestedFile));
    }
    public static void beginUpload(UploadBeginPayload payload) { CHANNEL.sendToServer(payload); }
    public static void sendUploadChunk(UploadChunkPayload payload) { CHANNEL.sendToServer(payload); }
    public static void finishUpload(UploadFinishPayload payload) { CHANNEL.sendToServer(payload); }
    public static void cancelUpload(UploadCancelPayload payload) { CHANNEL.sendToServer(payload); }
    public static void removeSchematic(SchematicRemovePayload payload) { CHANNEL.sendToServer(payload); }
    public static void requestSchematicManifest() { CHANNEL.sendToServer(new SchematicManifestRequestPayload()); }
    public static void deliverSavedSchematic(ServerPlayer player, String fileName, BuildEditFileType type,
                                             java.nio.file.Path source) throws BuildEditException {
        BuildEdit.SAVED_SCHEMATIC_DELIVERIES.enqueue(player, fileName, type, source);
    }
    public static void sendSavedSchematicStart(ServerPlayer player, SavedSchematicStartPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }
    public static void sendSavedSchematicChunk(ServerPlayer player, SavedSchematicChunkPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }
    public static void sendSavedSchematicFinish(ServerPlayer player, SavedSchematicFinishPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }
    public static void sendWorldEditProgress(ServerPlayer player, WorldEditProgressPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }
    public static void sendCollapseEffect(net.minecraft.server.level.ServerLevel level, CollapseEffectPayload payload) {
        BlockPos pos = payload.origin();
        double radius = BuildEditConfig.collapseEffectDistance();
        CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, radius, level.dimension())), payload);
    }
    private static void uploadStatus(ServerPlayer player, UploadStatusPayload payload) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload); }
    private static void schematicRemoveStatus(ServerPlayer player, SchematicRemoveStatusPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void requestConfigSnapshot() {
        CHANNEL.sendToServer(new ConfigSnapshotRequestPayload());
    }

    public static void submitConfigChanges(Map<String, String> changes) {
        CHANNEL.sendToServer(new ConfigUpdatePayload(new LinkedHashMap<>(changes)));
    }

    public static void submitRoadSettings(RoadSettingsSubmitPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    private static void handlePreviewStart(PreviewStartPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientPreviewState.begin(payload));
        context.setPacketHandled(true);
    }

    private static void handlePreviewChunk(PreviewChunkPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientPreviewState.accept(payload));
        context.setPacketHandled(true);
    }

    private static void handlePreviewComplete(PreviewCompletePayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientPreviewState.complete(payload));
        context.setPacketHandled(true);
    }

    private static void handlePreviewClear(PreviewClearPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(ClientPreviewState::clear);
        context.setPacketHandled(true);
    }

    private static void handleSelectionMarkers(SelectionMarkersPayload payload,
                                               Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientSelectionMarkers.accept(payload));
        context.setPacketHandled(true);
    }

    private static void handleRoadSettingsOpen(RoadSettingsOpenPayload payload,
                                               Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.road.RoadSettingsScreen.open(payload));
        context.setPacketHandled(true);
    }

    private static void handleCityRoadOpen(CityRoadOpenPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.cityroad.CityRoadDesignerScreen.open(payload));
        context.setPacketHandled(true);
    }
    private static void handleNatureOpen(NatureOpenPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.nature.NatureTakeoverScreen.open(payload));
        context.setPacketHandled(true);
    }
    private static void handleCliffOpen(CliffOpenPayload payload,Supplier<NetworkEvent.Context> c){NetworkEvent.Context x=c.get();x.enqueueWork(()->com.smartstreamlabs.buildedit.client.cliff.CliffDesignerScreen.open(payload));x.setPacketHandled(true);}

    private static void handleOpenBuildEditFolder(OpenBuildEditFolderPayload payload,
                                                   Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(com.smartstreamlabs.buildedit.client.folder.BuildEditFolderOpener::open);
        context.setPacketHandled(true);
    }

    private static void handleImportRequest(ImportRequestPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager.requestImport(payload.requestedFile()));
        context.setPacketHandled(true);
    }

    private static void handleUploadBegin(UploadBeginPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) return;
            try {
                var result = BuildEdit.UPLOADS.begin(player, payload.id(), payload.fileName(), payload.type(), payload.bytes(), payload.sha256(), player.server.getTickCount());
                uploadStatus(player, new UploadStatusPayload(payload.id(), result.accepted(), result.alreadyPresent(),
                        result.accepted(), result.alreadyPresent() ? payload.fileName() + " is already imported." : "Upload accepted."));
            } catch (Exception exception) { uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); }
        });
        context.setPacketHandled(true);
    }

    private static void handleUploadChunk(UploadChunkPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> { ServerPlayer player = context.getSender(); if (player == null) return; try { BuildEdit.UPLOADS.chunk(player, payload.id(), payload.data(), player.server.getTickCount()); } catch (Exception exception) { BuildEdit.UPLOADS.cancel(player.getUUID()); uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); } });
        context.setPacketHandled(true);
    }

    private static void handleUploadFinish(UploadFinishPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> { ServerPlayer player = context.getSender(); if (player == null) return; try { String fileName = BuildEdit.UPLOADS.finish(player, payload.id(), player.server.getTickCount()); uploadStatus(player, new UploadStatusPayload(payload.id(), true, false, false, "Imported " + fileName + " successfully.")); } catch (Exception exception) { uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); } });
        context.setPacketHandled(true);
    }

    private static void handleUploadCancel(UploadCancelPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) {
                return;
            }
            if (BuildEdit.UPLOADS.cancel(player, payload.id())) {
                uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, "Upload cancelled."));
            }
        });
        context.setPacketHandled(true);
    }

    private static void handleUploadStatus(UploadStatusPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            if (payload.readyForData()) com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleStatus(payload);
            else com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleFinished(payload);
        });
        context.setPacketHandled(true);
    }

    private static void handleSchematicRemove(SchematicRemovePayload payload,
                                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) {
                return;
            }
            try {
                int removed = PrivateLibraryService.INSTANCE.removeLocallyManagedFile(player, payload.type(),
                        payload.fileName());
                String message = removed > 0 ? "Removed " + payload.fileName() + "."
                        : payload.fileName() + " was already absent.";
                schematicRemoveStatus(player, new SchematicRemoveStatusPayload(payload.type(), payload.fileName(),
                        true, removed > 0, message));
            } catch (Exception exception) {
                schematicRemoveStatus(player, new SchematicRemoveStatusPayload(payload.type(), payload.fileName(),
                        false, false, exception.getMessage()));
            }
        });
        context.setPacketHandled(true);
    }

    private static void handleSchematicRemoveStatus(SchematicRemoveStatusPayload payload,
                                                    Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager
                .handleRemovalStatus(payload));
        context.setPacketHandled(true);
    }

    private static void handleSchematicManifestRequest(SchematicManifestRequestPayload payload,
                                                       Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) {
                return;
            }
            List<SchematicManifestPayload.Entry> entries = PrivateLibraryService.INSTANCE.manifest(player).stream()
                    .map(entry -> new SchematicManifestPayload.Entry(entry.fileName(), entry.type(), entry.sha256()))
                    .toList();
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SchematicManifestPayload(entries));
        });
        context.setPacketHandled(true);
    }

    private static void handleSchematicManifest(SchematicManifestPayload payload,
                                                Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleManifest(payload));
        context.setPacketHandled(true);
    }

    private static void handleSavedSchematicStart(SavedSchematicStartPayload payload,
                                                  Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.begin(payload));
        context.setPacketHandled(true);
    }

    private static void handleSavedSchematicChunk(SavedSchematicChunkPayload payload,
                                                  Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.chunk(payload));
        context.setPacketHandled(true);
    }

    private static void handleSavedSchematicFinish(SavedSchematicFinishPayload payload,
                                                   Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.finish(payload));
        context.setPacketHandled(true);
    }

    private static void handleWorldEditProgress(WorldEditProgressPayload payload,
                                                Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.render.WorldEditProgressHud.update(payload));
        context.setPacketHandled(true);
    }

    private static void handleMaterialList(MaterialListPayload payload,
                                           Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.material.MaterialListScreen.open(payload));
        context.setPacketHandled(true);
    }

    private static void handleStyleSwapOpen(StyleSwapOpenPayload payload,
                                            Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context=contextSupplier.get();
        context.enqueueWork(()->com.smartstreamlabs.buildedit.client.styleswap.StyleSwapScreen.open(payload));
        context.setPacketHandled(true);
    }

    private static void handleStyleSwapAnalysis(StyleSwapAnalysisPayload payload,
                                                Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context=contextSupplier.get();
        context.enqueueWork(()->com.smartstreamlabs.buildedit.client.styleswap.StyleSwapScreen.analysis(payload));
        context.setPacketHandled(true);
    }

    private static void handleStyleSwapRequest(StyleSwapRequestPayload payload,
                                               Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context=contextSupplier.get();
        context.enqueueWork(()->{
            Player sender=context.getSender(); if(!(sender instanceof ServerPlayer player))return;
            if(BuildEditConfig.operatorOnly()&&!player.hasPermissions(2)){player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to use Style Swap.").withStyle(ChatFormatting.RED),false);return;}
            try{BuildEdit.STYLE_SWAPS.request(player,payload);}catch(Exception exception){player.displayClientMessage(Component.literal("BuildEdit: "+exception.getMessage()).withStyle(ChatFormatting.RED),false);}
        });
        context.setPacketHandled(true);
    }

    private static void handleMissingBlocks(SchematicMissingBlocksPayload payload,
                                            Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.schematic.SchematicMissingBlocksScreen.open(payload));
        context.setPacketHandled(true);
    }

    private static void handleMissingBlockChoice(SchematicMissingChoicePayload payload,
                                                 Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player != null) BuildEdit.SCHEMATIC_LOADS.choose(player, payload.requestId(), payload.deleteBlocks());
        });
        context.setPacketHandled(true);
    }

    private static void handleCollapseEffect(CollapseEffectPayload payload,
                                             Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.render.ClientCollapseEffects.accept(payload));
        context.setPacketHandled(true);
    }

    private static void handleConfigSnapshotRequest(ConfigSnapshotRequestPayload payload,
                                                    Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (sender instanceof ServerPlayer player) {
                sendConfigSnapshot(player, canEditServerConfig(player), "");
            }
        });
        context.setPacketHandled(true);
    }

    private static void handleConfigSnapshot(ConfigSnapshotPayload payload,
                                             Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.config.BuildEditConfigurationScreen.acceptSnapshot(payload));
        context.setPacketHandled(true);
    }

    private static void handleConfigUpdate(ConfigUpdatePayload payload,
                                           Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (!(sender instanceof ServerPlayer player)) {
                return;
            }
            if (!canEditServerConfig(player)) {
                sendConfigSnapshot(player, false, "Server settings are controlled by the server.");
                return;
            }
            try {
                BuildEditConfig.applySerializedChanges(payload.changes());
                sendConfigSnapshot(player, canEditServerConfig(player), "Configuration saved.");
            } catch (IllegalArgumentException exception) {
                sendConfigSnapshot(player, canEditServerConfig(player), exception.getMessage());
            }
        });
        context.setPacketHandled(true);
    }

    private static boolean canEditServerConfig(ServerPlayer player) {
        return !BuildEditConfig.operatorOnly() || player.hasPermissions(2);
    }

    private static void sendConfigSnapshot(ServerPlayer player, boolean editable, String status) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new ConfigSnapshotPayload(editable, status, BuildEditConfig.serializedValues()));
    }

    private static void handleRoadSettingsSubmit(RoadSettingsSubmitPayload payload,
                                                 Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (!(sender instanceof ServerPlayer player)) {
                return;
            }
            if (BuildEditConfig.operatorOnly() && !player.hasPermissions(2)) {
                player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to generate roads.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.displayClientMessage(Component.literal("BuildEdit: Hold an axe to generate a road preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                RoadPlan plan = BuildEdit.ROADS.preview(player, payload.settings());
                player.displayClientMessage(Component.literal("BuildEdit: Road preview generated: "
                                + plan.roadBlocks() + " road, " + plan.sidewalkBlocks() + " sidewalk, "
                                + plan.supportBlocks() + " support blocks. Use //buildedit confirm to start.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.displayClientMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), false);
            }
        });
        context.setPacketHandled(true);
    }

    private static void handleCityRoadSubmit(CityRoadSubmitPayload payload,
                                             Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (!(sender instanceof ServerPlayer player)) return;
            if (BuildEditConfig.operatorOnly() && !player.hasPermissions(2)) {
                player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to generate CityRoad previews.").withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.displayClientMessage(Component.literal("BuildEdit: Hold an axe to generate a CityRoad preview.").withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                com.smartstreamlabs.buildedit.cityroad.CityRoadPlan plan = BuildEdit.CITY_ROADS.preview(player, payload.settings());
                player.displayClientMessage(Component.literal("BuildEdit: CityRoad preview generated: " + plan.changedBlocks() + " blocks" + (plan.roundabout() ? ", roundabout" : "") + ". Use //buildedit confirm to start.").withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.displayClientMessage(Component.literal("BuildEdit: " + exception.getMessage()).withStyle(ChatFormatting.RED), false);
            }
        });
        context.setPacketHandled(true);
    }
    private static void handleCliffSubmit(CliffSubmitPayload payload,Supplier<NetworkEvent.Context> c){NetworkEvent.Context x=c.get();x.enqueueWork(()->{Player sender=x.getSender();if(!(sender instanceof ServerPlayer player))return;if(BuildEditConfig.operatorOnly()&&!player.hasPermissions(2)){player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to generate cliffs.").withStyle(ChatFormatting.RED),false);return;}if(!BuildEditItems.isHeldBy(player)){player.displayClientMessage(Component.literal("BuildEdit: Hold an axe to generate a cliff preview.").withStyle(ChatFormatting.RED),false);return;}try{com.smartstreamlabs.buildedit.cliff.CliffPlan p=BuildEdit.CLIFFS.preview(player,payload.settings());player.displayClientMessage(Component.literal("BuildEdit: Cliff preview generated: "+p.changedBlocks()+" blocks. Use //buildedit confirm to start.").withStyle(ChatFormatting.GREEN),false);}catch(Exception e){player.displayClientMessage(Component.literal("BuildEdit: "+e.getMessage()).withStyle(ChatFormatting.RED),false);}});x.setPacketHandled(true);}
    private static void handleNatureSubmit(NatureSubmitPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (!(sender instanceof ServerPlayer player)) return;
            if (BuildEditConfig.operatorOnly() && !player.hasPermissions(2)) {
                player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to use Nature Takeover.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.displayClientMessage(Component.literal("BuildEdit: Hold an axe to generate a Nature preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                com.smartstreamlabs.buildedit.nature.NaturePlan plan = BuildEdit.NATURE.preview(player, payload.settings());
                player.displayClientMessage(Component.literal("BuildEdit: Nature preview: " + plan.changed()
                                + " total | Aged/Moss " + plan.mossChanges() + " | Soil " + plan.soilChanges()
                                + " | Plants " + plan.vegetationChanges() + " | Bushes " + plan.bushChanges()
                                + " | Vines " + plan.vineChanges() + " | Trees " + plan.treeCount()
                                + " (" + plan.treeChanges() + " blocks) | Damage " + plan.damageChanges()
                                + " | Rubble " + plan.rubbleChanges() + ". Use //buildedit confirm.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.displayClientMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), false);
            }
        });
        context.setPacketHandled(true);
    }

    private static void handlePreviewControl(PreviewControlPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            Player sender = context.getSender();
            if (!(sender instanceof ServerPlayer player)) {
                return;
            }
            if (BuildEditConfig.operatorOnly() && !player.hasPermissions(2)) {
                player.displayClientMessage(Component.literal("BuildEdit: You do not have permission to use preview controls.")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            if (payload.action() != PreviewControlAction.CANCEL && payload.action() != PreviewControlAction.UNDO_LAST
                    && !BuildEditItems.isHeldBy(player)) {
                player.displayClientMessage(Component.literal("BuildEdit: Hold an axe to use preview controls.")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }

            try {
                switch (payload.action()) {
                    case MOVE_DELTA -> {
                        if (payload.getX() == 0 && payload.getY() == 0 && payload.getZ() == 0) {
                            return;
                        }
                        if (BuildEdit.RIVERS.isActive(player)) {
                            BuildEdit.RIVERS.moveBy(player, payload.getX(), payload.getY(), payload.getZ());
                        } else {
                            BuildEdit.PREVIEWS.moveBy(player, payload.getX(), payload.getY(), payload.getZ());
                        }
                    }
                    case MOVE_HORIZONTAL -> {
                        if (payload.getX() == 0 && payload.getZ() == 0) {
                            return;
                        }
                        if (BuildEdit.RIVERS.isActive(player)) {
                            BuildEdit.RIVERS.moveBy(player, payload.getX(), 0, payload.getZ());
                        } else {
                            BuildEdit.PREVIEWS.moveBy(player, payload.getX(), 0, payload.getZ());
                        }
                    }
                    case ROTATE_90 -> {
                        SchematicPreview preview = BuildEdit.RIVERS.isActive(player)
                                ? BuildEdit.RIVERS.rotate(player) : BuildEdit.PREVIEWS.rotate(player, 90);
                        player.displayClientMessage(Component.literal("BuildEdit: Preview rotation is now "
                                + preview.transform().rotation() + " degrees.").withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_X -> {
                        if (BuildEdit.RIVERS.isActive(player)) BuildEdit.RIVERS.mirror(player, "x");
                        else BuildEdit.PREVIEWS.mirror(player, "x");
                        player.displayClientMessage(Component.literal("BuildEdit: Preview mirrored on X axis.")
                                .withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_Z -> {
                        if (BuildEdit.RIVERS.isActive(player)) BuildEdit.RIVERS.mirror(player, "z");
                        else BuildEdit.PREVIEWS.mirror(player, "z");
                        player.displayClientMessage(Component.literal("BuildEdit: Preview mirrored on Z axis.")
                                .withStyle(ChatFormatting.AQUA), true);
                    }
                    case CONFIRM -> {
                        SchematicPreview preview = BuildEdit.PREVIEWS.get(player)
                                .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
                        BuildEdit.startPlacement(player, preview.id());
                    }
                    case CANCEL -> {
                        BuildEdit.RIVERS.cancel(player);
                        boolean cancelledPreview = BuildEdit.PREVIEWS.cancel(player);
                        boolean cancelledBuild = !cancelledPreview && BuildEdit.SCHEDULER.cancel(player);
                        if (!cancelledPreview && !cancelledBuild) {
                            throw new BuildEditException("There is no active preview or build to cancel.");
                        }
                    }
                    case UNDO_LAST -> {
                        BuildEdit.SCHEDULER.undo(player);
                        player.displayClientMessage(Component.literal("BuildEdit: Undo Last started.")
                                .withStyle(ChatFormatting.GREEN), true);
                    }
                }
            } catch (Exception exception) {
                player.displayClientMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), true);
            }
        });
        context.setPacketHandled(true);
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}

