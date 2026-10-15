package com.smartstreamlabs.buildedit.compat.refinedstorage;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.loader.api.FabricLoader;

import java.util.List;

/**
 * Optional boundary for Refined Storage. No RS class is resolved unless the mod is actually
 * present, so regular BuildEdit schematic handling remains available without it.
 */
public final class RefinedStorageCompatibility {
    private static final String MOD_ID = "refinedstorage";

    private RefinedStorageCompatibility() {
    }

    public static CaptureResult capture(ServerPlayer player, Clipboard clipboard) {
        if (!isAvailable()) {
            return CaptureResult.EMPTY;
        }
        try {
            return RefinedStorageCompat.capture(player, clipboard);
        } catch (LinkageError | Exception exception) {
            BuildEdit.LOGGER.error("BuildEdit: Refined Storage disk capture failed", exception);
            return new CaptureResult(SchematicExternalData.EMPTY, List.of("Refined Storage disk data could not be captured."));
        }
    }

    public static RestoreResult restore(ServerLevel level, BlockPos anchor, SchematicExternalData data) {
        if (!data.hasRefinedStorageData()) {
            return RestoreResult.EMPTY;
        }
        if (!isAvailable()) {
            return new RestoreResult(data.refinedStorageDisks().size(), 0, data.storedItemCount(), 0,
                    List.of("Refined Storage data was found in this schematic, but Refined Storage is not installed. "
                            + data.refinedStorageDisks().size() + " storage disks could not be restored."));
        }
        try {
            return RefinedStorageCompat.restore(level, anchor, data);
        } catch (LinkageError | Exception exception) {
            BuildEdit.LOGGER.error("BuildEdit: Refined Storage disk restore failed", exception);
            return new RestoreResult(data.refinedStorageDisks().size(), 0, data.storedItemCount(), 0,
                    List.of("Refined Storage disk restoration failed: " + exception.getMessage()));
        }
    }

    private static boolean isAvailable() {
        return FabricLoader.getInstance().isModLoaded(MOD_ID);
    }

    public record CaptureResult(SchematicExternalData data, List<String> warnings) {
        public static final CaptureResult EMPTY = new CaptureResult(SchematicExternalData.EMPTY, List.of());

        public CaptureResult {
            data = data == null ? SchematicExternalData.EMPTY : data;
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
        }
    }

    public record RestoreResult(int requestedDisks, int restoredDisks, long requestedItems, long restoredItems,
                                List<String> warnings) {
        public static final RestoreResult EMPTY = new RestoreResult(0, 0, 0L, 0L, List.of());

        public RestoreResult {
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
        }

        public boolean hasExternalData() {
            return requestedDisks > 0;
        }

        public boolean fullyRestored() {
            return requestedDisks == restoredDisks && warnings.isEmpty();
        }
    }
}
