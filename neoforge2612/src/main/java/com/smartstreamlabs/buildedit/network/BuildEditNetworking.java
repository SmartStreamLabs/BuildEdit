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
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BuildEditNetworking {
    private static final int PREVIEW_BLOCKS_PER_PACKET = 1_536;
    private static final int SAMPLE_TARGET_BLOCKS = 32_000;
    private static final int NBT_FULL_PREVIEW_BLOCKS = 1_000_000;
    private static final String PROTOCOL_VERSION = "18";

    private BuildEditNetworking() {
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(BuildEdit.MOD_ID).versioned(PROTOCOL_VERSION);
        registrar.playToClient(LegacyPacketCodec.Clientbound.TYPE,
                LegacyPacketCodec.Clientbound.STREAM_CODEC, BuildEditNetworking::handleClientbound);
        registrar.playToServer(LegacyPacketCodec.Serverbound.TYPE,
                LegacyPacketCodec.Serverbound.STREAM_CODEC, BuildEditNetworking::handleServerbound);
    }

    private static void sendToPlayer(ServerPlayer player, Object message) {
        PacketDistributor.sendToPlayer(player, new LegacyPacketCodec.Clientbound(message));
    }

    private static void sendToServer(Object message) {
        ClientPacketDistributor.sendToServer(new LegacyPacketCodec.Serverbound(message));
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview) {
        sendPreview(player, preview, PreviewOperationInfo.SCHEMATIC, true);
    }

    public static void sendMaterialList(ServerPlayer player, MaterialListPayload payload) {
        sendToPlayer(player, payload);
    }

    public static void sendStyleSwapOpen(ServerPlayer player, StyleSwapOpenPayload payload) {
        sendToPlayer(player, payload);
    }

    public static void sendStyleSwapAnalysis(ServerPlayer player, StyleSwapAnalysisPayload payload) {
        sendToPlayer(player, payload);
    }

    public static void sendStyleSwapRequest(StyleSwapRequestPayload payload) {
        sendToServer(payload);
    }

    public static void sendMissingBlocks(ServerPlayer player, SchematicMissingBlocksPayload payload) {
        sendToPlayer(player, payload);
    }

    public static void sendMissingBlockChoice(java.util.UUID requestId, boolean deleteBlocks) {
        sendToServer(new SchematicMissingChoicePayload(requestId, deleteBlocks));
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview, boolean includeBlocks) {
        sendPreview(player, preview, PreviewOperationInfo.SCHEMATIC, includeBlocks);
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview, PreviewOperationInfo operation,
                                   boolean includeBlocks) {
        Dimensions size = previewBoundsSize(preview);
        PreviewSelection selection = includeBlocks ? previewBlocks(preview) : PreviewSelection.reuse(preview.mode());
        SchematicDebugInfo debugInfo = preview.schematic().debugInfo();
        sendToPlayer(player, new PreviewStartPayload(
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
            sendToPlayer(player,
                    new PreviewChunkPayload(preview.id(), new ArrayList<>(selection.blocks().subList(start, end))));
        }

        sendToPlayer(player, new PreviewCompletePayload(preview.id()));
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
        sendToPlayer(player, new PreviewClearPayload());
    }

    public static void sendSelectionMarkers(ServerPlayer player, BlockPos pos1, BlockPos pos2) {
        sendToPlayer(player, new SelectionMarkersPayload(pos1, pos2));
    }

    public static void sendControl(PreviewControlPayload payload) {
        sendToServer(payload);
    }

    public static void openRoadSettings(ServerPlayer player, Identifier roadBlockId, long seed) {
        sendToPlayer(player, new RoadSettingsOpenPayload(roadBlockId, seed));
    }

    public static void openCityRoadDesigner(ServerPlayer player, long seed) {
        sendToPlayer(player, new CityRoadOpenPayload(seed));
    }

    public static void submitCityRoad(CityRoadSubmitPayload payload) {
        sendToServer(payload);
    }
    public static void openCliffDesigner(ServerPlayer player,long seed){sendToPlayer(player,new CliffOpenPayload(seed));}
    public static void submitCliff(CliffSubmitPayload payload){sendToServer(payload);}
    public static void openNatureDesigner(ServerPlayer player, com.smartstreamlabs.buildedit.forest.ForestSelection selection, long seed) {
        sendToPlayer(player,
                new NatureOpenPayload(selection.width(), selection.height(), selection.depth(), seed));
    }
    public static void submitNature(NatureSubmitPayload payload) { sendToServer(payload); }

    public static void openBuildEditFolder(ServerPlayer player) {
        sendToPlayer(player, new OpenBuildEditFolderPayload());
    }

    public static void requestLocalImport(ServerPlayer player, String requestedFile) {
        sendToPlayer(player, new ImportRequestPayload(requestedFile));
    }
    public static void beginUpload(UploadBeginPayload payload) { sendToServer(payload); }
    public static void sendUploadChunk(UploadChunkPayload payload) { sendToServer(payload); }
    public static void finishUpload(UploadFinishPayload payload) { sendToServer(payload); }
    public static void cancelUpload(UploadCancelPayload payload) { sendToServer(payload); }
    public static void removeSchematic(SchematicRemovePayload payload) { sendToServer(payload); }
    public static void requestSchematicManifest() { sendToServer(new SchematicManifestRequestPayload()); }
    public static void deliverSavedSchematic(ServerPlayer player, String fileName, BuildEditFileType type,
                                             java.nio.file.Path source) throws BuildEditException {
        BuildEdit.SAVED_SCHEMATIC_DELIVERIES.enqueue(player, fileName, type, source);
    }
    public static void sendSavedSchematicStart(ServerPlayer player, SavedSchematicStartPayload payload) {
        sendToPlayer(player, payload);
    }
    public static void sendSavedSchematicChunk(ServerPlayer player, SavedSchematicChunkPayload payload) {
        sendToPlayer(player, payload);
    }
    public static void sendSavedSchematicFinish(ServerPlayer player, SavedSchematicFinishPayload payload) {
        sendToPlayer(player, payload);
    }
    public static void sendWorldEditProgress(ServerPlayer player, WorldEditProgressPayload payload) {
        sendToPlayer(player, payload);
    }
    public static void sendCollapseEffect(net.minecraft.server.level.ServerLevel level, CollapseEffectPayload payload) {
        BlockPos pos = payload.origin();
        double radius = BuildEditConfig.collapseEffectDistance();
        PacketDistributor.sendToPlayersNear(level, null, pos.getX() + 0.5D, pos.getY() + 0.5D,
                pos.getZ() + 0.5D, radius, new LegacyPacketCodec.Clientbound(payload));
    }
    private static void uploadStatus(ServerPlayer player, UploadStatusPayload payload) { sendToPlayer(player, payload); }
    private static void schematicRemoveStatus(ServerPlayer player, SchematicRemoveStatusPayload payload) {
        sendToPlayer(player, payload);
    }

    public static void requestConfigSnapshot() {
        sendToServer(new ConfigSnapshotRequestPayload());
    }

    public static void submitConfigChanges(Map<String, String> changes) {
        sendToServer(new ConfigUpdatePayload(new LinkedHashMap<>(changes)));
    }

    public static void submitRoadSettings(RoadSettingsSubmitPayload payload) {
        sendToServer(payload);
    }

    private static void handleClientbound(LegacyPacketCodec.Clientbound packet, IPayloadContext context) {
        Object payload = packet.message();
        if (payload instanceof PreviewStartPayload value) handlePreviewStart(value, context);
        else if (payload instanceof PreviewChunkPayload value) handlePreviewChunk(value, context);
        else if (payload instanceof PreviewCompletePayload value) handlePreviewComplete(value, context);
        else if (payload instanceof PreviewClearPayload value) handlePreviewClear(value, context);
        else if (payload instanceof RoadSettingsOpenPayload value) handleRoadSettingsOpen(value, context);
        else if (payload instanceof CityRoadOpenPayload value) handleCityRoadOpen(value, context);
        else if (payload instanceof CliffOpenPayload value) handleCliffOpen(value, context);
        else if (payload instanceof NatureOpenPayload value) handleNatureOpen(value, context);
        else if (payload instanceof OpenBuildEditFolderPayload value) handleOpenBuildEditFolder(value, context);
        else if (payload instanceof ConfigSnapshotPayload value) handleConfigSnapshot(value, context);
        else if (payload instanceof SelectionMarkersPayload value) handleSelectionMarkers(value, context);
        else if (payload instanceof ImportRequestPayload value) handleImportRequest(value, context);
        else if (payload instanceof UploadStatusPayload value) handleUploadStatus(value, context);
        else if (payload instanceof SchematicRemoveStatusPayload value) handleSchematicRemoveStatus(value, context);
        else if (payload instanceof SchematicManifestPayload value) handleSchematicManifest(value, context);
        else if (payload instanceof SavedSchematicStartPayload value) handleSavedSchematicStart(value, context);
        else if (payload instanceof SavedSchematicChunkPayload value) handleSavedSchematicChunk(value, context);
        else if (payload instanceof SavedSchematicFinishPayload value) handleSavedSchematicFinish(value, context);
        else if (payload instanceof WorldEditProgressPayload value) handleWorldEditProgress(value, context);
        else if (payload instanceof MaterialListPayload value) handleMaterialList(value, context);
        else if (payload instanceof StyleSwapOpenPayload value) handleStyleSwapOpen(value, context);
        else if (payload instanceof StyleSwapAnalysisPayload value) handleStyleSwapAnalysis(value, context);
        else if (payload instanceof SchematicMissingBlocksPayload value) handleMissingBlocks(value, context);
        else if (payload instanceof CollapseEffectPayload value) handleCollapseEffect(value, context);
        else throw new IllegalArgumentException("Unsupported clientbound BuildEdit packet " + payload.getClass().getName());
    }

    private static void handleServerbound(LegacyPacketCodec.Serverbound packet, IPayloadContext context) {
        Object payload = packet.message();
        if (payload instanceof PreviewControlPayload value) handlePreviewControl(value, context);
        else if (payload instanceof RoadSettingsSubmitPayload value) handleRoadSettingsSubmit(value, context);
        else if (payload instanceof CityRoadSubmitPayload value) handleCityRoadSubmit(value, context);
        else if (payload instanceof CliffSubmitPayload value) handleCliffSubmit(value, context);
        else if (payload instanceof NatureSubmitPayload value) handleNatureSubmit(value, context);
        else if (payload instanceof ConfigSnapshotRequestPayload value) handleConfigSnapshotRequest(value, context);
        else if (payload instanceof ConfigUpdatePayload value) handleConfigUpdate(value, context);
        else if (payload instanceof UploadBeginPayload value) handleUploadBegin(value, context);
        else if (payload instanceof UploadChunkPayload value) handleUploadChunk(value, context);
        else if (payload instanceof UploadFinishPayload value) handleUploadFinish(value, context);
        else if (payload instanceof UploadCancelPayload value) handleUploadCancel(value, context);
        else if (payload instanceof SchematicRemovePayload value) handleSchematicRemove(value, context);
        else if (payload instanceof SchematicManifestRequestPayload value) handleSchematicManifestRequest(value, context);
        else if (payload instanceof StyleSwapRequestPayload value) handleStyleSwapRequest(value, context);
        else if (payload instanceof SchematicMissingChoicePayload value) handleMissingBlockChoice(value, context);
        else throw new IllegalArgumentException("Unsupported serverbound BuildEdit packet " + payload.getClass().getName());
    }

    private static void handlePreviewStart(PreviewStartPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> ClientPreviewState.begin(payload));
        
    }

    private static void handlePreviewChunk(PreviewChunkPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> ClientPreviewState.accept(payload));
        
    }

    private static void handlePreviewComplete(PreviewCompletePayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> ClientPreviewState.complete(payload));
        
    }

    private static void handlePreviewClear(PreviewClearPayload payload, IPayloadContext context) {
        
        context.enqueueWork(ClientPreviewState::clear);
        
    }

    private static void handleSelectionMarkers(SelectionMarkersPayload payload,
                                               IPayloadContext context) {
        
        context.enqueueWork(() -> ClientSelectionMarkers.accept(payload));
        
    }

    private static void handleRoadSettingsOpen(RoadSettingsOpenPayload payload,
                                               IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.road.RoadSettingsScreen.open(payload));
        
    }

    private static void handleCityRoadOpen(CityRoadOpenPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.cityroad.CityRoadDesignerScreen.open(payload));
        
    }
    private static void handleNatureOpen(NatureOpenPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.nature.NatureTakeoverScreen.open(payload));
        
    }
    private static void handleCliffOpen(CliffOpenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.cliff.CliffDesignerScreen.open(payload));
    }

    private static void handleOpenBuildEditFolder(OpenBuildEditFolderPayload payload,
                                                   IPayloadContext context) {
        
        context.enqueueWork(com.smartstreamlabs.buildedit.client.folder.BuildEditFolderOpener::open);
        
    }

    private static void handleImportRequest(ImportRequestPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager.requestImport(payload.requestedFile()));
        
    }

    private static void handleUploadBegin(UploadBeginPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (player == null) return;
            try {
                var result = BuildEdit.UPLOADS.begin(player, payload.id(), payload.fileName(), payload.type(), payload.bytes(), payload.sha256(), player.level().getServer().getTickCount());
                uploadStatus(player, new UploadStatusPayload(payload.id(), result.accepted(), result.alreadyPresent(),
                        result.accepted(), result.alreadyPresent() ? payload.fileName() + " is already imported." : "Upload accepted."));
            } catch (Exception exception) { uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); }
        });
        
    }

    private static void handleUploadChunk(UploadChunkPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> { ServerPlayer player = (ServerPlayer) context.player(); if (player == null) return; try { BuildEdit.UPLOADS.chunk(player, payload.id(), payload.data(), player.level().getServer().getTickCount()); } catch (Exception exception) { BuildEdit.UPLOADS.cancel(player.getUUID()); uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); } });
        
    }

    private static void handleUploadFinish(UploadFinishPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> { ServerPlayer player = (ServerPlayer) context.player(); if (player == null) return; try { String fileName = BuildEdit.UPLOADS.finish(player, payload.id(), player.level().getServer().getTickCount()); uploadStatus(player, new UploadStatusPayload(payload.id(), true, false, false, "Imported " + fileName + " successfully.")); } catch (Exception exception) { uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, exception.getMessage())); } });
        
    }

    private static void handleUploadCancel(UploadCancelPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (player == null) {
                return;
            }
            if (BuildEdit.UPLOADS.cancel(player, payload.id())) {
                uploadStatus(player, new UploadStatusPayload(payload.id(), false, false, false, "Upload cancelled."));
            }
        });
        
    }

    private static void handleUploadStatus(UploadStatusPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> {
            if (payload.readyForData()) com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleStatus(payload);
            else com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleFinished(payload);
        });
        
    }

    private static void handleSchematicRemove(SchematicRemovePayload payload,
                                              IPayloadContext context) {
        
        context.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) context.player();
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
        
    }

    private static void handleSchematicRemoveStatus(SchematicRemoveStatusPayload payload,
                                                    IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager
                .handleRemovalStatus(payload));
        
    }

    private static void handleSchematicManifestRequest(SchematicManifestRequestPayload payload,
                                                       IPayloadContext context) {
        
        context.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (player == null) {
                return;
            }
            List<SchematicManifestPayload.Entry> entries = PrivateLibraryService.INSTANCE.manifest(player).stream()
                    .map(entry -> new SchematicManifestPayload.Entry(entry.fileName(), entry.type(), entry.sha256()))
                    .toList();
            sendToPlayer(player, new SchematicManifestPayload(entries));
        });
        
    }

    private static void handleSchematicManifest(SchematicManifestPayload payload,
                                                IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientImportManager.handleManifest(payload));
        
    }

    private static void handleSavedSchematicStart(SavedSchematicStartPayload payload,
                                                  IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.begin(payload));
        
    }

    private static void handleSavedSchematicChunk(SavedSchematicChunkPayload payload,
                                                  IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.chunk(payload));
        
    }

    private static void handleSavedSchematicFinish(SavedSchematicFinishPayload payload,
                                                   IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver.finish(payload));
        
    }

    private static void handleWorldEditProgress(WorldEditProgressPayload payload,
                                                IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.render.WorldEditProgressHud.update(payload));
        
    }

    private static void handleMaterialList(MaterialListPayload payload,
                                           IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.material.MaterialListScreen.open(payload));
        
    }

    private static void handleStyleSwapOpen(StyleSwapOpenPayload payload,
                                            IPayloadContext context) {
        context.enqueueWork(()->com.smartstreamlabs.buildedit.client.styleswap.StyleSwapScreen.open(payload));
        
    }

    private static void handleStyleSwapAnalysis(StyleSwapAnalysisPayload payload,
                                                IPayloadContext context) {
        context.enqueueWork(()->com.smartstreamlabs.buildedit.client.styleswap.StyleSwapScreen.analysis(payload));
        
    }

    private static void handleStyleSwapRequest(StyleSwapRequestPayload payload,
                                               IPayloadContext context) {
        context.enqueueWork(()->{
            Player sender=context.player(); if(!(sender instanceof ServerPlayer player))return;
            if(BuildEditConfig.operatorOnly()&&!player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)){player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to use Style Swap.").withStyle(ChatFormatting.RED),false);return;}
            try{BuildEdit.STYLE_SWAPS.request(player,payload);}catch(Exception exception){player.sendSystemMessage(Component.literal("BuildEdit: "+exception.getMessage()).withStyle(ChatFormatting.RED),false);}
        });
        
    }

    private static void handleMissingBlocks(SchematicMissingBlocksPayload payload,
                                            IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.schematic.SchematicMissingBlocksScreen.open(payload));
        
    }

    private static void handleMissingBlockChoice(SchematicMissingChoicePayload payload,
                                                 IPayloadContext context) {
        
        context.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (player != null) BuildEdit.SCHEMATIC_LOADS.choose(player, payload.requestId(), payload.deleteBlocks());
        });
        
    }

    private static void handleCollapseEffect(CollapseEffectPayload payload,
                                             IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.render.ClientCollapseEffects.accept(payload));
        
    }

    private static void handleConfigSnapshotRequest(ConfigSnapshotRequestPayload payload,
                                                    IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (sender instanceof ServerPlayer player) {
                sendConfigSnapshot(player, canEditServerConfig(player), "");
            }
        });
        
    }

    private static void handleConfigSnapshot(ConfigSnapshotPayload payload,
                                             IPayloadContext context) {
        
        context.enqueueWork(() -> com.smartstreamlabs.buildedit.client.config.BuildEditConfigurationScreen.acceptSnapshot(payload));
        
    }

    private static void handleConfigUpdate(ConfigUpdatePayload payload,
                                           IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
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
        
    }

    private static boolean canEditServerConfig(ServerPlayer player) {
        return !BuildEditConfig.operatorOnly() || player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private static void sendConfigSnapshot(ServerPlayer player, boolean editable, String status) {
        sendToPlayer(player,
                new ConfigSnapshotPayload(editable, status, BuildEditConfig.serializedValues()));
    }

    private static void handleRoadSettingsSubmit(RoadSettingsSubmitPayload payload,
                                                 IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (!(sender instanceof ServerPlayer player)) {
                return;
            }
            if (BuildEditConfig.operatorOnly() && !player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to generate roads.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.sendSystemMessage(Component.literal("BuildEdit: Hold an axe to generate a road preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                RoadPlan plan = BuildEdit.ROADS.preview(player, payload.settings());
                player.sendSystemMessage(Component.literal("BuildEdit: Road preview generated: "
                                + plan.roadBlocks() + " road, " + plan.sidewalkBlocks() + " sidewalk, "
                                + plan.supportBlocks() + " support blocks. Use //buildedit confirm to start.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), false);
            }
        });
        
    }

    private static void handleCityRoadSubmit(CityRoadSubmitPayload payload,
                                             IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (!(sender instanceof ServerPlayer player)) return;
            if (BuildEditConfig.operatorOnly() && !player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to generate CityRoad previews.").withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.sendSystemMessage(Component.literal("BuildEdit: Hold an axe to generate a CityRoad preview.").withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                com.smartstreamlabs.buildedit.cityroad.CityRoadPlan plan = BuildEdit.CITY_ROADS.preview(player, payload.settings());
                player.sendSystemMessage(Component.literal("BuildEdit: CityRoad preview generated: " + plan.changedBlocks() + " blocks" + (plan.roundabout() ? ", roundabout" : "") + ". Use //buildedit confirm to start.").withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage()).withStyle(ChatFormatting.RED), false);
            }
        });
        
    }
    private static void handleCliffSubmit(CliffSubmitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (!(sender instanceof ServerPlayer player)) return;
            if (BuildEditConfig.operatorOnly() && !player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to generate cliffs.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.sendSystemMessage(Component.literal("BuildEdit: Hold an axe to generate a cliff preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                com.smartstreamlabs.buildedit.cliff.CliffPlan plan = BuildEdit.CLIFFS.preview(player, payload.settings());
                player.sendSystemMessage(Component.literal("BuildEdit: Cliff preview generated: "
                        + plan.changedBlocks() + " blocks. Use //buildedit confirm to start.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), false);
            }
        });
    }
    private static void handleNatureSubmit(NatureSubmitPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (!(sender instanceof ServerPlayer player)) return;
            if (BuildEditConfig.operatorOnly() && !player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to use Nature Takeover.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (!BuildEditItems.isHeldBy(player)) {
                player.sendSystemMessage(Component.literal("BuildEdit: Hold an axe to generate a Nature preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            try {
                com.smartstreamlabs.buildedit.nature.NaturePlan plan = BuildEdit.NATURE.preview(player, payload.settings());
                player.sendSystemMessage(Component.literal("BuildEdit: Nature preview: " + plan.changed()
                                + " total | Aged/Moss " + plan.mossChanges() + " | Soil " + plan.soilChanges()
                                + " | Plants " + plan.vegetationChanges() + " | Bushes " + plan.bushChanges()
                                + " | Vines " + plan.vineChanges() + " | Trees " + plan.treeCount()
                                + " (" + plan.treeChanges() + " blocks) | Damage " + plan.damageChanges()
                                + " | Rubble " + plan.rubbleChanges() + ". Use //buildedit confirm.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                player.sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), false);
            }
        });
        
    }

    private static void handlePreviewControl(PreviewControlPayload payload, IPayloadContext context) {
        
        context.enqueueWork(() -> {
            Player sender = context.player();
            if (!(sender instanceof ServerPlayer player)) {
                return;
            }
            if (BuildEditConfig.operatorOnly() && !player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(Component.literal("BuildEdit: You do not have permission to use preview controls.")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            if (payload.action() != PreviewControlAction.CANCEL && payload.action() != PreviewControlAction.UNDO_LAST
                    && !BuildEditItems.isHeldBy(player)) {
                player.sendSystemMessage(Component.literal("BuildEdit: Hold an axe to use preview controls.")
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
                        player.sendSystemMessage(Component.literal("BuildEdit: Preview rotation is now "
                                + preview.transform().rotation() + " degrees.").withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_X -> {
                        if (BuildEdit.RIVERS.isActive(player)) BuildEdit.RIVERS.mirror(player, "x");
                        else BuildEdit.PREVIEWS.mirror(player, "x");
                        player.sendSystemMessage(Component.literal("BuildEdit: Preview mirrored on X axis.")
                                .withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_Z -> {
                        if (BuildEdit.RIVERS.isActive(player)) BuildEdit.RIVERS.mirror(player, "z");
                        else BuildEdit.PREVIEWS.mirror(player, "z");
                        player.sendSystemMessage(Component.literal("BuildEdit: Preview mirrored on Z axis.")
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
                        player.sendSystemMessage(Component.literal("BuildEdit: Undo Last started.")
                                .withStyle(ChatFormatting.GREEN), true);
                    }
                }
            } catch (Exception exception) {
                player.sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), true);
            }
        });
        
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}

