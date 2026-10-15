package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.upload.SchematicUploadService;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Authoritative per-player private library index shared by suggestions and file resolution. */
public final class PrivateLibraryService {
    public static final PrivateLibraryService INSTANCE = new PrivateLibraryService();
    private final Map<UUID, LibraryIndex> indexes = new java.util.concurrent.ConcurrentHashMap<>();

    private PrivateLibraryService() { }

    public List<String> listCommandNames(ServerPlayer player) {
        // Files can arrive through the client sync while the player is already online.
        // Re-scan here so Brigadier preview suggestions never wait for a relog.
        refresh(player);
        return index(player).entries().stream().map(Entry::commandName).toList();
    }

    public Path find(ServerPlayer player, String requestedName) throws BuildEditException {
        String key = normalizeRequest(requestedName);
        if (key == null) throw new BuildEditException("Schematic not found or not accessible.");
        // Prefer the current import library over a stale compatibility-root cache whenever a
        // player asks to preview a file by name.
        refresh(player);
        Entry entry = index(player).byCommandName().get(key);
        if (entry == null || !Files.isRegularFile(entry.path())) throw new BuildEditException("Schematic not found or not accessible.");
        return entry.path();
    }

    public boolean contains(ServerPlayer player, String requestedName) {
        String key = normalizeRequest(requestedName);
        return key != null && index(player).byCommandName().containsKey(key);
    }

    public void refresh(ServerPlayer player) {
        indexes.put(player.getUUID(), scan(player));
    }

    /** Removes a filename from every private-library compatibility root owned by this player. */
    public int removeLocallyManagedFile(ServerPlayer player, BuildEditFileType type, String fileName)
            throws BuildEditException {
        if (!isSafeFileName(type, fileName)) {
            throw new BuildEditException("Unsafe schematic removal request.");
        }

        int removed = 0;
        java.util.Set<Path> visited = new java.util.HashSet<>();
        for (BuildEditPaths.LibraryDirectory directory : BuildEditPaths.playerDirectories(player)) {
            if (directory.type() != type) {
                continue;
            }
            Path root = directory.path().toAbsolutePath().normalize();
            Path target = root.resolve(fileName).normalize();
            if (!target.startsWith(root) || !visited.add(target)) {
                continue;
            }
            try {
                if (Files.isRegularFile(target) && Files.deleteIfExists(target)) {
                    removed++;
                }
            } catch (IOException exception) {
                throw new BuildEditException("Could not remove private schematic " + fileName + ".", exception);
            }
        }
        refresh(player);
        return removed;
    }

    /** Exposes no server paths: only private-library filenames, types and content hashes. */
    public List<ManifestEntry> manifest(ServerPlayer player) {
        Map<String, ManifestEntry> entries = new LinkedHashMap<>();
        for (BuildEditPaths.LibraryDirectory directory : BuildEditPaths.playerDirectories(player)) {
            try (var listed = Files.list(directory.path())) {
                listed.filter(Files::isRegularFile).forEach(file -> {
                    String fileName = file.getFileName().toString();
                    if (!directory.type().acceptsFileName(fileName)) {
                        return;
                    }
                    String key = directory.type().name() + "|" + fileName.toLowerCase(Locale.ROOT);
                    if (entries.containsKey(key)) {
                        return;
                    }
                    try {
                        entries.put(key, new ManifestEntry(fileName, directory.type(), SchematicUploadService.sha256(file)));
                    } catch (IOException exception) {
                        BuildEdit.LOGGER.warn("BuildEdit could not hash private library file {}", file, exception);
                    }
                });
            } catch (IOException exception) {
                BuildEdit.LOGGER.debug("BuildEdit could not scan private library manifest directory {}", directory.path(), exception);
            }
        }
        return entries.values().stream()
                .sorted(Comparator.comparing((ManifestEntry entry) -> entry.type().directoryName())
                        .thenComparing(ManifestEntry::fileName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private LibraryIndex index(ServerPlayer player) {
        return indexes.computeIfAbsent(player.getUUID(), ignored -> scan(player));
    }

    private static LibraryIndex scan(ServerPlayer player) {
        Map<String, Entry> filesByLookupName = new LinkedHashMap<>();
        Map<String, Entry> actualFiles = new LinkedHashMap<>();
        for (BuildEditPaths.LibraryDirectory directory : BuildEditPaths.playerDirectories(player)) {
            Path root = directory.path();
            try (var listed = Files.list(root)) {
                listed.filter(Files::isRegularFile).forEach(file -> {
                    String fileName = file.getFileName().toString();
                    if (!directory.type().acceptsFileName(fileName)) return;
                    String baseName = commandName(fileName);
                    if (baseName == null) return;
                    Entry entry = new Entry(fileName, file.toAbsolutePath().normalize());
                    // First root wins: canonical UUID root precedes compatible legacy aliases.
                    actualFiles.putIfAbsent(fileName.toLowerCase(Locale.ROOT), entry);
                    filesByLookupName.putIfAbsent(fileName.toLowerCase(Locale.ROOT), entry);
                    // Preserve the historical extensionless lookup as an alias. When several
                    // formats share a base name the enum/directory order remains the default.
                    filesByLookupName.putIfAbsent(baseName.toLowerCase(Locale.ROOT), entry);
                });
            } catch (IOException exception) {
                BuildEdit.LOGGER.debug("BuildEdit could not scan private library {}", root, exception);
            }
        }
        List<Entry> sorted = actualFiles.values().stream()
                .sorted(Comparator.comparing(Entry::commandName, String.CASE_INSENSITIVE_ORDER)).toList();
        Map<String, Entry> immutable = new LinkedHashMap<>(filesByLookupName);
        BuildEdit.LOGGER.debug("BuildEdit private library for {}: {} files", player.getUUID(), sorted.size());
        return new LibraryIndex(List.copyOf(sorted), Map.copyOf(immutable));
    }

    private static String commandName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (BuildEditFileType type : BuildEditFileType.values()) {
            for (String extension : type.extensions()) {
                if (lower.endsWith(extension) && fileName.length() > extension.length()) {
                    return fileName.substring(0, fileName.length() - extension.length());
                }
            }
        }
        return null;
    }

    private static String normalizeRequest(String name) {
        if (!LibraryFileName.isSafeRequestedName(name == null ? "" : name.trim())) return null;
        String value = name.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        for (BuildEditFileType type : BuildEditFileType.values()) {
            for (String extension : type.extensions()) {
                if (lower.endsWith(extension) && value.length() > extension.length()) {
                    return value.toLowerCase(Locale.ROOT);
                }
            }
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static boolean isSafeFileName(BuildEditFileType type, String fileName) {
        return type != null && fileName != null && type.acceptsFileName(fileName)
                && LibraryFileName.isSafeRequestedName(fileName);
    }

    private record Entry(String commandName, Path path) { }
    private record LibraryIndex(List<Entry> entries, Map<String, Entry> byCommandName) { }
    public record ManifestEntry(String fileName, BuildEditFileType type, String sha256) { }
}
