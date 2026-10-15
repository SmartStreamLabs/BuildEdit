package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.undo.UndoManager;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class BuildScheduler {
    private static final List<String> WORLDEDIT_LOCKED_COMMANDS = List.of(
            "wand", "pos1", "pos2", "paste", "copy", "cut", "undo", "redo", "schem"
    );

    private final Map<UUID, BuildJob> jobsById = new HashMap<>();
    private final Map<UUID, UUID> jobIdByOwner = new HashMap<>();
    private final Map<UUID, ClearBlocksJob> clearJobsById = new HashMap<>();
    private final Map<UUID, UUID> clearJobIdByOwner = new HashMap<>();
    private final UndoManager undoManager = new UndoManager();

    public BuildJob start(ServerPlayer player, SchematicPreview preview) throws BuildEditException {
        if (jobsById.size() + clearJobsById.size() >= BuildEditConfig.maxActiveBuilds()) {
            throw new BuildEditException("Too many active BuildEdit jobs are already running.");
        }
        if (isBusy(player)) {
            throw new BuildEditException("You already have an active build job.");
        }

        List<PlacementBlock> blocks = preview.transformedBlocks();
        if (blocks.isEmpty()) {
            throw new BuildEditException("The preview contains no blocks to place.");
        }
        boolean undoEnabled = BuildEditConfig.enableUndo() && blocks.size() <= BuildEditConfig.maxUndoBlocks();

        BuildJob job = new BuildJob(
                UUID.randomUUID(),
                player.getUUID(),
                preview.schematic().name(),
                player.level.dimension(),
                preview.anchor(),
                blocks,
                preview.speed(),
                undoEnabled
        );
        jobsById.put(job.id(), job);
        jobIdByOwner.put(player.getUUID(), job.id());
        if (!undoEnabled) {
            player.displayClientMessage(Component.literal("This placement is too large for undo.")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        player.displayClientMessage(Component.literal("Please wait - schematic placement is still running. Do not use WorldEdit yet.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(job.placementWarning(), true);
        return job;
    }

    public ClearBlocksJob startClearBlocks(ServerPlayer player, List<net.minecraft.core.BlockPos> positions)
            throws BuildEditException {
        if (jobsById.size() + clearJobsById.size() >= BuildEditConfig.maxActiveBuilds()) {
            throw new BuildEditException("Too many active BuildEdit jobs are already running.");
        }
        if (isBusy(player)) {
            throw new BuildEditException("You already have an active BuildEdit job.");
        }
        if (positions.isEmpty()) {
            throw new BuildEditException("Your WorldEdit selection contains no blocks.");
        }

        ClearBlocksJob job = new ClearBlocksJob(
                UUID.randomUUID(),
                player.getUUID(),
                player.level.dimension(),
                positions,
                player.position(),
                BuildEditConfig.blocksPerTick()
        );
        clearJobsById.put(job.id(), job);
        clearJobIdByOwner.put(player.getUUID(), job.id());
        player.displayClientMessage(Component.literal("Clearblocks started. Blocks will drop at your feet.")
                .withStyle(ChatFormatting.YELLOW), false);
        player.displayClientMessage(job.progressMessage(), true);
        return job;
    }

    public Optional<BuildJob> jobFor(ServerPlayer player) {
        UUID jobId = jobIdByOwner.get(player.getUUID());
        return jobId == null ? Optional.empty() : Optional.ofNullable(jobsById.get(jobId));
    }

    public Optional<ClearBlocksJob> clearJobFor(ServerPlayer player) {
        UUID jobId = clearJobIdByOwner.get(player.getUUID());
        return jobId == null ? Optional.empty() : Optional.ofNullable(clearJobsById.get(jobId));
    }

    public boolean isBusy(ServerPlayer player) {
        return jobFor(player).isPresent() || clearJobFor(player).isPresent();
    }

    public boolean cancel(ServerPlayer player) {
        UUID jobId = jobIdByOwner.remove(player.getUUID());
        if (jobId != null) {
            BuildJob job = jobsById.remove(jobId);
            if (job != null) {
                undoManager.push(player.getUUID(), job.createUndoRecord());
                notifyPlacementFailed(player);
            }
            return true;
        }

        UUID clearJobId = clearJobIdByOwner.remove(player.getUUID());
        if (clearJobId != null) {
            ClearBlocksJob job = clearJobsById.remove(clearJobId);
            if (job != null) {
                notifyClearCancelled(player);
            }
            return true;
        }
        return false;
    }

    public void pause(ServerPlayer player) throws BuildEditException {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            job.get().pause();
            return;
        }
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElseThrow(() -> new BuildEditException("You do not have an active build job."));
        clearJob.pause();
    }

    public void resume(ServerPlayer player) throws BuildEditException {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            job.get().resume();
            return;
        }
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElseThrow(() -> new BuildEditException("You do not have an active build job."));
        clearJob.resume();
    }

    public void speed(ServerPlayer player, int speed) throws BuildEditException {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            job.get().setSpeed(speed);
            return;
        }
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElseThrow(() -> new BuildEditException("You do not have an active build job."));
        clearJob.setSpeed(speed);
    }

    public UndoRecord undo(ServerPlayer player) throws BuildEditException {
        return undo(player, player);
    }

    public UndoRecord undo(ServerPlayer requester, ServerPlayer target) throws BuildEditException {
        if (isBusy(requester)) {
            throw new BuildEditException("Finish, pause, or cancel the active build before undoing.");
        }
        if (isBusy(target)) {
            throw new BuildEditException("That player still has an active build job.");
        }
        return undoManager.startUndo(requester, target, BuildEditConfig.blocksPerTick());
    }

    public String status(ServerPlayer player) {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            return job.get().statusText();
        }
        Optional<ClearBlocksJob> clearJob = clearJobFor(player);
        if (clearJob.isPresent()) {
            return clearJob.get().statusText();
        }
        return undoManager.status(player);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick(event.getServer());
    }

    public void tick(net.minecraft.server.MinecraftServer server) {
        List<BuildJob> completed = new ArrayList<>();
        Iterator<BuildJob> iterator = jobsById.values().iterator();
        while (iterator.hasNext()) {
            BuildJob job = iterator.next();
            if (job.tick(server)) {
                completed.add(job);
                iterator.remove();
                jobIdByOwner.remove(job.ownerId());
            }
        }

        List<ClearBlocksJob> completedClearJobs = new ArrayList<>();
        Iterator<ClearBlocksJob> clearIterator = clearJobsById.values().iterator();
        while (clearIterator.hasNext()) {
            ClearBlocksJob job = clearIterator.next();
            if (job.tick(server)) {
                completedClearJobs.add(job);
                clearIterator.remove();
                clearJobIdByOwner.remove(job.ownerId());
            }
        }

        for (BuildJob job : completed) {
            undoManager.push(job.ownerId(), job.createUndoRecord());
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) {
                if (job.failed()) {
                    notifyPlacementFailed(owner);
                } else {
                    owner.displayClientMessage(Component.literal("Schematic placement complete.")
                            .withStyle(ChatFormatting.GREEN), false);
                    playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.9F, 1.0F);
                }
            }
        }

        for (ClearBlocksJob job : completedClearJobs) {
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) {
                if (job.failed()) {
                    notifyClearCancelled(owner);
                } else {
                    owner.displayClientMessage(Component.literal("Clearblocks complete. Removed "
                            + job.clearedBlocks() + " blocks and dropped " + job.droppedItems() + " items.")
                            .withStyle(ChatFormatting.GREEN), false);
                    playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.9F, 1.0F);
                }
            }
        }

        undoManager.tick(server);
    }

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        if (!BuildEditConfig.blockWorldEditDuringPlacement()) {
            return;
        }

        CommandSourceStack source = event.getParseResults().getContext().getSource();
        String command = event.getParseResults().getReader().getString();
        if (shouldBlockCommand(source, command)) {
            event.setCanceled(true);
        }
    }

    public boolean shouldBlockCommand(CommandSourceStack source, String command) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ignored) {
            return false;
        }
        if (!isBusy(player)) {
            return false;
        }

        if (!isLockedWorldEditCommand(command)) {
            return false;
        }

        player.displayClientMessage(Component.literal("Wait until the BuildEdit schematic is finished placing.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(Component.literal("BuildEdit placing - wait")
                .withStyle(ChatFormatting.RED), true);
        return true;
    }

    private static boolean isLockedWorldEditCommand(String command) {
        String normalized = command.trim().toLowerCase(java.util.Locale.ROOT);
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        String first = normalized.split("\\s+", 2)[0];
        for (String locked : WORLDEDIT_LOCKED_COMMANDS) {
            if (first.equals(locked) || first.equals("/" + locked) || first.startsWith(locked + ":")) {
                return true;
            }
        }
        return false;
    }

    private static void notifyPlacementFailed(ServerPlayer player) {
        player.displayClientMessage(Component.literal("Schematic placement failed or was cancelled.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(Component.literal("Schematic placement failed or was cancelled.")
                .withStyle(ChatFormatting.RED), true);
        playConfiguredSound(player, BuildEditConfig.errorSound(), SoundEvents.NOTE_BLOCK_BASS, 0.9F, 0.6F);
    }

    private static void notifyClearCancelled(ServerPlayer player) {
        player.displayClientMessage(Component.literal("Clearblocks failed or was cancelled.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(Component.literal("Clearblocks cancelled")
                .withStyle(ChatFormatting.RED), true);
        playConfiguredSound(player, BuildEditConfig.errorSound(), SoundEvents.NOTE_BLOCK_BASS, 0.9F, 0.6F);
    }

    private static void playConfiguredSound(ServerPlayer player, String configuredSound,
                                            SoundEvent fallback, float volume, float pitch) {
        if (!BuildEditConfig.playCompletionSound()) {
            return;
        }
        SoundEvent sound = fallback;
        try {
            SoundEvent configured = Registry.SOUND_EVENT.get(new ResourceLocation(configuredSound));
            if (configured != null) {
                sound = configured;
            }
        } catch (Exception ignored) {
            sound = fallback;
        }
        player.level.playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, volume, pitch);
    }
}

