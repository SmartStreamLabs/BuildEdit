package com.smartstreamlabs.buildedit.upload;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.SavedSchematicChunkPayload;
import com.smartstreamlabs.buildedit.network.SavedSchematicFinishPayload;
import com.smartstreamlabs.buildedit.network.SavedSchematicStartPayload;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Streams saved schematics back only to the client belonging to the saving player. */
public final class SchematicSaveDeliveryService {
    private static final int CHUNKS_PER_TICK = 4;
    private final Map<UUID, ArrayDeque<Delivery>> queues = new HashMap<>();

    public void enqueue(ServerPlayer player, String fileName, BuildEditFileType type, Path source) throws BuildEditException {
        try {
            long size = Files.size(source);
            if (size <= 0 || size > SavedSchematicStartPayload.MAX_FILE_BYTES) {
                throw new BuildEditException("Saved schematic is too large to copy to the local import folder.");
            }
            queues.computeIfAbsent(player.getUUID(), ignored -> new ArrayDeque<>()).addLast(new Delivery(
                    UUID.randomUUID(), player, fileName, type, source, size, SchematicUploadService.sha256(source)));
        } catch (IOException exception) {
            throw new BuildEditException("Could not prepare the local schematic copy.", exception);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var iterator = queues.entrySet().iterator();
        while (iterator.hasNext()) {
            ArrayDeque<Delivery> queue = iterator.next().getValue();
            Delivery delivery = queue.peekFirst();
            if (delivery == null) {
                iterator.remove();
                continue;
            }
            try {
                if (sendNextChunks(delivery)) {
                    delivery.close();
                    queue.removeFirst();
                }
            } catch (Exception exception) {
                delivery.close();
                queue.removeFirst();
                delivery.player.displayClientMessage(Component.literal("BuildEdit: Saved " + delivery.fileName
                        + " privately, but could not copy it to your local import folder.").withStyle(ChatFormatting.RED), false);
                BuildEdit.LOGGER.warn("BuildEdit could not deliver saved schematic {} to {}", delivery.fileName,
                        delivery.player.getUUID(), exception);
            }
            if (queue.isEmpty()) {
                iterator.remove();
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ArrayDeque<Delivery> queue = queues.remove(event.getEntity().getUUID());
        if (queue != null) {
            queue.forEach(Delivery::close);
        }
    }

    private static boolean sendNextChunks(Delivery delivery) throws IOException {
        if (!delivery.started) {
            delivery.input = Files.newInputStream(delivery.source);
            delivery.started = true;
            BuildEditNetworking.sendSavedSchematicStart(delivery.player, new SavedSchematicStartPayload(
                    delivery.id, delivery.fileName, delivery.type, delivery.totalBytes, delivery.sha256));
        }
        for (int chunk = 0; chunk < CHUNKS_PER_TICK; chunk++) {
            byte[] buffer = new byte[SchematicUploadService.MAX_CHUNK_BYTES];
            int read = delivery.input.read(buffer);
            if (read < 0) {
                if (delivery.sent != delivery.totalBytes) {
                    throw new IOException("Saved schematic changed during delivery.");
                }
                BuildEditNetworking.sendSavedSchematicFinish(delivery.player, new SavedSchematicFinishPayload(delivery.id));
                return true;
            }
            if (delivery.sent + read > delivery.totalBytes) {
                throw new IOException("Saved schematic grew during delivery.");
            }
            byte[] data = read == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, read);
            BuildEditNetworking.sendSavedSchematicChunk(delivery.player, new SavedSchematicChunkPayload(delivery.id, data));
            delivery.sent += read;
        }
        return false;
    }

    private static final class Delivery {
        private final UUID id;
        private final ServerPlayer player;
        private final String fileName;
        private final BuildEditFileType type;
        private final Path source;
        private final long totalBytes;
        private final String sha256;
        private InputStream input;
        private long sent;
        private boolean started;

        private Delivery(UUID id, ServerPlayer player, String fileName, BuildEditFileType type, Path source,
                         long totalBytes, String sha256) {
            this.id = id;
            this.player = player;
            this.fileName = fileName;
            this.type = type;
            this.source = source;
            this.totalBytes = totalBytes;
            this.sha256 = sha256;
        }

        private void close() {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                }
                input = null;
            }
        }
    }
}
