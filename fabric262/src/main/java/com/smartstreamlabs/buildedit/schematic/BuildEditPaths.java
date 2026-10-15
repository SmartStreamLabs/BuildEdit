package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Central canonical storage locations for BuildEdit-owned files. */
public final class BuildEditPaths {
    private static final String OWNER_REGISTRY_FILE = "owners.properties";
    private static final String OWNER_ALIASES_SUFFIX = ".aliases";
    private static final String OWNER_DISPLAY_NAME_SUFFIX = ".displayName";

    private BuildEditPaths() {
    }

    public static List<LibraryDirectory> playerDirectories(ServerPlayer player) {
        List<LibraryDirectory> directories = new ArrayList<>();
        if (!player.level().getServer().isDedicatedServer()
                && player.level().getServer().isSingleplayerOwner(new net.minecraft.server.players.NameAndId(player.getGameProfile()))) {
            // An integrated server shares the player's game directory. The local import folder is
            // therefore the authoritative visible library; private server copies must not leak
            // old entries back into preview suggestions.
            addDirectories(directories, buildEditRoot(FabricLoader.getInstance().getGameDir()).resolve("import"));
            ensureDirectories(directories);
            logDirectories("local import", directories);
            return List.copyOf(directories);
        }
        for (Path base : storageBases(player.level().getServer())) {
            Path privateRoot = buildEditRoot(base).resolve("private");
            Set<String> libraries = privateLibraryNames(privateRoot, player);
            for (String library : libraries) {
                Path libraryRoot = privateRoot.resolve(library).normalize();
                if (libraryRoot.startsWith(privateRoot.toAbsolutePath().normalize())) {
                    addDirectories(directories, libraryRoot);
                    addNestedLegacyUploadDirectories(directories, libraryRoot, libraries);
                }
            }
            addLegacyUploadDirectories(directories, base, libraries);
        }
        ensureDirectories(directories);
        logDirectories("private", directories);
        return List.copyOf(directories);
    }

    public static List<LibraryDirectory> sharedDirectories(MinecraftServer server) {
        List<LibraryDirectory> directories = new ArrayList<>();
        for (Path base : storageBases(server)) {
            addDirectories(directories, base.resolve("shared"));
        }
        ensureDirectories(directories);
        logDirectories("shared", directories);
        return List.copyOf(directories);
    }

    public static List<LibraryDirectory> allPlayerDirectories(ServerPlayer player) {
        List<LibraryDirectory> directories = new ArrayList<>(playerDirectories(player));
        directories.addAll(sharedDirectories(player.level().getServer()));
        return List.copyOf(directories);
    }

    public static List<LibraryDirectory> directoriesFor(List<LibraryDirectory> directories, BuildEditFileType type) {
        return directories.stream().filter(directory -> directory.type() == type).toList();
    }

    /**
     * Server-owned storage for private schematic saves and uploads. It intentionally never
     * overlaps the client's config/buildedit/import source folder.
     */
    public static Path canonicalPlayerDirectory(ServerPlayer player, BuildEditFileType type) throws IOException {
        Path base = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
        Path privateRoot = buildEditRoot(base).resolve("private").normalize();
        Path ownerRoot = privateRoot.resolve(player.getUUID().toString()).normalize();
        Path target = ownerRoot.resolve(type.directoryName()).normalize();
        if (!target.startsWith(ownerRoot)) throw new IOException("Invalid private library path.");
        Files.createDirectories(target);
        return target;
    }

    /**
     * The directory whose visible contents determine save-name conflicts. In singleplayer the
     * local import folder is the player's authoritative library, so an old private delivery copy
     * must not keep a name reserved after the player deletes the visible file.
     */
    public static Path saveConflictDirectory(ServerPlayer player, BuildEditFileType type) throws IOException {
        if (!player.level().getServer().isDedicatedServer()
                && player.level().getServer().isSingleplayerOwner(new net.minecraft.server.players.NameAndId(player.getGameProfile()))) {
            return localImportDirectory(type);
        }
        return canonicalPlayerDirectory(player, type);
    }

    /**
     * Local, user-visible import location. This is deliberately separate from the
     * server-owned private library so client sync can never delete saved source files.
     */
    public static Path localImportDirectory(BuildEditFileType type) throws IOException {
        Path importRoot = buildEditRoot(FabricLoader.getInstance().getGameDir()).resolve("import").normalize();
        Path target = importRoot.resolve(type.directoryName()).normalize();
        if (!target.startsWith(importRoot)) {
            throw new IOException("Invalid local import path.");
        }
        Files.createDirectories(target);
        return target;
    }

    private static Set<Path> storageBases(MinecraftServer server) {
        Set<Path> bases = new LinkedHashSet<>();
        bases.add(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize());
        bases.add(server.getServerDirectory().toAbsolutePath().normalize());
        return bases;
    }

    private static Path buildEditRoot(Path base) {
        return base.toAbsolutePath().normalize().resolve("config").resolve("buildedit").normalize();
    }

    private static void addDirectories(List<LibraryDirectory> directories, Path libraryRoot) {
        Path normalizedRoot = libraryRoot.toAbsolutePath().normalize();
        for (BuildEditFileType type : BuildEditFileType.values()) {
            directories.add(new LibraryDirectory(type, normalizedRoot.resolve(type.directoryName())));
        }
    }

