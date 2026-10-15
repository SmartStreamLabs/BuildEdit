package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.biome.BiomePaletteUpdateTask;
import com.smartstreamlabs.buildedit.biome.BiomePlacement;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.WorldEditProgressPayload;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.undo.UndoManager;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class BuildScheduler {
    private static final String PLACEMENT_MODE_KEY = "buildeditPlacementMode";
    private static final String FLOOR_HEIGHT_KEY = "buildeditFloorByFloorHeight";
    private static final List<String> WORLDEDIT_LOCKED_COMMANDS = List.of(
            "wand", "pos1", "pos2", "paste", "copy", "cut", "undo", "redo", "schem"
    );

    private final Map<UUID, BuildJob> jobsById = new LinkedHashMap<>();
    private final Map<UUID, LinkedHashSet<UUID>> jobIdsByOwner = new HashMap<>();
    private final Map<UUID, ClearBlocksJob> clearJobsById = new HashMap<>();
    private final Map<UUID, UUID> clearJobIdByOwner = new HashMap<>();
    private final Map<UUID, CollapseJob> collapseJobsById = new HashMap<>();
    private final Map<UUID, UUID> collapseJobIdByOwner = new HashMap<>();
    private final Map<UUID, CountNearJob> countJobsById = new HashMap<>();
    private final Map<UUID, UUID> countJobIdByOwner = new HashMap<>();
    private final Map<UUID, WorldEditPerformanceJob> worldEditJobsByOwner = new HashMap<>();
    private final Map<UUID, BiomePlacement> biomePlacementByBuildId = new HashMap<>();
    private final Map<UUID, BiomePaletteUpdateTask> biomeTasksByBuildId = new HashMap<>();
    private final Map<UUID, BiomeCompletion> biomeCompletionsByBuildId = new LinkedHashMap<>();
    private final UndoManager undoManager = new UndoManager();
    private final PlacementBudgetController budgetController = new PlacementBudgetController();

    public BuildJob start(ServerPlayer player, SchematicPreview preview) throws BuildEditException {
        return start(player, preview, null);
    }

    /** Starts a normal placement, optionally followed by its server-side real-biome palette update. */
    public BuildJob start(ServerPlayer player, SchematicPreview preview, BiomePlacement biomePlacement)
            throws BuildEditException {
        if (activeJobCount() >= BuildEditConfig.maxActiveBuilds()) {
            throw new BuildEditException("Too many active BuildEdit jobs are already running.");
        }
        if (hasExclusiveOperation(player)) {
            throw new BuildEditException("Finish the active non-placement operation before starting another build.");
        }

        List<PlacementBlock> blocks = preview.transformedBlocks();
        if (preview.schematic().name().startsWith("river/")) {
            // Retaining banks and the carved bed must exist before any source-water update can run.
            blocks = new ArrayList<>(blocks);
            blocks.sort(Comparator.comparingInt((PlacementBlock block) -> block.state().is(Blocks.WATER) ? 1 : 0)
                    .thenComparingInt(PlacementBlock::getY)
                    .thenComparingInt(PlacementBlock::getX)
                    .thenComparingInt(PlacementBlock::getZ));
        }
        if (blocks.isEmpty() && biomePlacement == null) {
            throw new BuildEditException("The preview contains no blocks to place.");
        }
        boolean undoEnabled = BuildEditConfig.enableUndo() && blocks.size() <= BuildEditConfig.maxUndoBlocks();

        PlacementMode mode = modeFor(player);
        BuildEditChangeSet changeSet = new BuildEditChangeSet(preview.schematic().name(), blocks,
                preview.schematic().externalData().transformed(preview.transform(), preview.schematic().size()));
        BuildJob job = new BuildJob(
                UUID.randomUUID(),
                player.getUUID(),
                preview.schematic().name(),
                player.level().dimension(),
                preview.anchor(),
                changeSet,
                preview.speed(),
                mode,
                floorHeightFor(player),
                undoEnabled
        );
        jobsById.put(job.id(), job);
        jobIdsByOwner.computeIfAbsent(player.getUUID(), ignored -> new LinkedHashSet<>()).add(job.id());
        if (biomePlacement != null) {
            biomePlacementByBuildId.put(job.id(), biomePlacement);
            biomeTasksByBuildId.put(job.id(), new BiomePaletteUpdateTask(biomePlacement));
        }
        if (!undoEnabled) {
            player.displayClientMessage(Component.literal("This placement is too large for undo.")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        player.displayClientMessage(Component.literal("BuildEdit placement started. Active placements: "
                        + buildJobCount(player) + ". Progress is shown on the left side of your screen.")
                .withStyle(ChatFormatting.YELLOW), false);
        return job;
    }

    public ClearBlocksJob startClearBlocks(ServerPlayer player, List<net.minecraft.core.BlockPos> positions)
            throws BuildEditException {
        if (activeJobCount() >= BuildEditConfig.maxActiveBuilds()) {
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
                player.level().dimension(),
                positions,
                player.position(),
                BuildEditConfig.blocksPerTick(),
                modeFor(player)
        );
        clearJobsById.put(job.id(), job);
        clearJobIdByOwner.put(player.getUUID(), job.id());
        player.displayClientMessage(Component.literal("Clearblocks started. Blocks will drop at your feet.")
                .withStyle(ChatFormatting.YELLOW), false);
        player.displayClientMessage(job.progressMessage(), true);
        return job;
    }

    public Optional<BuildJob> jobFor(ServerPlayer player) {
        return latestJobFor(player.getUUID());
    }

    /** Number of concurrently running schematic placements owned by this player. */
    public int buildJobCount(ServerPlayer player) {
        return buildJobCount(player.getUUID());
    }

    public Optional<ClearBlocksJob> clearJobFor(ServerPlayer player) {
        UUID jobId = clearJobIdByOwner.get(player.getUUID());
        return jobId == null ? Optional.empty() : Optional.ofNullable(clearJobsById.get(jobId));
    }

    public Optional<CollapseJob> collapseJobFor(ServerPlayer player) {
        UUID id = collapseJobIdByOwner.get(player.getUUID());
        return id == null ? Optional.empty() : Optional.ofNullable(collapseJobsById.get(id));
    }

    /** Called by a persistent compound fragment only after its permanent world blocks were stored. */
    public void onCollapseFragmentSettled(UUID collapseId, List<com.smartstreamlabs.buildedit.undo.SavedBlock> destinations) {
        CollapseJob job = collapseJobsById.get(collapseId);
        if (job != null) job.fragmentSettled(destinations);
    }

    public void onCollapseFragmentImpact(UUID collapseId, net.minecraft.core.BlockPos position, int mass) {
        CollapseJob job = collapseJobsById.get(collapseId);
        if (job != null) job.fragmentImpact(position, mass);
    }

    public CollapseJob startCollapse(ServerPlayer player, List<net.minecraft.core.BlockPos> positions) throws BuildEditException {
        return startCollapse(player, positions, player.blockPosition(), CollapseDirection.DOWN, CollapseMode.DOWN);
    }

    public CollapseJob startCollapse(ServerPlayer player, List<net.minecraft.core.BlockPos> positions,
                                     net.minecraft.core.BlockPos origin, CollapseDirection direction) throws BuildEditException {
        return startCollapse(player, positions, origin, direction, CollapseMode.DOWN);
    }

    public CollapseJob startCollapse(ServerPlayer player, List<net.minecraft.core.BlockPos> positions,
                                     net.minecraft.core.BlockPos origin, CollapseDirection direction,
                                     CollapseMode mode) throws BuildEditException {
        if (activeJobCount() >= BuildEditConfig.maxActiveBuilds() || isBusy(player)) throw new BuildEditException("You already have an active BuildEdit job.");
        if (positions.isEmpty()) throw new BuildEditException("There are no blocks to collapse.");
        if (mode == CollapseMode.TOPPLE && !direction.isHorizontal()) {
            throw new BuildEditException("Topple direction must be north, east, south or west.");
        }
        boolean undoEnabled = BuildEditConfig.enableUndo();
        CollapseJob job = new CollapseJob(UUID.randomUUID(), player.getUUID(), player.level().dimension(), positions,
                origin, direction, mode, BuildEditConfig.maxCollapseBlocksPerTick(), undoEnabled);
        collapseJobsById.put(job.id(), job); collapseJobIdByOwner.put(player.getUUID(), job.id());
        return job;
    }

    public CountNearJob startCountNear(ServerPlayer player, ResourceLocation blockId, int radius) throws BuildEditException {
        if (activeJobCount() >= BuildEditConfig.maxActiveBuilds() || isBusy(player)) {
            throw new BuildEditException("You already have an active BuildEdit job.");
        }
        if (!BuiltInRegistries.BLOCK.containsKey(blockId)) {
            throw new BuildEditException("Unknown block: " + blockId);
        }
        CountNearJob job = new CountNearJob(UUID.randomUUID(), player.getUUID(), player.level().dimension(),
                player.blockPosition(), blockId, BuiltInRegistries.BLOCK.get(blockId), radius,
                BuildEditConfig.blocksPerTick(), player.level().getMinBuildHeight(), player.level().getMaxBuildHeight());
        countJobsById.put(job.id(), job);
        countJobIdByOwner.put(player.getUUID(), job.id());
        return job;
    }

    public Optional<CountNearJob> countJobFor(ServerPlayer player) {
        UUID id = countJobIdByOwner.get(player.getUUID());
        return id == null ? Optional.empty() : Optional.ofNullable(countJobsById.get(id));
    }

    public boolean hasWorldEditJob(ServerPlayer player) {
        return worldEditJobsByOwner.containsKey(player.getUUID());
    }

    public WorldEditPerformanceJob beginWorldEditOperation(ServerPlayer player, String sourceCommand) {
        if (hasWorldEditJob(player)) {
            throw new IllegalStateException("A WorldEdit performance operation is already active for this player.");
        }
        if (activeJobCount() >= BuildEditConfig.maxActiveBuilds()) {
            throw new IllegalStateException("Too many active BuildEdit jobs are already running.");
        }

        WorldEditPerformanceJob job = new WorldEditPerformanceJob(
                player.getUUID(),
                player.level().dimension(),
                sourceCommand,
                BuildEditConfig.performanceGlobalMaxBlocksPerTick()
        );
        worldEditJobsByOwner.put(player.getUUID(), job);
        return job;
    }

    public boolean isBusy(ServerPlayer player) {
        return jobFor(player).isPresent() || clearJobFor(player).isPresent() || collapseJobFor(player).isPresent()
                || countJobFor(player).isPresent()
                || hasWorldEditJob(player) || biomeCompletionFor(player.getUUID()).isPresent()
                || undoManager.hasActiveUndo(player);
    }

    /** Returns the current action-bar feedback without exposing scheduler internals to commands. */
    public Component progressMessage(ServerPlayer player) {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            int count = buildJobCount(player);
            return count == 1 ? job.get().placementWarning()
                    : job.get().placementWarning().append(Component.literal(" | " + count + " active builds"));
        }
        BiomeCompletion biomeCompletion = biomeCompletionFor(player.getUUID()).orElse(null);
        if (biomeCompletion != null) {
            return biomeCompletion.task().progressMessage();
        }
        return Component.literal("BuildEdit task is still running.").withStyle(ChatFormatting.AQUA);
    }

    public PlacementMode modeFor(ServerPlayer player) {
        String stored = player.getPersistentData().getString(PLACEMENT_MODE_KEY);
        if (stored == null || stored.isBlank()) {
            return BuildEditConfig.defaultPlacementMode();
        }
        try {
            return PlacementMode.parse(stored);
        } catch (IllegalArgumentException ignored) {
            return BuildEditConfig.defaultPlacementMode();
        }
    }

    public void setMode(ServerPlayer player, PlacementMode mode) {
        player.getPersistentData().putString(PLACEMENT_MODE_KEY, mode.name());
    }

    public int floorHeightFor(ServerPlayer player) {
        int stored = player.getPersistentData().getInt(FLOOR_HEIGHT_KEY);
        return stored > 0 ? stored : BuildEditConfig.floorByFloorDefaultHeight();
    }

    public void setFloorHeight(ServerPlayer player, int floorHeight) {
        player.getPersistentData().putInt(FLOOR_HEIGHT_KEY, Math.max(1, floorHeight));
    }

    public String floorByFloorSummary(ServerPlayer player, SchematicPreview preview) {
        int floorHeight = floorHeightFor(player);
        FloorByFloorPlan plan = FloorByFloorPlan.create(preview.transformedBlocks(), floorHeight);
        return "Floor by Floor: floor height " + floorHeight + " blocks, " + plan.totalFloors()
                + (plan.totalFloors() == 1 ? " floor." : " floors.");
    }

    public boolean cancel(ServerPlayer player) {
        BuildJob selectedJob = jobFor(player).orElse(null);
        if (selectedJob != null) {
            BuildJob job = jobsById.remove(selectedJob.id());
            removeBuildJob(player.getUUID(), selectedJob.id());
            if (job != null) {
                BiomePaletteUpdateTask biomeTask = biomeTasksByBuildId.remove(job.id());
                undoManager.push(player.getUUID(), biomeTask == null
                        ? job.createUndoRecord()
                        : job.createUndoRecord(biomeTask.undoData()));
                biomePlacementByBuildId.remove(job.id());
                BuildEditNetworking.sendWorldEditProgress(player, WorldEditProgressPayload.hide(job.id()));
                notifyPlacementFailed(player);
            }
            return true;
        }

        Map.Entry<UUID, BiomeCompletion> completionEntry = latestBiomeCompletionEntry(player.getUUID()).orElse(null);
        if (completionEntry != null) {
            BiomeCompletion completion = biomeCompletionsByBuildId.remove(completionEntry.getKey());
            undoManager.push(player.getUUID(), completion.job().createUndoRecord(completion.task().undoData()));
            notifyPlacementFailed(player);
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
        UUID collapseId = collapseJobIdByOwner.remove(player.getUUID());
        if (collapseId != null) {
            CollapseJob collapse = collapseJobsById.remove(collapseId);
            if (collapse != null) undoManager.push(player.getUUID(), collapse.createUndoRecord());
            return true;
        }

        UUID countId = countJobIdByOwner.remove(player.getUUID());
        if (countId != null) { countJobsById.remove(countId); return true; }

        WorldEditPerformanceJob worldEditJob = worldEditJobsByOwner.remove(player.getUUID());
        if (worldEditJob != null) {
            worldEditJob.stop();
            BuildEditNetworking.sendWorldEditProgress(player, WorldEditProgressPayload.hide());
            return true;
        }
        return false;
    }

    public boolean stopWorldEditOperation(ServerPlayer player) {
        WorldEditPerformanceJob job = worldEditJobsByOwner.remove(player.getUUID());
        if (job == null) {
            return false;
        }
        job.stop();
        BuildEditNetworking.sendWorldEditProgress(player, WorldEditProgressPayload.hide());
        return true;
    }

    public void pause(ServerPlayer player) throws BuildEditException {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            job.get().pause();
            BiomePaletteUpdateTask biomeTask = biomeTasksByBuildId.get(job.get().id());
            if (biomeTask != null) {
                biomeTask.pause();
            }
            return;
        }
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElse(null);
        if (clearJob != null) {
            clearJob.pause();
            return;
        }
        CollapseJob collapse = collapseJobFor(player).orElse(null);
        if (collapse != null) { collapse.pause(); return; }
        CountNearJob count = countJobFor(player).orElse(null);
        if (count != null) { count.pause(); return; }
        WorldEditPerformanceJob worldEditJob = worldEditJobsByOwner.get(player.getUUID());
        if (worldEditJob != null) {
            worldEditJob.pause();
            return;
        }
        BiomeCompletion biomeCompletion = biomeCompletionFor(player.getUUID()).orElse(null);
        if (biomeCompletion != null) {
            biomeCompletion.task().pause();
            return;
        }
        undoManager.pause(player);
    }

    public void resume(ServerPlayer player) throws BuildEditException {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            job.get().resume();
            BiomePaletteUpdateTask biomeTask = biomeTasksByBuildId.get(job.get().id());
            if (biomeTask != null) {
                biomeTask.resume();
            }
            return;
        }
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElse(null);
        if (clearJob != null) {
            clearJob.resume();
            return;
        }
        CollapseJob collapse = collapseJobFor(player).orElse(null);
        if (collapse != null) { collapse.resume(); return; }
        CountNearJob count = countJobFor(player).orElse(null);
        if (count != null) { count.resume(); return; }
        WorldEditPerformanceJob worldEditJob = worldEditJobsByOwner.get(player.getUUID());
        if (worldEditJob != null) {
            worldEditJob.resume();
            return;
        }
        BiomeCompletion biomeCompletion = biomeCompletionFor(player.getUUID()).orElse(null);
        if (biomeCompletion != null) {
            biomeCompletion.task().resume();
            return;
        }
        undoManager.resume(player);
    }

    /** Applies a per-tick ceiling to every active placement owned by the player. */
    public int speed(ServerPlayer player, int speed) throws BuildEditException {
        int changed = 0;
        LinkedHashSet<UUID> buildIds = jobIdsByOwner.get(player.getUUID());
        if (buildIds != null) {
            for (UUID id : new ArrayList<>(buildIds)) {
                BuildJob job = jobsById.get(id);
                if (job != null) {
                    job.setSpeed(speed);
                    changed++;
                }
            }
        }
        if (changed > 0) return changed;
        ClearBlocksJob clearJob = clearJobFor(player)
                .orElse(null);
        if (clearJob != null) {
            clearJob.setSpeed(speed);
            return 1;
        }
        CollapseJob collapse = collapseJobFor(player).orElse(null);
        if (collapse != null) { collapse.setSpeed(speed); return 1; }
        CountNearJob count = countJobFor(player).orElse(null);
        if (count != null) { count.setSpeed(speed); return 1; }
        WorldEditPerformanceJob worldEditJob = worldEditJobsByOwner.get(player.getUUID());
        if (worldEditJob != null) {
            worldEditJob.setSpeed(speed);
            return 1;
        }
        if (biomeCompletionFor(player.getUUID()).isPresent()) {
            throw new BuildEditException("The remaining biome synchronization uses a fixed safe speed.");
        }
        undoManager.speed(player, speed);
        return 1;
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
        return undoManager.startUndo(requester, target, BuildEditConfig.blocksPerTick(), modeFor(target));
    }

    /** Starts a targeted restore of the player's latest saved biome conversion only. */
    public UndoRecord resetBiome(ServerPlayer player) throws BuildEditException {
        if (isBusy(player)) {
            throw new BuildEditException("Finish, pause, or cancel the active build before resetting a biome.");
        }
        return undoManager.startBiomeUndo(player, BuildEditConfig.blocksPerTick(), modeFor(player));
    }

    public String status(ServerPlayer player) {
        Optional<BuildJob> job = jobFor(player);
        if (job.isPresent()) {
            int count = buildJobCount(player);
            String concurrent = count > 1 ? ", active placements " + count : "";
            return withSchedulerStats(job.get().statusText() + concurrent);
        }
        Optional<ClearBlocksJob> clearJob = clearJobFor(player);
        if (clearJob.isPresent()) {
            return withSchedulerStats(clearJob.get().statusText());
        }
        if (collapseJobFor(player).isPresent()) return withSchedulerStats(collapseJobFor(player).get().statusText());
        if (countJobFor(player).isPresent()) return withSchedulerStats(countJobFor(player).get().statusText());
        WorldEditPerformanceJob worldEditJob = worldEditJobsByOwner.get(player.getUUID());
        if (worldEditJob != null) {
            return withSchedulerStats(worldEditJob.statusText());
        }
        BiomeCompletion biomeCompletion = biomeCompletionFor(player.getUUID()).orElse(null);
        if (biomeCompletion != null) {
            return withSchedulerStats(biomeCompletion.task().statusText());
        }
        String undo = undoManager.status(player);
        return undo == null ? null : withSchedulerStats(undo);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick(event.getServer());
    }

    public void tick(net.minecraft.server.MinecraftServer server) {
        int globalBudget = budgetController.updateAndGetBudget();
        int performanceOperations = (int) jobsById.values().stream()
                .filter(job -> job.mode() == PlacementMode.PERFORMANCE).count()
                + (int) clearJobsById.values().stream()
                .filter(job -> job.mode() == PlacementMode.PERFORMANCE).count()
                + collapseJobsById.size()
                + countJobsById.size()
                + undoManager.activePerformanceUndoCount();
        performanceOperations += biomeCompletionsByBuildId.size();
        performanceOperations += biomeTasksByBuildId.size();
        performanceOperations += worldEditJobsByOwner.size();
        int performanceShare = performanceOperations == 0 ? globalBudget
                : Math.max(1, globalBudget / performanceOperations);

        // Real biome data is independent of block placement. Start it at Confirm rather than
        // after a potentially large terrain change so weather, colours and client biome data
        // update promptly for the selected area.
        for (Map.Entry<UUID, BiomePaletteUpdateTask> entry : biomeTasksByBuildId.entrySet()) {
            BuildJob job = jobsById.get(entry.getKey());
            if (job == null || job.paused() || entry.getValue().isCompleted()) {
                continue;
            }
            try {
                // Biome palette writes do not run block updates or neighbour notifications. Use
                // the dedicated high-throughput ceiling so ordinary biome conversions complete
                // in a single tick; exceptionally large selections still yield between ticks.
                BiomePaletteUpdateTask biomeTask = entry.getValue();
                biomeTask.tick(server, BiomePaletteUpdateTask.FAST_CELLS_PER_TICK);
                ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
                if (owner != null && !biomeTask.isCompleted() && biomeTask.shouldSendProgressUpdate()) {
                    owner.displayClientMessage(biomeTask.progressMessage(), true);
                }
            } catch (Exception exception) {
                ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
                if (owner != null) {
                    owner.displayClientMessage(Component.literal("BuildEdit: Biome update failed: " + exception.getMessage())
                            .withStyle(ChatFormatting.RED), false);
                }
            }
        }
        List<BuildJob> completed = new ArrayList<>();
        Iterator<BuildJob> iterator = jobsById.values().iterator();
        while (iterator.hasNext()) {
            BuildJob job = iterator.next();
            if (job.tick(server, performanceShare)) {
                completed.add(job);
                iterator.remove();
                removeBuildJob(job.ownerId(), job.id());
            }
        }

        List<ClearBlocksJob> completedClearJobs = new ArrayList<>();
        Iterator<ClearBlocksJob> clearIterator = clearJobsById.values().iterator();
        while (clearIterator.hasNext()) {
            ClearBlocksJob job = clearIterator.next();
            if (job.tick(server, performanceShare)) {
                completedClearJobs.add(job);
                clearIterator.remove();
                clearJobIdByOwner.remove(job.ownerId());
            }
        }
        List<CollapseJob> completedCollapseJobs = new ArrayList<>();
        Iterator<CollapseJob> collapseIterator = collapseJobsById.values().iterator();
        while (collapseIterator.hasNext()) {
            CollapseJob job = collapseIterator.next();
            if (job.tick(server, performanceShare)) { completedCollapseJobs.add(job); collapseIterator.remove(); collapseJobIdByOwner.remove(job.ownerId()); }
        }
        List<CountNearJob> completedCountJobs = new ArrayList<>();
        Iterator<CountNearJob> countIterator = countJobsById.values().iterator();
        while (countIterator.hasNext()) {
            CountNearJob job = countIterator.next();
            if (job.tick(server, performanceShare)) {
                completedCountJobs.add(job);
                countIterator.remove();
                countJobIdByOwner.remove(job.ownerId());
            }
        }

        for (BuildJob job : completed) {
            BiomePlacement biomePlacement = biomePlacementByBuildId.remove(job.id());
            BiomePaletteUpdateTask biomeTask = biomeTasksByBuildId.remove(job.id());
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) {
                BuildEditNetworking.sendWorldEditProgress(owner, job.failed()
                        ? WorldEditProgressPayload.failed(job.id())
                        : WorldEditProgressPayload.completed(job.id()));
            }
            if (!job.failed() && biomePlacement != null) {
                if (biomeTask != null && biomeTask.isCompleted()) {
                    undoManager.push(job.ownerId(), job.createUndoRecord(biomeTask.undoData()));
                    if (owner != null) {
                        owner.displayClientMessage(Component.literal(job.completionMessage() + " Biome data updated.")
                                .withStyle(ChatFormatting.GREEN), false);
                        playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.9F, 1.0F);
                    }
                } else {
                    biomeCompletionsByBuildId.put(job.id(), new BiomeCompletion(job,
                            biomeTask == null ? new BiomePaletteUpdateTask(biomePlacement) : biomeTask));
                }
                continue;
            }
            undoManager.push(job.ownerId(), biomeTask == null
                    ? job.createUndoRecord()
                    : job.createUndoRecord(biomeTask.undoData()));
            if (owner != null) {
                if (job.failed()) {
                    notifyPlacementFailed(owner);
                } else {
                    notifyPlacementComplete(owner, job);
                    playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.9F, 1.0F);
                }
            }
        }

        Iterator<Map.Entry<UUID, BiomeCompletion>> biomeIterator = biomeCompletionsByBuildId.entrySet().iterator();
        while (biomeIterator.hasNext()) {
            Map.Entry<UUID, BiomeCompletion> entry = biomeIterator.next();
            BiomeCompletion completion = entry.getValue();
            UUID ownerId = completion.job().ownerId();
            ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
            try {
                boolean complete = completion.task().tick(server, Math.max(64, performanceShare));
                if (owner != null && !complete && completion.task().shouldSendProgressUpdate()) {
                    owner.displayClientMessage(completion.task().progressMessage(), true);
                }
                if (!complete) {
                    continue;
                }
                biomeIterator.remove();
                undoManager.push(ownerId, completion.job().createUndoRecord(completion.task().undoData()));
                if (owner != null) {
                    owner.displayClientMessage(Component.literal("BuildEdit placement complete. Biome data updated.")
                            .withStyle(ChatFormatting.GREEN), false);
                    playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.9F, 1.0F);
                }
            } catch (Exception exception) {
                biomeIterator.remove();
                undoManager.push(ownerId, completion.job().createUndoRecord(completion.task().undoData()));
                if (owner != null) {
                    owner.displayClientMessage(Component.literal("BuildEdit: Biome update failed: " + exception.getMessage())
                            .withStyle(ChatFormatting.RED), false);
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
        for (CollapseJob job : completedCollapseJobs) {
            undoManager.push(job.ownerId(), job.createUndoRecord());
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) owner.displayClientMessage(Component.literal(job.failed() ? "Collapse failed." : "Collapse complete. Falling debris: " + job.falling() + ", removed: " + job.removed() + ".")
                    .withStyle(job.failed() ? ChatFormatting.RED : ChatFormatting.GREEN), false);
        }
        for (CountNearJob job : completedCountJobs) {
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) {
                owner.displayClientMessage(job.failed()
                        ? Component.literal("BuildEdit: Count failed.").withStyle(ChatFormatting.RED)
                        : job.completionMessage().copy().withStyle(ChatFormatting.GREEN), false);
            }
        }

        List<WorldEditPerformanceJob> completedWorldEditJobs = new ArrayList<>();
        Iterator<WorldEditPerformanceJob> worldEditIterator = worldEditJobsByOwner.values().iterator();
        while (worldEditIterator.hasNext()) {
            WorldEditPerformanceJob job = worldEditIterator.next();
            if (job.tick(server, performanceShare)) {
                completedWorldEditJobs.add(job);
                worldEditIterator.remove();
            }
        }

        for (WorldEditPerformanceJob job : completedWorldEditJobs) {
            ServerPlayer owner = server.getPlayerList().getPlayer(job.ownerId());
            if (owner != null) {
                BuildEditNetworking.sendWorldEditProgress(owner, job.failed()
                        ? WorldEditProgressPayload.failed(job.id())
                        : WorldEditProgressPayload.completed(job.id()));
                if (job.failed()) {
                    owner.displayClientMessage(Component.literal("BuildEdit: WorldEdit operation failed.")
                            .withStyle(ChatFormatting.RED), false);
                } else {
                    owner.displayClientMessage(Component.literal("BuildEdit: " + job.completionMessage())
                            .withStyle(ChatFormatting.GREEN), false);
                    playConfiguredSound(owner, BuildEditConfig.completionSound(), SoundEvents.PLAYER_LEVELUP, 0.8F, 1.0F);
                }
            }
        }

        undoManager.tick(server, performanceShare);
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
        if (!hasBuildEditPlacementJob(player)) {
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

    private String withSchedulerStats(String status) {
        return status + String.format(java.util.Locale.ROOT, ", TPS %.1f, global budget %d/tick",
                budgetController.estimatedTps(), budgetController.budget());
    }

    private int activeJobCount() {
        return jobsById.size() + clearJobsById.size() + countJobsById.size() + worldEditJobsByOwner.size()
                + collapseJobsById.size() + biomeCompletionsByBuildId.size();
    }

    private boolean hasBuildEditPlacementJob(ServerPlayer player) {
        return jobFor(player).isPresent() || clearJobFor(player).isPresent()
                || biomeCompletionFor(player.getUUID()).isPresent() || undoManager.hasActiveUndo(player);
    }

    private boolean hasExclusiveOperation(ServerPlayer player) {
        return clearJobFor(player).isPresent() || collapseJobFor(player).isPresent()
                || countJobFor(player).isPresent() || hasWorldEditJob(player)
                || undoManager.hasActiveUndo(player);
    }

    private Optional<BuildJob> latestJobFor(UUID ownerId) {
        LinkedHashSet<UUID> ids = jobIdsByOwner.get(ownerId);
        if (ids == null) {
            return Optional.empty();
        }
        BuildJob latest = null;
        for (UUID id : ids) {
            BuildJob job = jobsById.get(id);
            if (job != null) {
                latest = job;
            }
        }
        return Optional.ofNullable(latest);
    }

    private int buildJobCount(UUID ownerId) {
        LinkedHashSet<UUID> ids = jobIdsByOwner.get(ownerId);
        if (ids == null) {
            return 0;
        }
        ids.removeIf(id -> !jobsById.containsKey(id));
        if (ids.isEmpty()) {
            jobIdsByOwner.remove(ownerId);
            return 0;
        }
        return ids.size();
    }

    private void removeBuildJob(UUID ownerId, UUID jobId) {
        LinkedHashSet<UUID> ids = jobIdsByOwner.get(ownerId);
        if (ids == null) {
            return;
        }
        ids.remove(jobId);
        if (ids.isEmpty()) {
            jobIdsByOwner.remove(ownerId);
        }
    }

    private Optional<Map.Entry<UUID, BiomeCompletion>> latestBiomeCompletionEntry(UUID ownerId) {
        Map.Entry<UUID, BiomeCompletion> latest = null;
        for (Map.Entry<UUID, BiomeCompletion> entry : biomeCompletionsByBuildId.entrySet()) {
            if (entry.getValue().job().ownerId().equals(ownerId)) {
                latest = entry;
            }
        }
        return Optional.ofNullable(latest);
    }

    private Optional<BiomeCompletion> biomeCompletionFor(UUID ownerId) {
        return latestBiomeCompletionEntry(ownerId).map(Map.Entry::getValue);
    }

    private boolean hasPlacementForOwner(UUID ownerId) {
        return buildJobCount(ownerId) > 0 || biomeCompletionFor(ownerId).isPresent();
    }

    private record BiomeCompletion(BuildJob job, BiomePaletteUpdateTask task) {
    }

    private static void notifyPlacementFailed(ServerPlayer player) {
        player.displayClientMessage(Component.literal("Schematic placement failed or was cancelled.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(Component.literal("Schematic placement failed or was cancelled.")
                .withStyle(ChatFormatting.RED), true);
        playConfiguredSound(player, BuildEditConfig.errorSound(), SoundEvents.NOTE_BLOCK_BASS.value(), 0.9F, 0.6F);
    }

    private static void notifyPlacementComplete(ServerPlayer player, BuildJob job) {
        boolean complete = job.externalRestoreResult().fullyRestored();
        player.displayClientMessage(Component.literal(job.completionMessage())
                .withStyle(complete ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
        for (String warning : job.externalRestoreResult().warnings()) {
            player.displayClientMessage(Component.literal("BuildEdit: " + warning).withStyle(ChatFormatting.YELLOW), false);
        }
    }

    private static void notifyClearCancelled(ServerPlayer player) {
        player.displayClientMessage(Component.literal("Clearblocks failed or was cancelled.")
                .withStyle(ChatFormatting.RED), false);
        player.displayClientMessage(Component.literal("Clearblocks cancelled")
                .withStyle(ChatFormatting.RED), true);
        playConfiguredSound(player, BuildEditConfig.errorSound(), SoundEvents.NOTE_BLOCK_BASS.value(), 0.9F, 0.6F);
    }

    private static void playConfiguredSound(ServerPlayer player, String configuredSound,
                                            SoundEvent fallback, float volume, float pitch) {
        if (!BuildEditConfig.playCompletionSound()) {
            return;
        }
        SoundEvent sound = fallback;
        try {
            SoundEvent configured = BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation(configuredSound));
            if (configured != null) {
                sound = configured;
            }
        } catch (Exception ignored) {
            sound = fallback;
        }
        player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, volume, pitch);
    }
}

