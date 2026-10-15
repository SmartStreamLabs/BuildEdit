package com.smartstreamlabs.buildedit.network;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.build.BuildJob;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

public final class BuildEditNetworking {
    private static final int PREVIEW_BLOCKS_PER_PACKET = 1_536;
    private static final int SAMPLE_TARGET_BLOCKS = 32_000;
    private static final int NBT_FULL_PREVIEW_BLOCKS = 1_000_000;
    private static final String PROTOCOL_VERSION = "1";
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
        CHANNEL.registerMessage(id, PreviewControlPayload.class, PreviewControlPayload::encode, PreviewControlPayload::decode,
                BuildEditNetworking::handlePreviewControl, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview) {
        sendPreview(player, preview, true);
    }

    public static void sendPreview(ServerPlayer player, SchematicPreview preview, boolean includeBlocks) {
        Dimensions size = previewBoundsSize(preview);
        PreviewSelection selection = includeBlocks ? previewBlocks(preview) : PreviewSelection.reuse(preview.mode());
        SchematicDebugInfo debugInfo = preview.schematic().debugInfo();
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PreviewStartPayload(
                preview.id(),
                preview.schematic().name(),
                preview.anchor(),
                size,
                preview.schematic().blocks().size(),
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
        int maxX = -1;
        int maxY = -1;
        int maxZ = -1;
        for (PlacementBlock block : preview.transformedBlocks()) {
            if (block.state().isAir()) {
                continue;
            }
            maxX = Math.max(maxX, block.getX());
            maxY = Math.max(maxY, block.getY());
            maxZ = Math.max(maxZ, block.getZ());
        }
        if (maxX < 0 || maxY < 0 || maxZ < 0) {
            return preview.transformedSize();
        }
        return new Dimensions(maxX + 1, maxY + 1, maxZ + 1);
    }

    private static PreviewSelection previewBlocks(SchematicPreview preview) {
        List<PlacementBlock> placements = preview.transformedBlocks();
        List<PlacementBlock> solidBlocks = new ArrayList<>(placements.size());
        boolean minecraftStructureNbt = preview.schematic().debugInfo().minecraftStructureNbt();
        int nonAirBlocks = 0;
        for (PlacementBlock block : placements) {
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

    private static List<PreviewBlock> shellPreviewBlocks(List<PlacementBlock> solidBlocks, boolean includeGuideBlocks) {
        Set<Long> occupied = new HashSet<>(solidBlocks.size() * 2);
        for (PlacementBlock block : solidBlocks) {
            occupied.add(pack(block.getX(), block.getY(), block.getZ()));
        }

        List<PreviewBlock> shell = new ArrayList<>();
        Set<Long> emitted = new HashSet<>();
        for (PlacementBlock block : solidBlocks) {
            if (isExposed(block, occupied) || includeGuideBlocks && isStrongGuideBlock(block)) {
                long packed = pack(block.getX(), block.getY(), block.getZ());
                if (emitted.add(packed)) {
                    shell.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state()));
                }
            }
        }
        return shell;
    }

    private static List<PreviewBlock> samplePreviewBlocks(List<PlacementBlock> solidBlocks, boolean includeGuideBlocks) {
        int step = Math.max(2, (int) Math.ceil(Math.cbrt((double) solidBlocks.size() / SAMPLE_TARGET_BLOCKS)));
        List<PreviewBlock> sampled = new ArrayList<>(Math.min(SAMPLE_TARGET_BLOCKS, solidBlocks.size()));
        Set<Long> emitted = new HashSet<>();
        for (PlacementBlock block : solidBlocks) {
            if (includeGuideBlocks && isStrongGuideBlock(block)
                    || (Math.floorMod(block.getX(), step) == 0
                    && Math.floorMod(block.getY(), step) == 0
                    && Math.floorMod(block.getZ(), step) == 0)) {
                long packed = pack(block.getX(), block.getY(), block.getZ());
                if (emitted.add(packed)) {
                    sampled.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state()));
                }
            }
        }
        return sampled;
    }

    private static List<PreviewBlock> toPreviewBlocks(List<PlacementBlock> solidBlocks) {
        List<PreviewBlock> blocks = new ArrayList<>(solidBlocks.size());
        Set<Long> emitted = new HashSet<>(solidBlocks.size() * 2);
        for (PlacementBlock block : solidBlocks) {
            long packed = pack(block.getX(), block.getY(), block.getZ());
            if (emitted.add(packed)) {
                blocks.add(new PreviewBlock(block.getX(), block.getY(), block.getZ(), block.state()));
            }
        }
        return blocks;
    }

    private static boolean isExposed(PlacementBlock block, Set<Long> occupied) {
        return !occupied.contains(pack(block.getX() - 1, block.getY(), block.getZ()))
                || !occupied.contains(pack(block.getX() + 1, block.getY(), block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY() - 1, block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY() + 1, block.getZ()))
                || !occupied.contains(pack(block.getX(), block.getY(), block.getZ() - 1))
                || !occupied.contains(pack(block.getX(), block.getY(), block.getZ() + 1));
    }

    private static boolean isStrongGuideBlock(PlacementBlock block) {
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

    public static void sendControl(PreviewControlPayload payload) {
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

            try {
                switch (payload.action()) {
                    case MOVE_DELTA -> {
                        if (payload.getX() == 0 && payload.getY() == 0 && payload.getZ() == 0) {
                            return;
                        }
                        SchematicPreview current = BuildEdit.PREVIEWS.get(player)
                                .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
                        BlockPos anchor = current.anchor().offset(payload.getX(), payload.getY(), payload.getZ());
                        BuildEdit.PREVIEWS.move(player, anchor);
                    }
                    case MOVE_HORIZONTAL -> {
                        if (payload.getX() == 0 && payload.getZ() == 0) {
                            return;
                        }
                        SchematicPreview current = BuildEdit.PREVIEWS.get(player)
                                .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
                        BlockPos currentAnchor = current.anchor();
                        BlockPos anchor = new BlockPos(
                                currentAnchor.getX() + payload.getX(),
                                currentAnchor.getY(),
                                currentAnchor.getZ() + payload.getZ()
                        );
                        BuildEdit.PREVIEWS.move(player, anchor);
                    }
                    case ROTATE_90 -> {
                        SchematicPreview preview = BuildEdit.PREVIEWS.rotate(player, 90);
                        player.displayClientMessage(Component.literal("BuildEdit: Preview rotation is now "
                                + preview.transform().rotation() + " degrees.").withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_X -> {
                        BuildEdit.PREVIEWS.mirror(player, "x");
                        player.displayClientMessage(Component.literal("BuildEdit: Preview mirrored on X axis.")
                                .withStyle(ChatFormatting.AQUA), true);
                    }
                    case MIRROR_Z -> {
                        BuildEdit.PREVIEWS.mirror(player, "z");
                        player.displayClientMessage(Component.literal("BuildEdit: Preview mirrored on Z axis.")
                                .withStyle(ChatFormatting.AQUA), true);
                    }
                    case CONFIRM -> {
                        if (BuildEdit.SCHEDULER.isBusy(player)) {
                            throw new BuildEditException("Please wait - a BuildEdit job is still running.");
                        }
                        SchematicPreview preview = BuildEdit.PREVIEWS.get(player)
                                .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
                        BuildJob job = BuildEdit.SCHEDULER.start(player, preview);
                        BuildEdit.PREVIEWS.confirm(player);
                        player.displayClientMessage(Component.literal("BuildEdit: Build confirmed at "
                                + formatPos(preview.anchor()) + " with " + job.speed() + " blocks/tick.")
                                .withStyle(ChatFormatting.GREEN), false);
                    }
                    case CANCEL -> {
                        boolean cancelledPreview = BuildEdit.PREVIEWS.cancel(player);
                        boolean cancelledBuild = BuildEdit.SCHEDULER.cancel(player);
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

