package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.SchematicManifestPayload;
import com.smartstreamlabs.buildedit.network.SchematicRemoveStatusPayload;
import com.smartstreamlabs.buildedit.network.UploadBeginPayload;
import com.smartstreamlabs.buildedit.network.UploadCancelPayload;
import com.smartstreamlabs.buildedit.network.UploadChunkPayload;
import com.smartstreamlabs.buildedit.network.UploadFinishPayload;
import com.smartstreamlabs.buildedit.network.UploadStatusPayload;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import com.smartstreamlabs.buildedit.upload.SchematicUploadService;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Watches only BuildEdit's local import folders. Files are debounced, checked for
 * a stable size/mtime, hashed off-thread and uploaded through the secure upload protocol.
 * Local folders are source-only: synchronization never deletes a local schematic.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientImportManager {
    private static final long QUIET_PERIOD_NANOS = TimeUnit.MILLISECONDS.toNanos(1_250L);
    private static final long STABILITY_WAIT_MILLIS = 250L;
    private static final int MAX_STABILITY_RETRIES = 6;
    private static final int CHUNKS_PER_TICK = 4;
    private static final int TRANSFER_QUEUE_CAPACITY = 8;
    private static final long WATCHER_RESTART_DELAY_NANOS = TimeUnit.SECONDS.toNanos(10L);
    private static final long FAILED_WATCHER_RECONCILE_NANOS = TimeUnit.MINUTES.toNanos(5L);

    private static final ExecutorService IO_WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "BuildEdit Import Sync");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<Path, DirtyFile> DIRTY_FILES = new ConcurrentHashMap<>();
    private static final Map<Path, LocalMetadata> LOCAL_METADATA = new ConcurrentHashMap<>();
    private static final Map<Path, String> FAILED_HASHES = new ConcurrentHashMap<>();
    private static final Map<Path, SyncTiming> SYNC_TIMINGS = new ConcurrentHashMap<>();
    private static final Map<WatchKey, Path> WATCH_DIRECTORIES = new ConcurrentHashMap<>();
    private static final Map<Path, BuildEditFileType> DIRECTORY_TYPES = new ConcurrentHashMap<>();
    private static final Map<RemoteKey, RemoteManifestEntry> REMOTE_MANIFEST = new HashMap<>();
    private static final ArrayDeque<LocalFile> UPLOAD_QUEUE = new ArrayDeque<>();
    private static final Set<Path> QUEUED_PATHS = ConcurrentHashMap.newKeySet();

    private static volatile boolean watcherStarted;
    private static volatile boolean watcherClosed;
    private static volatile boolean watcherFailed;
    private static volatile boolean shutdownHookRegistered;
    private static volatile boolean watcherRequestedReconcile;
    private static volatile long nextWatcherRestartNanos;
    private static volatile long nextFailedWatcherReconcileNanos;
    private static WatchService watchService;
    private static Thread watcherThread;
    private static boolean connected;
    private static boolean manifestReady;
    private static boolean manifestRequested;
    private static boolean rescanAfterManifest;
    private static boolean queuedRescan;
    private static String queuedFilter = "";
    private static boolean queuedManual;
    private static DiscoverySource queuedDiscoverySource = DiscoverySource.STARTUP;
    private static Future<ScanResult> scanFuture;
    private static Future<PrepareResult> prepareFuture;
    private static LocalFile active;
    private static UUID activeId;
    private static UploadTransfer transfer;
    private static boolean cancellingUpload;
    private static SyncSummary summary;

    private ClientImportManager() {
    }

    public static Path importRoot() {
        return FMLPaths.CONFIGDIR.get().resolve(BuildEdit.MOD_ID).resolve("import").toAbsolutePath().normalize();
    }

    public static void start() {
        synchronized (ClientImportManager.class) {
            if (watcherClosed || watcherThread != null && watcherThread.isAlive()) {
                return;
            }
            if (nextWatcherRestartNanos > System.nanoTime()) {
                return;
            }
            try {
                ensureDirectories();
                closeWatchService();
                WATCH_DIRECTORIES.clear();
                DIRECTORY_TYPES.clear();
                WatchService createdWatchService = FileSystems.getDefault().newWatchService();
                for (BuildEditFileType type : BuildEditFileType.values()) {
                    Path directory = importRoot().resolve(type.directoryName()).toAbsolutePath().normalize();
                    registerDirectory(createdWatchService, directory, type);
                }
                watchService = createdWatchService;
                watcherStarted = true;
                watcherFailed = false;
                nextWatcherRestartNanos = 0L;
                watcherThread = new Thread(() -> watchLoop(createdWatchService), "BuildEdit Import Watcher");
                watcherThread.setDaemon(true);
                watcherThread.start();
                if (!shutdownHookRegistered) {
                    Runtime.getRuntime().addShutdownHook(new Thread(ClientImportManager::shutdown,
                            "BuildEdit Import Watcher Shutdown"));
                    shutdownHookRegistered = true;
                }
                BuildEdit.LOGGER.info("BuildEdit Import Watcher active: true. Registered {} directories under {}",
                        WATCH_DIRECTORIES.size(), importRoot());
            } catch (IOException exception) {
                watcherStarted = false;
                watcherFailed = true;
                nextWatcherRestartNanos = System.nanoTime() + WATCHER_RESTART_DELAY_NANOS;
                watcherRequestedReconcile = true;
                BuildEdit.LOGGER.warn("BuildEdit local import watcher could not start; recovery reconciliation is enabled.", exception);
            }
        }
    }

    public static void shutdown() {
        watcherClosed = true;
        watcherStarted = false;
        watcherFailed = false;
        UploadTransfer currentTransfer = transfer;
        if (currentTransfer != null) {
            currentTransfer.cancel();
        }
        closeWatchService();
        IO_WORKER.shutdownNow();
    }

    private static void closeWatchService() {
        WatchService current = watchService;
        watchService = null;
        if (current == null) {
            return;
        }
        try {
            current.close();
        } catch (IOException ignored) {
        }
    }

    private static void registerDirectory(WatchService service, Path directory, BuildEditFileType type) throws IOException {
        Files.createDirectories(directory);
        WatchKey key = directory.register(service, StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE);
        WATCH_DIRECTORIES.put(key, directory);
        DIRECTORY_TYPES.put(directory, type);
        BuildEdit.LOGGER.info("BuildEdit Import Watcher registered [{}]: {}", type.name(), directory);
    }

    public static void ensureDirectories() {
        for (BuildEditFileType type : BuildEditFileType.values()) {
            try {
                Files.createDirectories(importRoot().resolve(type.directoryName()));
            } catch (IOException exception) {
                BuildEdit.LOGGER.warn("BuildEdit could not create client import folder", exception);
            }
        }
    }

    /** Manual fallback: force a full reconciliation through the same automatic sync backend. */
    public static void requestImport(String requestedFile) {
        start();
        requestReconcile(requestedFile == null ? "" : requestedFile.trim(), true, DiscoverySource.MANUAL);
    }

    public static void tick() {
        start();
        boolean nowConnected = isConnected();
        if (nowConnected && !connected) {
            connected = true;
            manifestReady = false;
            manifestRequested = false;
            REMOTE_MANIFEST.clear();
            summary = new SyncSummary(false);
            rescanAfterManifest = true;
            requestManifest();
        } else if (!nowConnected && connected) {
            resetConnectionState();
        }
        if (!connected) {
            return;
        }

        if (watcherRequestedReconcile) {
            watcherRequestedReconcile = false;
            requestReconcile("", false, DiscoverySource.FALLBACK);
        }
        if (watcherFailed && System.nanoTime() >= nextFailedWatcherReconcileNanos) {
            nextFailedWatcherReconcileNanos = System.nanoTime() + FAILED_WATCHER_RECONCILE_NANOS;
            BuildEdit.LOGGER.warn("BuildEdit local import watcher is unavailable; running recovery reconciliation.");
            requestReconcile("", false, DiscoverySource.FALLBACK);
        }
        completeScan();
        completePreparation();
        processOneStableDirtyFile();
        drainTransfer();
        startNextUpload();
        reportCompletedSummary();
    }

    public static void handleManifest(SchematicManifestPayload payload) {
        if (!isConnected()) {
            return;
        }
        REMOTE_MANIFEST.clear();
        for (SchematicManifestPayload.Entry entry : payload.entries()) {
            REMOTE_MANIFEST.put(new RemoteKey(entry.type(), entry.fileName()),
                    new RemoteManifestEntry(entry.fileName(), entry.sha256().toLowerCase(Locale.ROOT)));
        }
        manifestReady = true;
        manifestRequested = false;
        if (rescanAfterManifest) {
            rescanAfterManifest = false;
            startScan(queuedFilter, queuedManual,
                    queuedManual ? DiscoverySource.MANUAL : queuedDiscoverySource);
            queuedFilter = "";
            queuedManual = false;
            queuedDiscoverySource = DiscoverySource.STARTUP;
        }
    }

    public static void handleStatus(UploadStatusPayload status) {
        if (active == null || activeId == null || !activeId.equals(status.id())) {
            return;
        }
        if (!status.accepted()) {
            finishActive(status.alreadyPresent(), status.message());
            return;
        }
        if (status.readyForData()) {
            startTransfer();
            return;
        }
        finishActive(false, status.message());
    }

    /** Kept for the existing network endpoint; upload completion uses the same state machine. */
    public static void handleFinished(UploadStatusPayload status) {
        handleStatus(status);
    }

    public static void handleRemovalStatus(SchematicRemoveStatusPayload status) {
        BuildEdit.LOGGER.debug("BuildEdit ignored obsolete schematic removal status for {}.", status.fileName());
    }

    private static void requestReconcile(String requestedFile, boolean manual, DiscoverySource discoverySource) {
        if (!connected) {
            if (manual) {
                message("Connect to a world before synchronizing local schematics.", ChatFormatting.YELLOW);
            }
            return;
        }
        if (!manifestReady) {
            rescanAfterManifest = true;
            queuedFilter = requestedFile;
            queuedManual |= manual;
            queuedDiscoverySource = discoverySource;
            requestManifest();
            return;
        }
        startScan(requestedFile, manual, discoverySource);
    }

    private static void requestManifest() {
        if (manifestRequested || !isConnected()) {
            return;
        }
        manifestRequested = true;
        BuildEditNetworking.requestSchematicManifest();
    }

    private static void startScan(String requestedFile, boolean manual, DiscoverySource discoverySource) {
        if (scanFuture != null) {
            queuedRescan = true;
            queuedFilter = requestedFile;
            queuedManual |= manual;
            queuedDiscoverySource = discoverySource;
            return;
        }
        if (summary == null) {
            summary = new SyncSummary(manual);
        } else {
            summary.manual |= manual;
        }
        String filter = requestedFile == null ? "" : requestedFile.trim();
        scanFuture = IO_WORKER.submit(() -> scanImportFolders(filter, discoverySource));
    }

    private static ScanResult scanImportFolders(String requestedFile, DiscoverySource discoverySource) {
        List<DiscoveredFile> files = new ArrayList<>();
        int ignored = 0;
        for (BuildEditFileType type : BuildEditFileType.values()) {
            Path directory = importRoot().resolve(type.directoryName());
            try (var stream = Files.list(directory)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    String fileName = file.getFileName().toString();
                    if (isTemporary(fileName) || !type.acceptsFileName(fileName)) {
                        ignored++;
                        continue;
                    }
                    if (requestedFile.isBlank() || matchesRequestedFile(fileName, requestedFile)) {
                        files.add(new DiscoveredFile(file.toAbsolutePath().normalize(), type));
                    }
                }
            } catch (IOException exception) {
                BuildEdit.LOGGER.warn("BuildEdit could not scan local import directory {}", directory, exception);
            }
        }
        files.sort(Comparator.comparing(file -> file.path().getFileName().toString(), String.CASE_INSENSITIVE_ORDER));
        return new ScanResult(files, ignored, requestedFile, discoverySource);
    }

    private static void completeScan() {
        if (scanFuture == null || !scanFuture.isDone()) {
            return;
        }
        try {
            ScanResult result = scanFuture.get();
            if (result.files().isEmpty() && summary != null && summary.manual) {
                message(result.requestedFile().isBlank()
                        ? "No supported files found in config/buildedit/import."
                        : "No local import file matches " + result.requestedFile() + ".", ChatFormatting.YELLOW);
            }
            for (DiscoveredFile file : result.files()) {
                if (summary != null && summary.manual) {
                    FAILED_HASHES.remove(file.path());
                }
                markDirty(file.path(), file.type(), result.discoverySource());
            }
            BuildEdit.LOGGER.debug("BuildEdit local sync scan found {} supported files and ignored {} files under {}",
                    result.files().size(), result.ignored(), importRoot());
        } catch (Exception exception) {
            BuildEdit.LOGGER.warn("BuildEdit local sync scan failed", exception);
            message("Could not scan the local import folder.", ChatFormatting.RED);
        } finally {
            scanFuture = null;
        }
        if (queuedRescan) {
            boolean manual = queuedManual;
            String filter = queuedFilter;
            queuedRescan = false;
            queuedManual = false;
            queuedFilter = "";
            DiscoverySource discoverySource = queuedDiscoverySource;
            queuedDiscoverySource = DiscoverySource.STARTUP;
            startScan(filter, manual, discoverySource);
        }
    }

    private static void processOneStableDirtyFile() {
        if (prepareFuture != null || !manifestReady) {
            return;
        }
        if (summary == null) {
            summary = new SyncSummary(false);
        }
        long now = System.nanoTime();
        Map.Entry<Path, DirtyFile> candidate = DIRTY_FILES.entrySet().stream()
                .filter(entry -> now - entry.getValue().lastEventNanos() >= QUIET_PERIOD_NANOS)
                .min(Comparator.comparingLong(entry -> entry.getValue().lastEventNanos()))
                .orElse(null);
        if (candidate == null || !DIRTY_FILES.remove(candidate.getKey(), candidate.getValue())) {
            return;
        }
        SyncTiming timing = SYNC_TIMINGS.get(candidate.getKey());
        if (timing != null) {
            timing.debounceComplete(System.nanoTime());
        }
        LocalMetadata cached = LOCAL_METADATA.get(candidate.getKey());
        prepareFuture = IO_WORKER.submit(() -> prepare(candidate.getKey(), candidate.getValue(), cached));
    }

    private static PrepareResult prepare(Path path, DirtyFile dirty, LocalMetadata cached) {
        try {
            if (!Files.isRegularFile(path)) {
                return PrepareResult.removed(path, dirty);
            }
            BasicFileAttributes first = Files.readAttributes(path, BasicFileAttributes.class);
            Thread.sleep(STABILITY_WAIT_MILLIS);
            BasicFileAttributes second = Files.readAttributes(path, BasicFileAttributes.class);
            if (first.size() != second.size() || first.lastModifiedTime().toMillis() != second.lastModifiedTime().toMillis()) {
                return PrepareResult.retry(path, dirty, "file is still being written");
            }
            SyncTiming timing = SYNC_TIMINGS.get(path);
            if (timing != null) {
                timing.fileStable(System.nanoTime());
            }
            LocalMetadata metadata = new LocalMetadata(second.size(), second.lastModifiedTime().toMillis(), "");
            boolean reusedHash = cached != null && cached.size() == metadata.size()
                    && cached.modifiedMillis() == metadata.modifiedMillis();
            String hash = reusedHash ? cached.sha256() : SchematicUploadService.sha256(path);
            if (timing != null) {
                timing.hashComplete(System.nanoTime(), reusedHash);
            }
            return PrepareResult.ready(new LocalFile(path, dirty.type(), new LocalMetadata(metadata.size(), metadata.modifiedMillis(), hash)));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return PrepareResult.retry(path, dirty, "sync worker interrupted");
        } catch (IOException exception) {
            return PrepareResult.retry(path, dirty, "file is temporarily unavailable");
        }
    }

    private static void completePreparation() {
        if (prepareFuture == null || !prepareFuture.isDone()) {
            return;
        }
        try {
            PrepareResult result = prepareFuture.get();
            if (result.removed()) {
                LOCAL_METADATA.remove(result.path());
                FAILED_HASHES.remove(result.path());
                SYNC_TIMINGS.remove(result.path());
                return;
            }
            if (result.retry()) {
                if (result.dirty().attempts() < MAX_STABILITY_RETRIES) {
                    DIRTY_FILES.putIfAbsent(result.path(), new DirtyFile(result.dirty().type(), System.nanoTime(),
                            result.dirty().attempts() + 1));
                } else {
                    BuildEdit.LOGGER.warn("BuildEdit did not synchronize {} because it never became stable: {}",
                            result.path().getFileName(), result.reason());
                }
                return;
            }
            LocalFile file = result.file();
            LOCAL_METADATA.put(file.path(), file.metadata());
            RemoteKey remoteKey = new RemoteKey(file.type(), file.path().getFileName().toString());
            RemoteManifestEntry remoteEntry = REMOTE_MANIFEST.get(remoteKey);
            String remoteHash = remoteEntry == null ? null : remoteEntry.sha256();
            if (file.metadata().sha256().equalsIgnoreCase(remoteHash)) {
                if (summary != null) {
                    summary.unchanged++;
                }
                FAILED_HASHES.remove(file.path());
                completeTiming(file.path(), "already synchronized");
                return;
            }
            String failedHash = FAILED_HASHES.get(file.path());
            if (file.metadata().sha256().equalsIgnoreCase(failedHash)) {
                SYNC_TIMINGS.remove(file.path());
                return;
            }
            if (QUEUED_PATHS.add(file.path())) {
                UPLOAD_QUEUE.add(file);
                if (summary != null) {
                    if (remoteHash == null) {
                        summary.newFiles++;
                    } else {
                        summary.updatedFiles++;
                    }
                }
            }
        } catch (Exception exception) {
            BuildEdit.LOGGER.warn("BuildEdit local sync preparation failed", exception);
        } finally {
            prepareFuture = null;
        }
    }

    private static void startNextUpload() {
        if (active != null || !connected) {
            return;
        }
        while (!UPLOAD_QUEUE.isEmpty()) {
            LocalFile next = UPLOAD_QUEUE.removeFirst();
            QUEUED_PATHS.remove(next.path());
            if (!matchesCurrentMetadata(next)) {
                markDirty(next.path(), next.type());
                continue;
            }
            try {
                active = next;
                activeId = UUID.randomUUID();
                SyncTiming timing = SYNC_TIMINGS.get(next.path());
                if (timing != null) {
                    timing.uploadStarted(System.nanoTime());
                }
                BuildEditNetworking.beginUpload(new UploadBeginPayload(activeId, next.path().getFileName().toString(), next.type(),
                        next.metadata().size(), next.metadata().sha256()));
                actionBar("Syncing " + next.path().getFileName() + "...");
                return;
            } catch (Exception exception) {
                FAILED_HASHES.put(next.path(), next.metadata().sha256());
                if (summary != null) {
                    summary.failed++;
                }
                message("Could not sync " + next.path().getFileName() + ".", ChatFormatting.RED);
                active = null;
                activeId = null;
            }
        }
    }

    private static boolean matchesCurrentMetadata(LocalFile file) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file.path(), BasicFileAttributes.class);
            return attributes.size() == file.metadata().size()
                    && attributes.lastModifiedTime().toMillis() == file.metadata().modifiedMillis();
        } catch (IOException exception) {
            return false;
        }
    }

    private static void startTransfer() {
        if (active == null || activeId == null || transfer != null) {
            return;
        }
        transfer = new UploadTransfer(active.path());
        UploadTransfer current = transfer;
        IO_WORKER.execute(current::read);
    }

    private static void drainTransfer() {
        UploadTransfer current = transfer;
        if (current == null || activeId == null) {
            return;
        }
        if (current.failure() != null && !cancellingUpload) {
            cancellingUpload = true;
            current.cancel();
            BuildEditNetworking.cancelUpload(new UploadCancelPayload(activeId));
            return;
        }
        for (int index = 0; index < CHUNKS_PER_TICK; index++) {
            byte[] chunk = current.poll();
            if (chunk == null) {
                break;
            }
            BuildEditNetworking.sendUploadChunk(new UploadChunkPayload(activeId, chunk));
        }
        if (current.finished() && current.isEmpty() && !current.finishSent()) {
            current.markFinishSent();
            BuildEditNetworking.finishUpload(new UploadFinishPayload(activeId));
        }
    }

    private static void finishActive(boolean alreadyPresent, String serverMessage) {
        LocalFile completed = active;
        if (completed == null) {
            return;
        }
        UploadTransfer current = transfer;
        if (current != null) {
            current.cancel();
        }
        if (alreadyPresent) {
            REMOTE_MANIFEST.put(new RemoteKey(completed.type(), completed.path().getFileName().toString()),
                    new RemoteManifestEntry(completed.path().getFileName().toString(), completed.metadata().sha256()));
            if (summary != null) {
                summary.unchanged++;
            }
            completeTiming(completed.path(), "server confirmed matching private-library file");
        } else if (serverMessage != null && serverMessage.toLowerCase(Locale.ROOT).startsWith("imported ")) {
            REMOTE_MANIFEST.put(new RemoteKey(completed.type(), completed.path().getFileName().toString()),
                    new RemoteManifestEntry(completed.path().getFileName().toString(), completed.metadata().sha256()));
            FAILED_HASHES.remove(completed.path());
            if (summary != null) {
                summary.synced.add(completed.path().getFileName().toString());
            }
            completeTiming(completed.path(), "server commit and library refresh confirmed");
        } else {
            FAILED_HASHES.put(completed.path(), completed.metadata().sha256());
            if (summary != null) {
                summary.failed++;
            }
            String detail = cancellingUpload && current != null && current.failure() != null
                    ? current.failure() : serverMessage;
            message("Could not sync " + completed.path().getFileName() + ": " + concise(detail), ChatFormatting.RED);
            SyncTiming timing = SYNC_TIMINGS.remove(completed.path());
            if (timing != null) {
                BuildEdit.LOGGER.warn("BuildEdit Auto Sync [{}] failed after {}: {}", completed.path().getFileName(),
                        timing.totalSeconds(System.nanoTime()), concise(detail));
            }
        }
        active = null;
        activeId = null;
        transfer = null;
        cancellingUpload = false;
        startNextUpload();
    }

    private static void reportCompletedSummary() {
        if (summary == null || active != null || transfer != null || !UPLOAD_QUEUE.isEmpty() || prepareFuture != null
                || scanFuture != null || !DIRTY_FILES.isEmpty()) {
            return;
        }
        if (summary.synced.size() == 1 && summary.newFiles + summary.updatedFiles == 1 && !summary.manual) {
            message("Synced " + summary.synced.get(0), ChatFormatting.GREEN);
        } else if (summary.newFiles > 0 || summary.updatedFiles > 0 || summary.removed > 0 || summary.manual || summary.failed > 0) {
            String text = "Schematic sync complete: " + summary.newFiles + " new, " + summary.updatedFiles
                    + " updated, " + summary.removed + " removed, " + summary.unchanged + " unchanged";
            if (summary.failed > 0) {
                text += ", " + summary.failed + " failed";
            }
            message(text + ".", summary.failed > 0 ? ChatFormatting.YELLOW : ChatFormatting.GREEN);
        }
        summary = null;
    }

    private static void resetConnectionState() {
        connected = false;
        manifestReady = false;
        manifestRequested = false;
        rescanAfterManifest = false;
        REMOTE_MANIFEST.clear();
        FAILED_HASHES.clear();
        UPLOAD_QUEUE.clear();
        QUEUED_PATHS.clear();
        if (transfer != null) {
            transfer.cancel();
        }
        transfer = null;
        active = null;
        activeId = null;
        cancellingUpload = false;
        summary = null;
    }

    private static void markDirty(Path path, BuildEditFileType type) {
        markDirty(path, type, DiscoverySource.WATCHER);
    }

    private static void markDirty(Path path, BuildEditFileType type, DiscoverySource discoverySource) {
        Path normalizedPath = path.toAbsolutePath().normalize();
        long now = System.nanoTime();
        SYNC_TIMINGS.compute(normalizedPath, (ignored, timing) -> {
            if (timing == null) {
                SyncTiming created = new SyncTiming(normalizedPath, discoverySource, now);
                BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] {} detected via {}. Debounce started.",
                        type.name(), normalizedPath.getFileName(), discoverySource.label());
                return created;
            }
            timing.recordChange(discoverySource, now);
            return timing;
        });
        DIRTY_FILES.compute(normalizedPath, (ignored, dirty) -> new DirtyFile(type, now,
                dirty == null ? 0 : dirty.attempts()));
    }

    private static void watchLoop(WatchService service) {
        while (!watcherClosed) {
            WatchKey key;
            try {
                key = service.take();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                if (!watcherClosed) {
                    watcherStopped("watcher thread was interrupted", exception);
                }
                return;
            } catch (Exception exception) {
                if (!watcherClosed) {
                    watcherStopped("WatchService stopped unexpectedly", exception);
                }
                return;
            }
            Path directory = WATCH_DIRECTORIES.get(key);
            BuildEditFileType type = DIRECTORY_TYPES.get(directory);
            if (directory != null && type != null) {
                for (WatchEvent<?> event : key.pollEvents()) {
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                        watcherRequestedReconcile = true;
                        BuildEdit.LOGGER.warn("BuildEdit Import Watcher overflow in {}; scheduling one recovery reconciliation.",
                                directory);
                        continue;
                    }
                    if (!(event.context() instanceof Path relativePath)) {
                        continue;
                    }
                    Path file = directory.resolve(relativePath).toAbsolutePath().normalize();
                    String fileName = file.getFileName().toString();
                    if (isTemporary(fileName) || !type.acceptsFileName(fileName)) {
                        continue;
                    }
                    if (event.kind() == StandardWatchEventKinds.ENTRY_DELETE) {
                        DIRTY_FILES.remove(file);
                        LOCAL_METADATA.remove(file);
                        FAILED_HASHES.remove(file);
                        SYNC_TIMINGS.remove(file);
                    } else {
                        markDirty(file, type, DiscoverySource.WATCHER);
                    }
                }
            }
            if (!key.reset()) {
                Path invalidDirectory = WATCH_DIRECTORIES.remove(key);
                if (invalidDirectory != null) {
                    BuildEditFileType invalidType = DIRECTORY_TYPES.get(invalidDirectory);
                    BuildEdit.LOGGER.warn("BuildEdit Import Watcher key became invalid for {}; re-registering it.", invalidDirectory);
                    watcherRequestedReconcile = true;
                    try {
                        registerDirectory(service, invalidDirectory, invalidType);
                    } catch (IOException exception) {
                        watcherStopped("could not re-register " + invalidDirectory, exception);
                        return;
                    }
                }
            }
        }
    }

    private static void watcherStopped(String reason, Exception exception) {
        watcherStarted = false;
        watcherFailed = true;
        nextWatcherRestartNanos = System.nanoTime() + WATCHER_RESTART_DELAY_NANOS;
        nextFailedWatcherReconcileNanos = System.nanoTime();
        watcherRequestedReconcile = true;
        BuildEdit.LOGGER.warn("BuildEdit local import watcher stopped unexpectedly ({}). Falling back to reconciliation and retrying.",
                reason, exception);
    }

    private static boolean isConnected() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.getConnection() != null;
    }

    private static boolean matchesRequestedFile(String fileName, String requested) {
        String normalizedFile = fileName.toLowerCase(Locale.ROOT);
        String normalizedRequest = requested.toLowerCase(Locale.ROOT);
        if (normalizedFile.equals(normalizedRequest)) {
            return true;
        }
        for (BuildEditFileType type : BuildEditFileType.values()) {
            for (String extension : type.extensions()) {
                if (normalizedFile.endsWith(extension)
                        && normalizedFile.substring(0, normalizedFile.length() - extension.length()).equals(normalizedRequest)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isTemporary(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || lower.startsWith("~") || lower.endsWith(".tmp")
                || lower.endsWith(".part") || lower.endsWith(".crdownload");
    }

    private static String concise(String detail) {
        if (detail == null || detail.isBlank()) {
            return "upload failed";
        }
        return detail.length() <= 110 ? detail : detail.substring(0, 107) + "...";
    }

    private static void completeTiming(Path path, String result) {
        SyncTiming timing = SYNC_TIMINGS.remove(path);
        if (timing == null) {
            return;
        }
        long completedAt = System.nanoTime();
        BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] complete via {}: event -> stable {}, stable -> hash {}, "
                        + "hash -> upload {}, upload -> server {}, total {} ({})",
                path.getFileName(), timing.discoverySource.label(), timing.duration(timing.stableAtNanos),
                timing.durationBetween(timing.stableAtNanos, timing.hashAtNanos),
                timing.durationBetween(timing.hashAtNanos, timing.uploadStartedAtNanos),
                timing.durationBetween(timing.uploadStartedAtNanos, completedAt), timing.totalSeconds(completedAt), result);
    }

    private static void message(String text, ChatFormatting color) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(Component.literal("BuildEdit: " + text).withStyle(color), false);
        }
    }

    private static void actionBar(String text) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(Component.literal("BuildEdit: " + text)
                    .withStyle(ChatFormatting.AQUA), true);
        }
    }

    private record DirtyFile(BuildEditFileType type, long lastEventNanos, int attempts) {
    }

    private record LocalMetadata(long size, long modifiedMillis, String sha256) {
    }

    private record DiscoveredFile(Path path, BuildEditFileType type) {
    }

    private record ScanResult(List<DiscoveredFile> files, int ignored, String requestedFile,
                              DiscoverySource discoverySource) {
    }

    private record LocalFile(Path path, BuildEditFileType type, LocalMetadata metadata) {
    }

    private record RemoteKey(BuildEditFileType type, String fileName) {
        private RemoteKey {
            fileName = fileName.toLowerCase(Locale.ROOT);
        }
    }

    private record RemoteManifestEntry(String fileName, String sha256) {
    }

    private record PrepareResult(Path path, DirtyFile dirty, LocalFile file, boolean removed, boolean retry, String reason) {
        private static PrepareResult removed(Path path, DirtyFile dirty) {
            return new PrepareResult(path, dirty, null, true, false, "");
        }

        private static PrepareResult retry(Path path, DirtyFile dirty, String reason) {
            return new PrepareResult(path, dirty, null, false, true, reason);
        }

        private static PrepareResult ready(LocalFile file) {
            return new PrepareResult(file.path(), null, file, false, false, "");
        }
    }

    private static final class SyncSummary {
        private boolean manual;
        private int newFiles;
        private int updatedFiles;
        private int removed;
        private int unchanged;
        private int failed;
        private final List<String> synced = new ArrayList<>();

        private SyncSummary(boolean manual) {
            this.manual = manual;
        }
    }

    private enum DiscoverySource {
        WATCHER("WatchService"),
        STARTUP("startup reconciliation"),
        FALLBACK("recovery reconciliation"),
        MANUAL("manual reconciliation");

        private final String label;

        DiscoverySource(String label) {
            this.label = label;
        }

        private String label() {
            return label;
        }
    }

    /** Per-file timing is diagnostic only; upload behavior stays on the existing shared path. */
    private static final class SyncTiming {
        private final Path path;
        private volatile DiscoverySource discoverySource;
        private final long detectedAtNanos;
        private volatile long stableAtNanos;
        private volatile long hashAtNanos;
        private volatile long uploadStartedAtNanos;

        private SyncTiming(Path path, DiscoverySource discoverySource, long detectedAtNanos) {
            this.path = path;
            this.discoverySource = discoverySource;
            this.detectedAtNanos = detectedAtNanos;
        }

        private void recordChange(DiscoverySource source, long now) {
            if (source == DiscoverySource.WATCHER) {
                discoverySource = source;
            }
            BuildEdit.LOGGER.debug("BuildEdit Auto Sync [{}] coalesced another {} event.", path.getFileName(), source.label());
        }

        private void debounceComplete(long now) {
            BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] debounce complete after {}.", path.getFileName(),
                    durationBetween(detectedAtNanos, now));
        }

        private void fileStable(long now) {
            stableAtNanos = now;
            BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] file stable after {}.", path.getFileName(),
                    duration(now));
        }

        private void hashComplete(long now, boolean reused) {
            hashAtNanos = now;
            BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] hash {} after {}.", path.getFileName(),
                    reused ? "reused from metadata cache" : "complete", durationBetween(stableAtNanos, now));
        }

        private void uploadStarted(long now) {
            uploadStartedAtNanos = now;
            BuildEdit.LOGGER.info("BuildEdit Auto Sync [{}] upload started {} after detection.", path.getFileName(),
                    duration(now));
        }

        private String duration(long now) {
            return durationBetween(detectedAtNanos, now);
        }

        private String totalSeconds(long now) {
            return duration(now);
        }

        private String durationBetween(long start, long end) {
            if (start <= 0L || end <= 0L || end < start) {
                return "n/a";
            }
            return String.format(Locale.ROOT, "%.2fs", (end - start) / 1_000_000_000.0D);
        }
    }

    private static final class UploadTransfer {
        private final Path file;
        private final ArrayBlockingQueue<byte[]> chunks = new ArrayBlockingQueue<>(TRANSFER_QUEUE_CAPACITY);
        private volatile boolean cancelled;
        private volatile boolean finished;
        private volatile boolean finishSent;
        private volatile String failure;

        private UploadTransfer(Path file) {
            this.file = file;
        }

        private void read() {
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[SchematicUploadService.MAX_CHUNK_BYTES];
                for (int read; !cancelled && (read = input.read(buffer)) >= 0;) {
                    byte[] chunk = java.util.Arrays.copyOf(buffer, read);
                    while (!cancelled && !chunks.offer(chunk, 250L, TimeUnit.MILLISECONDS)) {
                        // The client tick drains this bounded queue before more disk data is read.
                    }
                }
            } catch (Exception exception) {
                if (!cancelled) {
                    failure = "could not read local file";
                }
            } finally {
                finished = true;
            }
        }

        private byte[] poll() {
            return chunks.poll();
        }

        private boolean isEmpty() {
            return chunks.isEmpty();
        }

        private boolean finished() {
            return finished;
        }

        private boolean finishSent() {
            return finishSent;
        }

        private void markFinishSent() {
            finishSent = true;
        }

        private String failure() {
            return failure;
        }

        private void cancel() {
            cancelled = true;
        }
    }
}
