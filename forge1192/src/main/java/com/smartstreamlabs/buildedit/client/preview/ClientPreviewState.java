package com.smartstreamlabs.buildedit.client.preview;

import com.smartstreamlabs.buildedit.network.PreviewBlock;
import com.smartstreamlabs.buildedit.network.PreviewChunkPayload;
import com.smartstreamlabs.buildedit.network.PreviewCompletePayload;
import com.smartstreamlabs.buildedit.network.PreviewStartPayload;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ClientPreviewState {
    private static UUID previewId;
    private static String schematicName;
    private static BlockPos anchor;
    private static Dimensions size;
    private static int expectedBlocks;
    private static int renderBlocks;
    private static PreviewMode mode;
    private static int selectedLayer;
    private static int rotation;
    private static boolean mirrorX;
    private static boolean mirrorZ;
    private static boolean minecraftStructureNbt;
    private static Dimensions nbtSize;
    private static int paletteCount;
    private static int rawBlockCount;
    private static int nonAirBlockCount;
    private static int duplicatePreviewBlocks;
    private static int skippedInvalidBlocks;
    private static boolean complete;
    private static long version;
    private static long geometryVersion;
    private static boolean acceptingBlocks;
    private static final List<PreviewBlock> BLOCKS = new ArrayList<>();

    private ClientPreviewState() {
    }

    public static void begin(PreviewStartPayload payload) {
        boolean samePreview = previewId != null && previewId.equals(payload.previewId());
        boolean sameGeometry = samePreview
                && size != null
                && size.equals(payload.size())
                && rotation == payload.rotation()
                && mirrorX == payload.mirrorX()
                && mirrorZ == payload.mirrorZ();

        previewId = payload.previewId();
        schematicName = payload.schematicName();
        anchor = payload.anchor();
        size = payload.size();
        expectedBlocks = payload.totalBlocks();
        renderBlocks = sameGeometry && payload.renderBlocks() == 0 ? renderBlocks : payload.renderBlocks();
        mode = sameGeometry && payload.renderBlocks() == 0 ? mode : payload.mode();
        selectedLayer = payload.selectedLayer();
        rotation = payload.rotation();
        mirrorX = payload.mirrorX();
        mirrorZ = payload.mirrorZ();
        minecraftStructureNbt = payload.minecraftStructureNbt();
        nbtSize = payload.nbtSize();
        paletteCount = payload.paletteCount();
        rawBlockCount = payload.rawBlockCount();
        nonAirBlockCount = payload.nonAirBlockCount();
        duplicatePreviewBlocks = payload.duplicatePreviewBlocks();
        skippedInvalidBlocks = payload.skippedInvalidBlocks();
        acceptingBlocks = payload.renderBlocks() > 0;
        if (!sameGeometry) {
            BLOCKS.clear();
            complete = false;
            geometryVersion++;
        } else if (acceptingBlocks) {
            BLOCKS.clear();
            complete = false;
            geometryVersion++;
        }
        version++;
    }

    public static void accept(PreviewChunkPayload payload) {
        if (!acceptingBlocks || previewId == null || !previewId.equals(payload.previewId())) {
            return;
        }
        BLOCKS.addAll(payload.blocks());
    }

    public static void complete(PreviewCompletePayload payload) {
        if (previewId != null && previewId.equals(payload.previewId())) {
            complete = true;
            acceptingBlocks = false;
            version++;
        }
    }

    public static void clear() {
        previewId = null;
        schematicName = null;
        anchor = null;
        size = null;
        expectedBlocks = 0;
        renderBlocks = 0;
        mode = null;
        selectedLayer = 0;
        rotation = 0;
        mirrorX = false;
        mirrorZ = false;
        minecraftStructureNbt = false;
        nbtSize = null;
        paletteCount = 0;
        rawBlockCount = 0;
        nonAirBlockCount = 0;
        duplicatePreviewBlocks = 0;
        skippedInvalidBlocks = 0;
        complete = false;
        acceptingBlocks = false;
        version++;
        geometryVersion++;
        BLOCKS.clear();
    }

    public static Snapshot snapshot() {
        if (previewId == null || anchor == null || size == null) {
            return null;
        }
        return new Snapshot(previewId, schematicName, anchor, size, expectedBlocks, renderBlocks, mode, selectedLayer,
                rotation, mirrorX, mirrorZ, minecraftStructureNbt,
                nbtSize == null ? new Dimensions(0, 0, 0) : nbtSize,
                paletteCount, rawBlockCount, nonAirBlockCount, duplicatePreviewBlocks, skippedInvalidBlocks,
                complete, version, geometryVersion, BLOCKS);
    }

    public record Snapshot(
            UUID previewId,
            String schematicName,
            BlockPos anchor,
            Dimensions size,
            int expectedBlocks,
            int renderBlocks,
            PreviewMode mode,
            int selectedLayer,
            int rotation,
            boolean mirrorX,
            boolean mirrorZ,
            boolean minecraftStructureNbt,
            Dimensions nbtSize,
            int paletteCount,
            int rawBlockCount,
            int nonAirBlockCount,
            int duplicatePreviewBlocks,
            int skippedInvalidBlocks,
            boolean complete,
            long version,
            long geometryVersion,
            List<PreviewBlock> blocks
    ) {
    }
}

