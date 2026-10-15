package com.smartstreamlabs.buildedit.preview;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.blend.BlendFoundationPlan;
import com.smartstreamlabs.buildedit.blend.BlendFoundationPlanner;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class BuildPreviewManager {
    private static final int LARGE_SCHEMATIC_THRESHOLD = 10_000;

    private final SchematicParser parser = new SchematicParser();
    private final Map<UUID, SchematicPreview> previewsByPlayer = new HashMap<>();
    private final BlendFoundationPlanner foundationPlanner = new BlendFoundationPlanner();
    private final Map<UUID, Boolean> blendEnabledByPlayer = new HashMap<>();
    private final Map<UUID, BlendSource> blendSourcesByPlayer = new HashMap<>();
    private final Map<UUID, PreviewOperationInfo> operationInfoByPlayer = new HashMap<>();

    public SchematicPreview create(ServerPlayer player, String schematicName) throws BuildEditException {
        SchematicData schematic = parser.load(player, schematicName);
        return create(player, schematic);
    }

    public SchematicPreview create(ServerPlayer player, SchematicData schematic) {
        return create(player, schematic, initialAnchor(player));
    }

    /** Creates a normal BuildEdit preview anchored at a caller-controlled world position. */
    public SchematicPreview create(ServerPlayer player, SchematicData schematic, BlockPos anchor) {
        return create(player, schematic, anchor, false);
    }

    /**
     * Creates a preview with caller-selected air handling. Procedural road terrain cuts use this
     * explicit opt-in while regular schematic previews continue respecting ignoreAir.
     */
    public SchematicPreview create(ServerPlayer player, SchematicData schematic, BlockPos anchor, boolean placeAir) {
        return create(player, schematic, anchor, placeAir, PreviewOperationInfo.SCHEMATIC);
    }

    /** Creates a preview with explicit operation behavior while reusing the normal preview transaction. */
    public SchematicPreview create(ServerPlayer player, SchematicData schematic, BlockPos anchor, boolean placeAir,
                                   PreviewOperationInfo operationInfo) {
        SchematicPreview basePreview = new SchematicPreview(
                UUID.randomUUID(),
                schematic,
                anchor,
                BuildTransform.IDENTITY,
                BuildEditConfig.blocksPerTick(),
                PreviewMode.SIMPLE,
                0,
                placeAir
        );
        BlendSource source = isBlendEligible(schematic) ? new BlendSource(schematic, anchor) : null;
        if (source == null) {
            blendSourcesByPlayer.remove(player.getUUID());
        } else {
            blendSourcesByPlayer.put(player.getUUID(), source);
        }
        SchematicPreview preview = rebuildBlend(player, basePreview, source);
        previewsByPlayer.put(player.getUUID(), preview);
        operationInfoByPlayer.put(player.getUUID(), operationInfo);
        sendPreview(player, preview, true);
        warnIfOptimized(player, schematic.blocks().size());
        return preview;
    }

    public Optional<SchematicPreview> get(ServerPlayer player) {
        return Optional.ofNullable(previewsByPlayer.get(player.getUUID()));
    }

    /** Base schematic used by session-only tools; excludes generated Blend fill while preserving its option. */
    public SchematicData styleSwapBaseSchematic(ServerPlayer player) throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        return source == null ? current.schematic() : source.schematic();
    }

    /** Refreshes an existing preview from an immutable working copy without changing any placement controls. */
    public SchematicPreview replaceStyleSwapSchematic(ServerPlayer player, SchematicData workingCopy)
            throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        if (source != null) {
            source = new BlendSource(workingCopy, source.anchor());
            blendSourcesByPlayer.put(player.getUUID(), source);
        }
        SchematicPreview base = new SchematicPreview(current.id(), workingCopy,
                source == null ? current.anchor() : source.anchor(), current.transform(), current.speed(),
                current.mode(), Math.min(current.selectedLayer(),
                Math.max(0, workingCopy.transformedSize(current.transform()).getY() - 1)), current.placeAir());
        SchematicPreview refreshed = rebuildBlend(player, base, source);
        previewsByPlayer.put(player.getUUID(), refreshed);
        sendPreview(player, refreshed, true);
        return refreshed;
    }

    public SchematicPreview move(ServerPlayer player, BlockPos anchor) throws BuildEditException {
        requireMovable(player);
        SchematicPreview current = requirePreview(player);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        if (source != null) {
            source = source.withAnchor(anchor);
            blendSourcesByPlayer.put(player.getUUID(), source);
        }
        SchematicPreview preview = rebuildBlend(player, current.move(anchor), source);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, source != null && isBlendEnabled(player));
        return preview;
    }

    /** Keeps the logical anchor correct when the existing input controls move a blended preview. */
    public SchematicPreview moveBy(ServerPlayer player, int x, int y, int z) throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        BlockPos logicalAnchor = source == null ? current.anchor() : source.anchor();
        return move(player, logicalAnchor.offset(x, y, z));
    }

    public SchematicPreview rotate(ServerPlayer player, int degrees) throws BuildEditException {
        requireMovable(player);
        if (degrees != 90 && degrees != 180 && degrees != 270) {
            throw new BuildEditException("Rotation must be 90, 180, or 270 degrees.");
        }
        SchematicPreview current = requirePreview(player).rotate(degrees);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        SchematicPreview preview = rebuildBlend(player, current, source);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, source != null && isBlendEnabled(player));
        return preview;
    }

    public SchematicPreview mirror(ServerPlayer player, String axis) throws BuildEditException {
        requireMovable(player);
        if (!axis.equalsIgnoreCase("x") && !axis.equalsIgnoreCase("z")) {
            throw new BuildEditException("Mirror axis must be x or z.");
        }
        SchematicPreview current = requirePreview(player).mirror(axis);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        SchematicPreview preview = rebuildBlend(player, current, source);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, source != null && isBlendEnabled(player));
        return preview;
    }

    public SchematicPreview speed(ServerPlayer player, int speed) throws BuildEditException {
        SchematicPreview preview = requirePreview(player).speed(speed);
        previewsByPlayer.put(player.getUUID(), preview);
        return preview;
    }

    /** Enables or disables destructive use of explicitly encoded schematic-air cells for this preview only. */
    public SchematicPreview carveTerrain(ServerPlayer player, boolean enabled) throws BuildEditException {
        SchematicPreview preview = requirePreview(player).carveTerrain(enabled);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, true);
        return preview;
    }

    public SchematicPreview scale(ServerPlayer player, int percent) throws BuildEditException {
        requireMovable(player);
        SchematicPreview current = requirePreview(player);
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        SchematicData scaled = SchematicScaler.scale(source == null ? current.schematic() : source.schematic(), percent);
        if (source != null) {
            source = new BlendSource(scaled, source.anchor());
            blendSourcesByPlayer.put(player.getUUID(), source);
        }
        SchematicPreview basePreview = new SchematicPreview(
                current.id(),
                scaled,
                source == null ? current.anchor() : source.anchor(),
                current.transform(),
                current.speed(),
                current.mode(),
                Math.min(current.selectedLayer(), Math.max(0, scaled.transformedSize(current.transform()).getY() - 1)),
                current.placeAir()
        );
        SchematicPreview preview = rebuildBlend(player, basePreview, source);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, true);
        warnIfOptimized(player, scaled.blocks().size());
        return preview;
    }

    public SchematicPreview previewMode(ServerPlayer player, PreviewMode mode) throws BuildEditException {
        SchematicPreview current = requirePreview(player);
        SchematicPreview preview = current.previewMode(PreviewMode.SIMPLE, current.selectedLayer());
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, false);
        return preview;
    }

    public SchematicPreview confirm(ServerPlayer player) throws BuildEditException {
        SchematicPreview preview = previewsByPlayer.remove(player.getUUID());
        if (preview == null) {
            throw new BuildEditException("You do not have an active preview.");
        }
        blendSourcesByPlayer.remove(player.getUUID());
        operationInfoByPlayer.remove(player.getUUID());
        BuildEditNetworking.clearPreview(player);
        return preview;
    }

    public boolean cancel(ServerPlayer player) {
        SchematicPreview removed = previewsByPlayer.remove(player.getUUID());
        if (removed != null) {
            blendSourcesByPlayer.remove(player.getUUID());
            operationInfoByPlayer.remove(player.getUUID());
            BuildEditNetworking.clearPreview(player);
            player.displayClientMessage(Component.literal("BuildEdit preview cancelled.").withStyle(ChatFormatting.YELLOW), false);
            return true;
        }
        return false;
    }

    public boolean isBlendEnabled(ServerPlayer player) {
        return blendEnabledByPlayer.getOrDefault(player.getUUID(), false);
    }

    /** Rebuilds the active normal preview in place, never creating a second Blend operation. */
    public BlendUpdate setBlendEnabled(ServerPlayer player, boolean enabled) throws BuildEditException {
        blendEnabledByPlayer.put(player.getUUID(), enabled);
        SchematicPreview current = previewsByPlayer.get(player.getUUID());
        BlendSource source = blendSourcesByPlayer.get(player.getUUID());
        if (current == null || source == null) {
            return new BlendUpdate(false, 0);
        }
        SchematicPreview preview = rebuildBlend(player, current, source);
        previewsByPlayer.put(player.getUUID(), preview);
        sendPreview(player, preview, true);
        int fillBlocks = enabled ? Math.max(0, preview.schematic().blocks().size() - source.schematic().blocks().size()) : 0;
        return new BlendUpdate(true, fillBlocks);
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

    private void requireMovable(ServerPlayer player) throws BuildEditException {
        if (operationInfo(player).type().fixedWorldCoordinates()) {
            throw new BuildEditException("River previews use fixed world coordinates and cannot be moved or rotated.");
        }
    }

    private PreviewOperationInfo operationInfo(ServerPlayer player) {
        return operationInfoByPlayer.getOrDefault(player.getUUID(), PreviewOperationInfo.SCHEMATIC);
    }

    private void sendPreview(ServerPlayer player, SchematicPreview preview, boolean includeBlocks) {
        BuildEditNetworking.sendPreview(player, preview, operationInfo(player), includeBlocks);
        if (BuildEdit.SCHEDULER.modeFor(player) == com.smartstreamlabs.buildedit.build.PlacementMode.FLOOR_BY_FLOOR) {
            player.displayClientMessage(Component.literal(BuildEdit.SCHEDULER.floorByFloorSummary(player, preview))
                    .withStyle(ChatFormatting.AQUA), false);
        }
    }

    private SchematicPreview rebuildBlend(ServerPlayer player, SchematicPreview current, BlendSource source) {
        if (source == null) {
            return current;
        }
        SchematicPreview basePreview = new SchematicPreview(
                current.id(), source.schematic(), source.anchor(), current.transform(), current.speed(), current.mode(),
                Math.min(current.selectedLayer(), Math.max(0, source.schematic().transformedSize(current.transform()).getY() - 1)),
                current.placeAir()
        );
        if (!isBlendEnabled(player)) {
            return basePreview;
        }
        BlendFoundationPlan plan = foundationPlanner.plan(player.serverLevel(), source.schematic(), source.anchor(),
                current.transform());
        return new SchematicPreview(
                current.id(), plan.schematic(), source.anchor().below(plan.verticalShift()), current.transform(),
                current.speed(), current.mode(), current.selectedLayer(), current.placeAir()
        );
    }

    private static boolean isBlendEligible(SchematicData schematic) {
        String name = schematic.name().toLowerCase(Locale.ROOT);
        return name.endsWith(".schem") || name.endsWith(".schematic") || name.endsWith(".nbt")
                || name.endsWith(".litematic");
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

    public record BlendUpdate(boolean previewUpdated, int fillBlocks) {
    }

    private record BlendSource(SchematicData schematic, BlockPos anchor) {
        private BlendSource withAnchor(BlockPos newAnchor) {
            return new BlendSource(schematic, newAnchor);
        }
    }
}

