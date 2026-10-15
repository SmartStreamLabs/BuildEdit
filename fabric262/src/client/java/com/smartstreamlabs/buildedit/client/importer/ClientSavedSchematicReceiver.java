package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.network.SavedSchematicChunkPayload;
import com.smartstreamlabs.buildedit.network.SavedSchematicFinishPayload;
import com.smartstreamlabs.buildedit.network.SavedSchematicStartPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Receives only the saving player's schematic and commits it into that client's import folder. */
public final class ClientSavedSchematicReceiver {
    private static final Map<UUID, Receiving> RECEIVING = new HashMap<>();

    private ClientSavedSchematicReceiver() {
    }

    public static void begin(SavedSchematicStartPayload payload) {
        cancel(payload.id());
        try {
            Path directory = ClientImportManager.importRoot().resolve(payload.type().directoryName()).normalize();
            Files.createDirectories(directory);
            Path target = directory.resolve(payload.fileName()).normalize();
            if (!target.startsWith(directory) || !target.getParent().equals(directory)) {
                throw new IOException("Unsafe local schematic path.");
            }
            Path temporary = Files.createTempFile(directory, ".buildedit-save-", ".tmp");
            RECEIVING.put(payload.id(), new Receiving(payload, target, temporary, Files.newOutputStream(temporary),
                    MessageDigest.getInstance("SHA-256")));
        } catch (Exception exception) {
            BuildEdit.LOGGER.warn("BuildEdit could not prepare local saved schematic {}", payload.fileName(), exception);
            message("Could not prepare your local import folder for " + payload.fileName() + ".", ChatFormatting.RED);
        }
    }

    public static void chunk(SavedSchematicChunkPayload payload) {
        Receiving receiving = RECEIVING.get(payload.id());
        if (receiving == null) {
            return;
        }
        try {
            if (receiving.received + payload.data().length > receiving.payload.totalBytes()) {
                throw new IOException("Received too much schematic data.");
            }
            receiving.output.write(payload.data());
            receiving.digest.update(payload.data());
            receiving.received += payload.data().length;
        } catch (Exception exception) {
            abort(payload.id(), receiving, exception);
        }
    }

    public static void finish(SavedSchematicFinishPayload payload) {
        Receiving receiving = RECEIVING.remove(payload.id());
        if (receiving == null) {
            return;
        }
        try {
            receiving.output.close();
            String actualHash = java.util.HexFormat.of().formatHex(receiving.digest.digest());
            if (receiving.received != receiving.payload.totalBytes()
                    || !actualHash.equalsIgnoreCase(receiving.payload.sha256())) {
                throw new IOException("Saved schematic integrity check failed.");
            }
            try {
                Files.move(receiving.temporary, receiving.target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicMoveFailed) {
                Files.move(receiving.temporary, receiving.target, StandardCopyOption.REPLACE_EXISTING);
            }
            message("Saved " + receiving.payload.fileName() + " to your local BuildEdit import folder.", ChatFormatting.GREEN);
        } catch (Exception exception) {
            abort(payload.id(), receiving, exception);
        }
    }

    private static void cancel(UUID id) {
        Receiving receiving = RECEIVING.remove(id);
        if (receiving != null) {
            receiving.closeAndDelete();
        }
    }

    private static void abort(UUID id, Receiving receiving, Exception exception) {
        RECEIVING.remove(id);
        receiving.closeAndDelete();
        BuildEdit.LOGGER.warn("BuildEdit could not save schematic {} into the local import folder",
                receiving.payload.fileName(), exception);
        message("Could not save " + receiving.payload.fileName() + " into your local import folder.", ChatFormatting.RED);
    }

    private static void message(String text, ChatFormatting color) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.sendSystemMessage(Component.literal("BuildEdit: " + text).withStyle(color));
        }
    }

    private static final class Receiving {
        private final SavedSchematicStartPayload payload;
        private final Path target;
        private final Path temporary;
        private final OutputStream output;
        private final MessageDigest digest;
        private long received;

        private Receiving(SavedSchematicStartPayload payload, Path target, Path temporary, OutputStream output,
                          MessageDigest digest) {
            this.payload = payload;
            this.target = target;
            this.temporary = temporary;
            this.output = output;
            this.digest = digest;
        }

        private void closeAndDelete() {
            try {
                output.close();
            } catch (IOException ignored) {
            }
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
            }
        }
    }
}
