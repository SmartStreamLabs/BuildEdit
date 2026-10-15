package com.smartstreamlabs.buildedit.undo;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public final class UndoManager {
    private final Map<UUID, Deque<UndoRecord>> historyByPlayer = new HashMap<>();
    private final Map<UUID, UndoTask> activeUndoByPlayer = new HashMap<>();

    public void push(UUID playerId, UndoRecord record) {
        if (!BuildEditConfig.enableUndo() || record.blocks().isEmpty()) {
            return;
        }
        pruneExpired(playerId);
        Deque<UndoRecord> history = historyByPlayer.computeIfAbsent(playerId, ignored -> new ArrayDeque<>());
        history.addFirst(record);
        while (history.size() > BuildEditConfig.maxUndoHistoryPerPlayer()) {
            history.removeLast();
        }
    }

    public UndoRecord startUndo(ServerPlayer requester, ServerPlayer target, int speed) throws BuildEditException {
        if (!BuildEditConfig.enableUndo()) {
            throw new BuildEditException("Undo is disabled in the BuildEdit config.");
        }
        if (!requester.getUUID().equals(target.getUUID())
                && (!BuildEditConfig.allowAdminsUndoOthers()
                || !requester.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))) {
            throw new BuildEditException("You cannot undo another player's BuildEdit placement.");
        }
        if (activeUndoByPlayer.containsKey(target.getUUID())) {
            throw new BuildEditException("An undo is already running for that player.");
        }

        pruneExpired(target.getUUID());
        Deque<UndoRecord> history = historyByPlayer.get(target.getUUID());
        if (history == null || history.isEmpty()) {
            throw new BuildEditException("No BuildEdit history is available to undo.");
        }

        UndoRecord record = history.removeFirst();
        activeUndoByPlayer.put(target.getUUID(), new UndoTask(target.getUUID(), record, speed));
        return record;
    }

    public boolean hasActiveUndo(ServerPlayer player) {
        return activeUndoByPlayer.containsKey(player.getUUID());
    }

    public String status(ServerPlayer player) {
        UndoTask task = activeUndoByPlayer.get(player.getUUID());
        return task == null ? null : task.statusText();
    }

    public void tick(MinecraftServer server) {
        Iterator<Map.Entry<UUID, UndoTask>> iterator = activeUndoByPlayer.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, UndoTask> entry = iterator.next();
            UndoTask task = entry.getValue();
            if (task.tick(server)) {
                iterator.remove();
                ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
                if (owner != null) {
                    owner.displayClientMessage(Component.literal("BuildEdit placement undone.")
                            .withStyle(ChatFormatting.GREEN), false);
                    if (task.leftoverCount > 0) {
                        owner.displayClientMessage(Component.literal("BuildEdit warning: undo finished with "
                                        + task.leftoverCount + " possible leftover placed blocks. undoTotalPositions="
                                        + task.record.blocks().size() + ", undoRestoredPositions="
                                        + task.restoredPositions + ", skippedPositions=" + task.skippedPositions
                                        + ", missingChunks=" + task.missingChunks)
                                .withStyle(ChatFormatting.YELLOW), false);
                    }
                    playSound(owner, "minecraft:block.note_block.pling", SoundEvents.NOTE_BLOCK_PLING.value(), 0.8F, 1.2F);
                }
            }
        }
    }

    private void pruneExpired(UUID playerId) {
        int minutes = BuildEditConfig.undoExpiresAfterMinutes();
        if (minutes <= 0) {
            return;
        }
        Deque<UndoRecord> history = historyByPlayer.get(playerId);
        if (history == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - minutes * 60_000L;
        history.removeIf(record -> record.createdAtMillis() < cutoff);
    }

    private static void playSound(ServerPlayer player, String configuredSound,
                                  SoundEvent fallback, float volume, float pitch) {
        SoundEvent sound = fallback;
        try {
            SoundEvent configured = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(configuredSound));
            if (configured != null) {
                sound = configured;
            }
        } catch (Exception ignored) {
            sound = fallback;
        }
        player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, volume, pitch);
    }

    private static final class UndoTask {
        private final UUID ownerId;
        private final UndoRecord record;
        private final int speed;
        private int cursor;
        private int ticks;
        private int restoredPositions;
        private int skippedPositions;
        private int missingChunks;
        private int leftoverCount = -1;

        private UndoTask(UUID ownerId, UndoRecord record, int speed) {
            this.ownerId = ownerId;
            this.record = record;
            this.speed = Math.max(1, speed);
            this.cursor = record.blocks().size() - 1;
        }

        private boolean tick(MinecraftServer server) {
            ticks++;
            ServerLevel level = server.getLevel(record.dimension());
            if (level == null) {
                missingChunks += Math.max(0, cursor + 1);
                return true;
            }

            int restored = 0;
            while (restored < speed && cursor >= 0) {
                SavedBlock saved = record.blocks().get(cursor--);
                tryRestore(level, saved);
                restored++;
            }

            if (cursor < 0) {
                leftoverCount = verifyLeftovers(level);
            }

            ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
            if (owner != null && ticks % 10 == 0) {
                owner.displayClientMessage(Component.literal(statusText()).withStyle(ChatFormatting.AQUA), true);
            }

            return cursor < 0;
        }

        private void tryRestore(ServerLevel level, SavedBlock saved) {
            if (level.isOutsideBuildHeight(saved.pos())) {
                skippedPositions++;
                return;
            }
            try {
                level.getChunkAt(saved.pos());
            } catch (Exception exception) {
                missingChunks++;
                return;
            }

            if (shouldSkipChangedPosition(level, saved)) {
                skippedPositions++;
                return;
            }

            try {
                level.setBlock(saved.pos(), saved.state(), Block.UPDATE_ALL);
                BlockEntityNbt.apply(level, saved.pos(), saved.blockEntityTag());
                restoredPositions++;
            } catch (Exception exception) {
                skippedPositions++;
            }
        }

        private boolean shouldSkipChangedPosition(ServerLevel level, SavedBlock saved) {
            if (!BuildEditConfig.skipChangedBlocks() || BuildEditConfig.forceRestoreChangedBlocks()) {
                return false;
            }
            BlockState current = level.getBlockState(saved.pos());
            if (saved.placedState() == null) {
                return false;
            }
            if (current.equals(saved.placedState())) {
                return false;
            }
            if (current.getBlock() == saved.placedState().getBlock()) {
                return false;
            }
            return true;
        }

        private int verifyLeftovers(ServerLevel level) {
            int leftovers = 0;
            for (SavedBlock saved : record.blocks()) {
                if (saved.placedState() == null || level.isOutsideBuildHeight(saved.pos())) {
                    continue;
                }
                BlockState current = level.getBlockState(saved.pos());
                if (!saved.state().equals(saved.placedState())
                        && (current.equals(saved.placedState())
                        || current.getBlock() == saved.placedState().getBlock())) {
                    leftovers++;
                }
            }
            return leftovers;
        }

        private String statusText() {
            int total = record.blocks().size();
            int processed = total - Math.max(0, cursor + 1);
            double percent = total == 0 ? 100.0D : processed * 100.0D / total;
            int remaining = Math.max(0, total - processed);
            int seconds = (int) Math.ceil(remaining / (double) speed / 20.0D);
            return "Undoing placement... " + String.format("%.1f", percent)
                    + "% (" + restoredPositions + "/" + total
                    + " restored, skipped=" + skippedPositions
                    + ", missingChunks=" + missingChunks + "), ETA " + seconds + "s";
        }
    }
}