    /**
     * Legacy uploads are not a shared library. They are only available when their
     * owner identifier matches the authenticated player selected above.
     */
    private static void addLegacyUploadDirectories(List<LibraryDirectory> directories, Path base,
                                                   Set<String> ownerIdentifiers) {
        Path uploadedRoot = base.toAbsolutePath().normalize().resolve("schematics").resolve("uploaded").normalize();
        for (String identifier : ownerIdentifiers) {
            Path ownerUploadRoot = uploadedRoot.resolve(identifier).normalize();
            if (ownerUploadRoot.startsWith(uploadedRoot) && Files.isDirectory(ownerUploadRoot)) {
                addFlatUploadDirectories(directories, ownerUploadRoot);
            }
        }
    }

    private static void addNestedLegacyUploadDirectories(List<LibraryDirectory> directories, Path libraryRoot,
                                                         Set<String> ownerIdentifiers) {
        for (BuildEditFileType type : BuildEditFileType.values()) {
            Path typeRoot = libraryRoot.resolve(type.directoryName()).normalize();
            Path uploadedRoot = typeRoot.resolve("uploaded").normalize();
            for (String identifier : ownerIdentifiers) {
                Path ownerUploadRoot = uploadedRoot.resolve(identifier).normalize();
                if (ownerUploadRoot.startsWith(uploadedRoot) && Files.isDirectory(ownerUploadRoot)) {
                    directories.add(new LibraryDirectory(type, ownerUploadRoot));
                }
            }
        }
    }

    private static void addFlatUploadDirectories(List<LibraryDirectory> directories, Path uploadRoot) {
        for (BuildEditFileType type : BuildEditFileType.values()) {
            directories.add(new LibraryDirectory(type, uploadRoot));
        }
    }

    private static Set<String> privateLibraryNames(Path privateRoot, ServerPlayer player) {
        return privateLibraryNames(privateRoot, player.getUUID(), player.getGameProfile().name());
    }

    static Set<String> privateLibraryNames(Path privateRoot, UUID ownerId, String profileName) {
        Path normalizedPrivateRoot = privateRoot.toAbsolutePath().normalize();
        String ownerIdString = ownerId.toString();
        String displayName = sanitizeLibraryName(profileName, ownerIdString);
        Properties registry = loadOwnerRegistry(normalizedPrivateRoot.resolve(OWNER_REGISTRY_FILE));
        String aliasesKey = "owner." + ownerIdString + OWNER_ALIASES_SUFFIX;
        Set<String> aliases = parseAliases(registry.getProperty(aliasesKey, ""));
        boolean changed = aliases.add(displayName);
        changed |= !displayName.equals(registry.getProperty("owner." + ownerIdString + OWNER_DISPLAY_NAME_SUFFIX));
        registry.setProperty(aliasesKey, String.join(",", aliases));
        registry.setProperty("owner." + ownerIdString + OWNER_DISPLAY_NAME_SUFFIX, displayName);
        if (changed) {
            saveOwnerRegistry(normalizedPrivateRoot.resolve(OWNER_REGISTRY_FILE), registry);
        }

        Set<String> libraries = new LinkedHashSet<>();
        // The UUID directory is canonical. Name directories are retained as mapped legacy aliases.
        libraries.add(ownerIdString);
        libraries.addAll(aliases);
        return libraries;
    }

    private static Properties loadOwnerRegistry(Path registryPath) {
        Properties registry = new Properties();
        if (!Files.isRegularFile(registryPath)) {
            return registry;
        }
        try (var input = Files.newInputStream(registryPath)) {
            registry.load(input);
        } catch (IOException exception) {
            BuildEdit.LOGGER.warn("BuildEdit could not read private library owner registry {}", registryPath, exception);
        }
        return registry;
    }

    private static void saveOwnerRegistry(Path registryPath, Properties registry) {
        try {
            Files.createDirectories(registryPath.getParent());
            Path temporaryPath = registryPath.resolveSibling(registryPath.getFileName() + ".tmp");
            try (var output = Files.newOutputStream(temporaryPath)) {
                registry.store(output, "BuildEdit private library ownership registry");
            }
            try {
                Files.move(temporaryPath, registryPath, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicMoveFailed) {
                Files.move(temporaryPath, registryPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            BuildEdit.LOGGER.warn("BuildEdit could not store private library owner registry {}", registryPath, exception);
        }
    }

    private static Set<String> parseAliases(String serializedAliases) {
        Set<String> aliases = new LinkedHashSet<>();
        for (String candidate : serializedAliases.split(",")) {
            if (isSafeLibraryName(candidate)) {
                aliases.add(candidate);
            }
        }
        return aliases;
    }

    private static void ensureDirectories(List<LibraryDirectory> directories) {
        for (LibraryDirectory directory : directories) {
            try {
                Files.createDirectories(directory.path());
            } catch (IOException exception) {
                BuildEdit.LOGGER.warn("BuildEdit could not create library directory {}", directory.path(), exception);
            }
        }
    }

    private static String sanitizeLibraryName(String name, String fallback) {
        String sanitized = name == null ? "" : name.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.isBlank() ? fallback : sanitized;
    }

    private static boolean isSafeLibraryName(String name) {
        return !name.isBlank()
                && !".".equals(name)
                && !"..".equals(name)
                && name.equals(sanitizeLibraryName(name, ""));
    }

    private static void logDirectories(String scope, List<LibraryDirectory> directories) {
        for (LibraryDirectory directory : directories) {
            BuildEdit.LOGGER.debug("BuildEdit {} {}: {}", scope, directory.type().directoryName(), directory.path());
        }
    }

    public record LibraryDirectory(BuildEditFileType type, Path path) {
        public LibraryDirectory {
            path = path.toAbsolutePath().normalize();
        }
    }
}
