package com.smartstreamlabs.buildedit.upload;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import com.smartstreamlabs.buildedit.schematic.BuildEditPaths;
import com.smartstreamlabs.buildedit.schematic.SchematicParser;
import com.smartstreamlabs.buildedit.schematic.PrivateLibraryService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded streamed uploads, always owned by the authenticated ServerPlayer UUID. */
public final class SchematicUploadService {
    public static final int MAX_CHUNK_BYTES = 24 * 1024;
    private static final long TIMEOUT_TICKS = 20L * 60L;
    private final SchematicParser parser = new SchematicParser();
    private final Map<UUID, Upload> uploads = new HashMap<>();

    public synchronized BeginResult begin(ServerPlayer player, UUID id, String fileName, BuildEditFileType type,
                                          long totalBytes, String expectedHash, long gameTime) throws BuildEditException {
        if (!BuildEditConfig.allowClientSchematicUploads()) throw new BuildEditException("Uploads are disabled on this server.");
        if (uploads.containsKey(player.getUUID())) throw new BuildEditException("Another BuildEdit upload is already running.");
        if (!safeFileName(fileName) || !type.acceptsFileName(fileName)) throw new BuildEditException("Unsupported or unsafe upload filename.");
        if (expectedHash == null || !expectedHash.matches("[0-9a-fA-F]{64}")) throw new BuildEditException("Invalid upload checksum.");
        if (totalBytes <= 0 || totalBytes > BuildEditConfig.schematicUploadMaxBytes()) {
            throw new BuildEditException("Upload rejected: file exceeds the server limit of "
                    + (BuildEditConfig.schematicUploadMaxBytes() / 1024 / 1024) + " MiB.");
        }
        try {
            Path destinationRoot = BuildEditPaths.canonicalPlayerDirectory(player, type);
            Path destination = destinationRoot.resolve(fileName).normalize();
            if (!destination.startsWith(destinationRoot) || !destination.getParent().equals(destinationRoot)) {
                throw new BuildEditException("Unsafe upload path.");
            }
            if (Files.isRegularFile(destination)) {
                if (sha256(destination).equalsIgnoreCase(expectedHash)) return BeginResult.present();
            }
            Path tempRoot = destinationRoot.getParent().resolve(".uploads").normalize();
            Files.createDirectories(tempRoot);
            String extension = fileName.substring(fileName.lastIndexOf('.'));
            Path temporary = tempRoot.resolve(id + extension).normalize();
            if (!temporary.startsWith(tempRoot)) throw new BuildEditException("Unsafe temporary upload path.");
            uploads.put(player.getUUID(), new Upload(id, fileName, totalBytes, expectedHash, destination, temporary,
                    Files.newOutputStream(temporary), gameTime));
            BuildEdit.LOGGER.info("BuildEdit upload started: {} (expected {} bytes) for authenticated UUID {}. Resolved owner root: {}",
                    fileName, totalBytes, player.getUUID(), destinationRoot.getParent());
            return BeginResult.allow();
        } catch (IOException exception) {
            throw new BuildEditException("Could not prepare secure upload storage.", exception);
        }
    }

    public synchronized void chunk(ServerPlayer player, UUID id, byte[] data, long gameTime) throws BuildEditException {
        Upload upload = require(player, id);
        if (data.length == 0 || data.length > MAX_CHUNK_BYTES || upload.received + data.length > upload.totalBytes) {
            cancel(player.getUUID());
            throw new BuildEditException("Invalid upload chunk.");
        }
        try {
            upload.output.write(data);
            upload.received += data.length;
            upload.lastTick = gameTime;
        } catch (IOException exception) {
            cancel(player.getUUID());
            throw new BuildEditException("Upload write failed.", exception);
        }
    }

