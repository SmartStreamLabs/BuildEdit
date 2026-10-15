package com.smartstreamlabs.buildedit.schematic;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Writes a WorldEdit clipboard into the private library and the local BuildEdit import folder. */
public final class PrivateSchematicSaveService {
    public static final PrivateSchematicSaveService INSTANCE = new PrivateSchematicSaveService();

    private PrivateSchematicSaveService() {
    }

    private final Map<UUID, SelectionExportJob> selectionExports = new HashMap<>();

    /** Starts the selection-based extension of the existing private-library save pipeline. */
    public int startSelectionExport(ServerPlayer player, String requestedName, SchematicExportFormat format,
                                    boolean allowOverwrite) throws BuildEditException {
        if (selectionExports.containsKey(player.getUUID())) {
            throw new BuildEditException("You already have an active schematic export. Use //buildedit cancel first.");
        }
        String fileName = targetFileName(requestedName, format);
        Path directory;
        try {
            directory = BuildEditPaths.canonicalPlayerDirectory(player, format.fileType());
        } catch (IOException exception) {
            throw new BuildEditException("Could not create your private BuildEdit export folder.", exception);
        }
        Path target = directory.resolve(fileName).normalize();
        if (!target.startsWith(directory)) throw new BuildEditException("Unsafe schematic file name.");
        if (saveNameExists(player, format.fileType(), fileName) && !allowOverwrite) {
            throw new BuildEditException(fileName + " already exists. Confirm replacement with //buildedit save "
                    + requestedName + " " + format.commandName() + " overwrite");
        }

        Region region;
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(NeoForgeAdapter.get().fromNativePlayer(player));
            region = session.getSelection(NeoForgeAdapter.get().fromNativeWorld(player.level()));
        } catch (com.sk89q.worldedit.IncompleteRegionException exception) {
            throw new BuildEditException("Set a complete WorldEdit Pos1/Pos2 selection first.", exception);
        }
        BlockVector3 regionMin = region.getMinimumPoint();
        BlockVector3 regionMax = region.getMaximumPoint();
        BlockPos min = new BlockPos(regionMin.getX(), regionMin.getY(), regionMin.getZ());
        BlockPos max = new BlockPos(regionMax.getX(), regionMax.getY(), regionMax.getZ());
        // Reject unsafe dimensions before walking the chunk rectangle or allocating snapshot arrays.
        SelectionExportJob.validateVolume(min, max);
        for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
            for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                if (!player.level().getChunkSource().hasChunk(chunkX, chunkZ)) {
                    throw new BuildEditException("Selection contains unloaded chunks. Move near the selection or load them first; BuildEdit will not force-load chunks for export.");
                }
            }
        }
        SelectionExportJob job = new SelectionExportJob(player, min, max, fileName, format, directory, allowOverwrite);
        selectionExports.put(player.getUUID(), job);
        return job.volume();
    }

    public boolean cancelExport(ServerPlayer player) {
        SelectionExportJob job = selectionExports.remove(player.getUUID());
        if (job == null) return false;
        job.cancel();
        return true;
    }

    public String exportStatus(ServerPlayer player) {
        SelectionExportJob job = selectionExports.get(player.getUUID());
        return job == null ? null : job.status();
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        Iterator<Map.Entry<UUID, SelectionExportJob>> iterator = selectionExports.entrySet().iterator();
        while (iterator.hasNext()) {
            SelectionExportJob job = iterator.next().getValue();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(job.ownerId());
            if (player == null) {
                job.cancel();
                iterator.remove();
                continue;
            }
            try {
                if (!job.tick(player)) continue;
                iterator.remove();
                if (job.cancelled()) {
                    player.sendSystemMessage(Component.literal("BuildEdit: Schematic export cancelled; no partial file was kept.")
                            .withStyle(ChatFormatting.YELLOW), false);
                    continue;
                }
                Path completed = job.completedPath();
                BuildEditNetworking.deliverSavedSchematic(player, job.fileName(), job.format().fileType(), completed);
                PrivateLibraryService.INSTANCE.refresh(player);
                player.sendSystemMessage(Component.literal("BuildEdit: Saved " + job.fileName() + " to "
                        + completed.toAbsolutePath() + "; sending a copy to your local import folder.")
                        .withStyle(ChatFormatting.GREEN), false);
            } catch (Exception exception) {
                iterator.remove();
                String message = exception.getCause() == null ? exception.getMessage() : exception.getCause().getMessage();
                player.sendSystemMessage(Component.literal("BuildEdit: Export failed: "
                        + (message == null ? exception.getClass().getSimpleName() : message)
                        + ". No partial file was kept.").withStyle(ChatFormatting.RED), false);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SelectionExportJob job = selectionExports.remove(event.getEntity().getUUID());
        if (job != null) job.cancel();
    }

    public SaveResult save(ServerPlayer player, String requestedName, ClipboardFormat format, Clipboard clipboard,
                           boolean allowOverwrite) throws BuildEditException {
        String fileName = targetFileName(requestedName, format);
        Path directory;
        try {
            directory = BuildEditPaths.canonicalPlayerDirectory(player, BuildEditFileType.SCHEMATIC);
        } catch (IOException exception) {
            throw new BuildEditException("Could not create your private BuildEdit schematic folder.", exception);
        }

        Path target = directory.resolve(fileName).normalize();
        if (!target.startsWith(directory)) {
            throw new BuildEditException("Unsafe schematic file name.");
        }
        if (saveNameExists(player, BuildEditFileType.SCHEMATIC, fileName) && !allowOverwrite) {
            throw new BuildEditException("A private schematic named " + fileName + " already exists. Use //schem save -f "
                    + requestedName + " to overwrite it.");
        }

        RefinedStorageCompatibility.CaptureResult externalData = RefinedStorageCompatibility.capture(player, clipboard);
        if (externalData.data().hasRefinedStorageData() && !"schem".equalsIgnoreCase(format.getPrimaryFileExtension())) {
            throw new BuildEditException("Refined Storage disk contents require the Sponge .schem format."
                    + " Use //schem save " + requestedName + " sponge.");
        }

        Path temporary = null;
        try {
            temporary = Files.createTempFile(directory, ".buildedit-save-", ".tmp");
            try (OutputStream output = Files.newOutputStream(temporary);
                 ClipboardWriter writer = format.getWriter(output)) {
                writer.write(clipboard);
            }
            if (externalData.data().hasRefinedStorageData()) {
                CompoundTag root = NbtIo.readCompressed(temporary, NbtAccounter.unlimitedHeap());
                externalData.data().writeTo(root);
                NbtIo.writeCompressed(root, temporary);
            }
            moveIntoPlace(temporary, target);
            BuildEditNetworking.deliverSavedSchematic(player, fileName, BuildEditFileType.SCHEMATIC, target);
            PrivateLibraryService.INSTANCE.refresh(player);
            return new SaveResult(fileName, externalData.data().refinedStorageDisks().size(),
                    externalData.data().storedItemCount(), externalData.warnings());
        } catch (IOException exception) {
            throw new BuildEditException("Could not save your private schematic.", exception);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // The temporary file has no BuildEdit extension and cannot enter the library index.
                }
            }
        }
    }

    private static String targetFileName(String requestedName, ClipboardFormat format) throws BuildEditException {
        String name = requestedName == null ? "" : requestedName.trim();
        if (!LibraryFileName.isSafeRequestedName(name)) {
            throw new BuildEditException("Schematic names must be a single file name without folders.");
        }

        String extension = format.getPrimaryFileExtension();
        extension = extension.startsWith(".") ? extension : "." + extension;
        if (!BuildEditFileType.SCHEMATIC.acceptsFileName("file" + extension)) {
            throw new BuildEditException("BuildEdit supports only .schem and .schematic WorldEdit save formats.");
        }

        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".schematic")) {
            name = name.substring(0, name.length() - ".schematic".length());
        } else if (lower.endsWith(".schem")) {
            name = name.substring(0, name.length() - ".schem".length());
        }
        String fileName = name + extension;
        if (!LibraryFileName.isSafeRequestedName(fileName)) {
            throw new BuildEditException("Invalid schematic file name.");
        }
        return fileName;
    }

    private static String targetFileName(String requestedName, SchematicExportFormat format) throws BuildEditException {
        String name = requestedName == null ? "" : requestedName.trim();
        if (!LibraryFileName.isSafeRequestedName(name)) {
            throw new BuildEditException("Schematic names must be a single file name without folders.");
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String extension : java.util.List.of(".schematic", ".schem", ".litematic", ".nbt")) {
            if (lower.endsWith(extension)) {
                name = name.substring(0, name.length() - extension.length());
                break;
            }
        }
        String fileName = name + format.extension();
        if (!LibraryFileName.isSafeRequestedName(fileName)) throw new BuildEditException("Invalid schematic file name.");
        return fileName;
    }

    private static void moveIntoPlace(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicMoveFailed) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean saveNameExists(ServerPlayer player, BuildEditFileType type, String fileName)
            throws BuildEditException {
        try {
            Path directory = BuildEditPaths.saveConflictDirectory(player, type);
            Path candidate = directory.resolve(fileName).normalize();
            if (!candidate.startsWith(directory)) throw new BuildEditException("Unsafe schematic file name.");
            return Files.exists(candidate);
        } catch (IOException exception) {
            throw new BuildEditException("Could not inspect your BuildEdit schematic folder.", exception);
        }
    }

    public record SaveResult(String fileName, int refinedStorageDisks, long storedItems, java.util.List<String> warnings) {
        public SaveResult {
            warnings = java.util.List.copyOf(warnings == null ? java.util.List.of() : warnings);
        }
    }
}
