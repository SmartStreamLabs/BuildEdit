package com.smartstreamlabs.buildedit.preview;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.schematic.SchematicParser;
import com.smartstreamlabs.buildedit.schematic.SchematicScaler;
import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class BuildPreviewManager {
    private static final int LARGE_SCHEMATIC_THRESHOLD = 10_000;

    private final SchematicParser parser = new SchematicParser();
    private final Map<UUID, SchematicPreview> previewsByPlayer = new HashMap<>();

    public SchematicPreview create(ServerPlayer player, String schematicName) throws BuildEditException {
        SchematicData schematic = parser.load(player, schematicName);
        return create(player, schematic);
    }

    public SchematicPreview create(ServerPlayer player, SchematicData schematic) {
        BlockPos anchor = initialAnchor(player);
        SchematicPreview preview = new SchematicPreview(
                UUID.randomUUID(),
                schematic,
                anchor,
                BuildTransform.IDENTITY,
                BuildEditConfig.blocksPerTick(),
                PreviewMode.SIMPLE,
                0
        );
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, true);
        warnIfOptimized(player, schematic.blocks().size());
        return preview;
    }

    public Optional<SchematicPreview> get(ServerPlayer player) {
        return Optional.ofNullable(previewsByPlayer.get(player.getUUID()));
    }

    public SchematicPreview move(ServerPlayer player, BlockPos anchor) throws BuildEditException {
        SchematicPreview preview = requirePreview(player).move(anchor);
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, false);
        return preview;
    }

    public SchematicPreview rotate(ServerPlayer player, int degrees) throws BuildEditException {
        if (degrees != 90 && degrees != 180 && degrees != 270) {
            throw new BuildEditException("Rotation must be 90, 180, or 270 degrees.");
        }
        SchematicPreview preview = requirePreview(player).rotate(degrees);
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, true);
        return preview;
    }

    public SchematicPreview mirror(ServerPlayer player, String axis) throws BuildEditException {
        if (!axis.equalsIgnoreCase("x") && !axis.equalsIgnoreCase("z")) {
            throw new BuildEditException("Mirror axis must be x or z.");
        }
        SchematicPreview preview = requirePreview(player).mirror(axis);
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, true);
        return preview;
    }

    public SchematicPreview speed(ServerPlayer player, int speed) throws BuildEditException {
        SchematicPreview preview = requirePreview(player).speed(speed);
        previewsByPlayer.put(player.getUUID(), preview);
        return preview;
    }

    public SchematicPreview scale(ServerPlayer player, int percent) throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        SchematicData scaled = SchematicScaler.scale(current.schematic(), percent);
        SchematicPreview preview = new SchematicPreview(
                current.id(),
                scaled,
                current.anchor(),
                current.transform(),
                current.speed(),
                current.mode(),
                Math.min(current.selectedLayer(), Math.max(0, scaled.transformedSize(current.transform()).getY() - 1))
        );
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, true);
        warnIfOptimized(player, scaled.blocks().size());
        return preview;
    }

    public SchematicPreview previewMode(ServerPlayer player, PreviewMode mode) throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        SchematicPreview preview = current.previewMode(PreviewMode.SIMPLE, current.selectedLayer());
        previewsByPlayer.put(player.getUUID(), preview);
        BuildEditNetworking.sendPreview(player, preview, false);
        return preview;
    }

    public SchematicPreview confirm(ServerPlayer player) throws BuildEditException {
        SchematicPreview preview = previewsByPlayer.remove(player.getUUID());
        if (preview == null) {
            throw new BuildEditException("You do not have an active preview.");
        }
        BuildEditNetworking.clearPreview(player);
        return preview;
    }

    public boolean cancel(ServerPlayer player) {
        SchematicPreview removed = previewsByPlayer.remove(player.getUUID());
        if (removed != null) {
            BuildEditNetworking.clearPreview(player);
            player.displayClientMessage(Component.literal("BuildEdit preview cancelled.").withStyle(ChatFormatting.YELLOW), false);
            return true;
        }
        return false;
    }

    public List<String> listSchematicNames(ServerPlayer player) {
        return parser.listSchematicNames(player);
    }

    public List<String> listSchematicNames(MinecraftServer server) {
        return parser.listSchematicNames(server);
    }

    public void ensurePrivateDirectories(ServerPlayer player) {
        parser.ensurePrivateDirectories(player);
    }

    private SchematicPreview requirePreview(ServerPlayer player) throws BuildEditException {
        SchematicPreview preview = previewsByPlayer.get(player.getUUID());
        if (preview == null) {
            throw new BuildEditException("You do not have an active preview.");
        }
        return preview;
    }

    private static BlockPos initialAnchor(ServerPlayer player) {
        BlockPos base = player.blockPosition().relative(player.getDirection(), 4);
        return new BlockPos(base.getX(), player.blockPosition().getY(), base.getZ());
    }

    private static void warnIfOptimized(ServerPlayer player, int blockCount) {
        if (blockCount > LARGE_SCHEMATIC_THRESHOLD) {
            String mode = blockCount > BuildEditConfig.previewMaxRenderedBlocks()
                    ? "outline-only bounds preview"
                    : "Create-style cached ghost preview";
            player.displayClientMessage(Component.literal("Large schematic detected - using " + mode + ".")
                    .withStyle(ChatFormatting.YELLOW), true);
        }
    }
}