    public synchronized String finish(ServerPlayer player, UUID id, long gameTime) throws BuildEditException {
        Upload upload = require(player, id);
        try {
            upload.output.close();
            boolean hashMatch = upload.received == upload.totalBytes
                    && sha256(upload.temporary).equalsIgnoreCase(upload.expectedHash);
            BuildEdit.LOGGER.info("BuildEdit upload received: {} (expected {} bytes, received {} bytes, hash match: {})",
                    upload.fileName, upload.totalBytes, upload.received, hashMatch ? "YES" : "NO");
            if (!hashMatch) {
                throw new BuildEditException("Upload integrity check failed.");
            }
            parser.validateUploadedFile(player.getServer(), upload.temporary);
            try {
                Files.move(upload.temporary, upload.destination, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailed) {
                Files.move(upload.temporary, upload.destination, StandardCopyOption.REPLACE_EXISTING);
            }
            uploads.remove(player.getUUID());
            BuildEdit.LOGGER.info("BuildEdit Auto Sync server commit complete: {} for {}", upload.fileName,
                    player.getUUID());
            PrivateLibraryService.INSTANCE.refresh(player);
            String commandName = upload.fileName.substring(0, upload.fileName.lastIndexOf('.'));
            boolean indexed = PrivateLibraryService.INSTANCE.contains(player, commandName);
            BuildEdit.LOGGER.info("BuildEdit Auto Sync private library refreshed: {} indexed={}", upload.fileName, indexed);
            BuildEdit.LOGGER.info("BuildEdit uploaded {} for {} ({}). Final schematic path: {}. File exists: {}. Indexed: {}",
                    upload.fileName, player.getGameProfile().getName(), player.getUUID(), upload.destination,
                    Files.isRegularFile(upload.destination) ? "YES" : "NO", indexed ? "YES" : "NO");
            return upload.fileName;
        } catch (BuildEditException exception) {
            cancel(player.getUUID());
            throw exception;
        } catch (Exception exception) {
            cancel(player.getUUID());
            BuildEdit.LOGGER.warn("BuildEdit rejected upload {} from {}", upload.fileName, player.getGameProfile().getName(), exception);
            throw new BuildEditException("Invalid schematic: parser could not read " + upload.fileName + ".");
        }
    }

    public synchronized void cancel(UUID playerId) {
        Upload upload = uploads.remove(playerId);
        if (upload == null) return;
        try { upload.output.close(); } catch (IOException ignored) { }
        try { Files.deleteIfExists(upload.temporary); } catch (IOException ignored) { }
    }

    public synchronized boolean cancel(ServerPlayer player, UUID id) {
        Upload upload = uploads.get(player.getUUID());
        if (upload == null || !upload.id.equals(id)) {
            return false;
        }
        cancel(player.getUUID());
        return true;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        long tick = event.getServer().getTickCount();
        java.util.List<UUID> expired = uploads.entrySet().stream()
                .filter(entry -> tick - entry.getValue().lastTick > TIMEOUT_TICKS)
                .map(Map.Entry::getKey).toList();
        expired.forEach(this::cancel);
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        cancel(event.getEntity().getUUID());
    }

    private Upload require(ServerPlayer player, UUID id) throws BuildEditException {
        Upload upload = uploads.get(player.getUUID());
        if (upload == null || !upload.id.equals(id)) throw new BuildEditException("No matching upload is active.");
        return upload;
    }

    private static boolean safeFileName(String fileName) {
        return fileName != null && !fileName.isBlank() && fileName.length() <= 128
                && !fileName.contains("..") && fileName.indexOf('/') < 0 && fileName.indexOf('\\') < 0
                && fileName.indexOf(':') < 0 && fileName.chars().noneMatch(Character::isISOControl);
    }

    public static String sha256(Path file) throws IOException {
        try (var input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[32 * 1024];
            for (int read; (read = input.read(buffer)) >= 0;) digest.update(buffer, 0, read);
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.GeneralSecurityException exception) {
            throw new IOException("SHA-256 unavailable", exception);
        }
    }

    public record BeginResult(boolean accepted, boolean alreadyPresent) {
        static BeginResult allow() { return new BeginResult(true, false); }
        static BeginResult present() { return new BeginResult(false, true); }
    }

    private static final class Upload {
        private final UUID id; private final String fileName; private final long totalBytes; private final String expectedHash;
        private final Path destination; private final Path temporary; private final OutputStream output;
        private long received; private long lastTick;
        private Upload(UUID id, String fileName, long totalBytes, String expectedHash, Path destination, Path temporary,
                       OutputStream output, long lastTick) {
            this.id=id; this.fileName=fileName; this.totalBytes=totalBytes; this.expectedHash=expectedHash;
            this.destination=destination; this.temporary=temporary; this.output=output; this.lastTick=lastTick;
        }
    }
}
