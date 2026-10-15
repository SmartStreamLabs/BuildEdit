package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.biome.BiomeUndoData;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.WorldEditProgressPayload;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;
import com.smartstreamlabs.buildedit.undo.SavedBlock;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class BuildJob {
    private final UUID id;
    private final UUID ownerId;
    private final String schematicName;
    private final ResourceKey<Level> dimension;
    private final BlockPos anchor;
    private final PlacementMode mode;
    private final List<PlacementBlock> blocks;
    private final SchematicExternalData externalData;
    private final FloorByFloorPlan floorPlan;
    private final List<SavedBlock> undoBlocks = new ArrayList<>();
    private final boolean undoEnabled;
    private int cursor;
    private int speed;
    private boolean paused;
    private boolean failed;
    private int ticks;
    private int placedLastTick;
    private boolean externalDataRestored;
    private int currentFloor;
    private int skippedOutsideBuildHeight;
    private int skippedProtectedBedrock;
    private RefinedStorageCompatibility.RestoreResult externalRestoreResult = RefinedStorageCompatibility.RestoreResult.EMPTY;

    public BuildJob(UUID id, UUID ownerId, String schematicName, ResourceKey<Level> dimension,
                    BlockPos anchor, BuildEditChangeSet changeSet, int speed, PlacementMode mode,
                    int floorHeight, boolean undoEnabled) {
        this.id = id;
        this.ownerId = ownerId;
        this.schematicName = schematicName;
        this.dimension = dimension;
        this.anchor = anchor;
        this.mode = mode;
        this.floorPlan = mode == PlacementMode.FLOOR_BY_FLOOR
                ? FloorByFloorPlan.create(changeSet.blocks(), floorHeight) : null;
        this.blocks = floorPlan == null ? changeSet.blocks() : floorPlan.blocks();
        this.externalData = changeSet.externalData();
        this.speed = Math.max(1, speed);
        this.undoEnabled = undoEnabled;
    }

    public UUID id() {
        return id;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public String schematicName() {
        return schematicName;
    }

    public boolean paused() {
        return paused;
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
    }

    public void setSpeed(int speed) {
        this.speed = Math.max(1, speed);
    }

    public int speed() {
        return speed;
    }

    public PlacementMode mode() {
        return mode;
    }

    public int placedLastTick() {
        return placedLastTick;
    }

    public double percentComplete() {
        return blocks.isEmpty() ? 100.0D : cursor * 100.0D / blocks.size();
    }

    public boolean failed() {
        return failed;
    }

    public boolean tick(MinecraftServer server, int performanceBudget) {
        ticks++;
        placedLastTick = 0;
        if (paused) {
            sendProgressHud(server);
            return false;
        }

        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            failed = true;
            return true;
        }

        int remaining = blocks.size() - cursor;
        int limit = mode == PlacementMode.INSTANT
                ? Math.min(BuildEditConfig.instantMaxBlocksPerTick(), remaining)
                : Math.min(speed, remaining);
        int floorEnd = blocks.size();
        if (floorPlan != null) {
            while (currentFloor < floorPlan.totalFloors()
                    && cursor >= floorPlan.floorEndExclusive(currentFloor)) {
                currentFloor++;
            }
            if (currentFloor < floorPlan.totalFloors()) {
                floorEnd = floorPlan.floorEndExclusive(currentFloor);
                limit = Math.min(limit, floorEnd - cursor);
            }
        }
        int processedThisTick = 0;
        int placedThisTick = 0;
        while (processedThisTick < limit && cursor < blocks.size() && cursor < floorEnd) {
            PlacementBlock placement = blocks.get(cursor++);
            processedThisTick++;
            BlockPos position = anchor.offset(placement.getX(), placement.getY(), placement.getZ());
            // Server dimension build range: min inclusive, max exclusive. Never use logical_height here.
            if (BuildHeightFilter.isOutside(position.getY(), level.getMinBuildHeight(), level.getMaxBuildHeight())) {
                skippedOutsideBuildHeight++;
                continue;
            }

            BlockState previous = level.getBlockState(position);
            // Bedrock protection is enforced by the placement job itself; it no longer depends on a preflight scan.
            if (previous.is(Blocks.BEDROCK) && !previous.equals(placement.state())) {
                skippedProtectedBedrock++;
                continue;
            }
            CompoundTag previousBlockEntityTag = undoEnabled || previous.hasBlockEntity()
                    ? BlockEntityNbt.save(level, position)
                    : null;
            SavedBlock undoBlock = undoEnabled
                    ? new SavedBlock(position, previous, level.getFluidState(position), previousBlockEntityTag,
                    previous.isAir(), placement.state())
                    : null;
            level.setBlock(position, placement.state(), Block.UPDATE_ALL);
            try {
                BlockEntityNbt.apply(level, position, placement.blockEntityTag());
            } catch (BlockEntityNbt.ApplyException exception) {
                boolean rolledBack = restorePreviousBlock(level, position, previous, previousBlockEntityTag, exception);
                failPlacement(server, position, placement.state(), rolledBack, exception);
                placedLastTick = placedThisTick;
                return true;
            }
            if (undoBlock != null) {
                undoBlocks.add(undoBlock);
            }
            emitFeedback(level, position, placement.state(), placedThisTick);
            placedThisTick++;
        }
        placedLastTick = placedThisTick;

        if (cursor >= blocks.size() && !externalDataRestored) {
            externalRestoreResult = RefinedStorageCompatibility.restore(level, anchor, externalData);
            externalDataRestored = true;
        }
        sendProgressHud(server);
        return cursor >= blocks.size() && externalDataRestored;
    }

    private static boolean restorePreviousBlock(ServerLevel level, BlockPos position, BlockState previous,
                                                CompoundTag previousBlockEntityTag,
                                                BlockEntityNbt.ApplyException placementException) {
        try {
            level.setBlock(position, previous, Block.UPDATE_ALL);
            if (!level.getBlockState(position).equals(previous)) {
                return false;
            }
            if (previousBlockEntityTag != null) {
                BlockEntityNbt.apply(level, position, previousBlockEntityTag);
            }
            return true;
        } catch (RuntimeException rollbackException) {
            placementException.addSuppressed(rollbackException);
            return false;
        }
    }

    private void failPlacement(MinecraftServer server, BlockPos position, BlockState state, boolean rolledBack,
                               BlockEntityNbt.ApplyException exception) {
        failed = true;
        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        String detail = "block " + blockId + " at " + position.toShortString() + ": " + exception.getMessage();
        BuildEdit.LOGGER.error("BuildEdit aborted schematic placement {} after block-entity failure (rollback {}): {}",
                schematicName, rolledBack ? "succeeded" : "failed", detail, exception);
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            owner.displayClientMessage(Component.literal("BuildEdit placement stopped at " + detail)
                    .withStyle(ChatFormatting.RED), false);
        }
    }

    public UndoRecord createUndoRecord() {
        return new UndoRecord(id, schematicName, dimension, System.currentTimeMillis(), undoBlocks);
    }

    public UndoRecord createUndoRecord(BiomeUndoData biomeData) {
        return new UndoRecord(id, schematicName, dimension, System.currentTimeMillis(), undoBlocks, biomeData);
    }

    public boolean undoEnabled() {
        return undoEnabled;
    }

    public RefinedStorageCompatibility.RestoreResult externalRestoreResult() {
        return externalRestoreResult;
    }

    public String completionMessage() {
        String skipped = skippedSummary();
        if (!externalRestoreResult.hasExternalData()) {
            return "BuildEdit placement complete." + skipped;
        }
        if (externalRestoreResult.fullyRestored()) {
            return "BuildEdit placement complete. " + externalRestoreResult.restoredDisks()
                    + " Refined Storage disks restored with " + externalRestoreResult.restoredItems()
                    + " stored items." + skipped;
        }
        return "BuildEdit placement complete. Refined Storage restored " + externalRestoreResult.restoredDisks()
                + "/" + externalRestoreResult.requestedDisks() + " disks." + skipped;
    }

    private String skippedSummary() {
        if (skippedOutsideBuildHeight == 0 && skippedProtectedBedrock == 0) return "";
        StringBuilder result = new StringBuilder(" Skipped ");
        if (skippedOutsideBuildHeight > 0) {
            result.append(skippedOutsideBuildHeight).append(" outside build height");
        }
        if (skippedProtectedBedrock > 0) {
            if (skippedOutsideBuildHeight > 0) result.append(" and ");
            result.append(skippedProtectedBedrock).append(" protected bedrock");
        }
        return result.append('.').toString();
    }

    public String statusText() {
        int total = blocks.size();
        double percent = percentComplete();
        int remaining = Math.max(0, total - cursor);
        int effectiveSpeed = Math.max(1, placedLastTick == 0 ? speed : placedLastTick);
        int seconds = (int) Math.ceil(remaining / (double) effectiveSpeed / 20.0D);
        String state = paused ? "paused" : "building";
        String floor = floorPlan == null ? "" : ", " + floorProgressText();
        return "BuildEdit " + state + ": " + schematicName + " "
                + String.format("%.1f", percent) + "% (" + cursor + "/" + total + ")"
                + ", Mode " + mode.displayName() + floor + ", Speed " + (placedLastTick * 20) + " blocks/s, ETA " + seconds + "s";
    }

    private void sendProgressHud(MinecraftServer server) {
        if (ticks % 5 != 0) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            BuildEditNetworking.sendWorldEditProgress(owner, new WorldEditProgressPayload(id, progressLabel(), cursor,
                    blocks.size(), paused, false));
        }
    }

    private String progressLabel() {
        String state = paused ? "Paused" : "Placing";
        String name = schematicName == null || schematicName.isBlank() ? "BuildEdit operation" : schematicName;
        String floor = floorPlan == null ? "" : " - " + floorProgressText();
        return state + " " + abbreviate(name, Math.max(12, 54 - floor.length())) + floor;
    }

    private static String abbreviate(String value, int maximumLength) {
        return value.length() <= maximumLength ? value : value.substring(0, maximumLength - 3) + "...";
    }

    public MutableComponent placementWarning() {
        String progress = String.format("%.1f", percentComplete());
        String state = paused ? "Paused" : "Placing";
        String floor = floorPlan == null ? "" : " | " + floorProgressText() + " | " + cursor + "/" + blocks.size();
        return Component.literal("BuildEdit " + state + " " + ProgressBar.render(percentComplete())
                        + " " + progress + "% (" + mode.displayName() + ")" + floor)
                .withStyle(paused ? ChatFormatting.YELLOW : ChatFormatting.AQUA);
    }

    private String floorProgressText() {
        if (floorPlan == null || floorPlan.totalFloors() == 0) return "Floor 0 of 0";
        return "Floor " + Math.min(floorPlan.totalFloors(), currentFloor + 1)
                + " of " + floorPlan.totalFloors();
    }

    private static void emitFeedback(ServerLevel level, BlockPos position, BlockState state, int placedThisTick) {
        if (BuildEditConfig.enableParticles() && placedThisTick % 4 == 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    position.getX() + 0.5D, position.getY() + 0.5D, position.getZ() + 0.5D,
                    2, 0.25D, 0.25D, 0.25D, 0.02D);
        }
        if (BuildEditConfig.enableSounds() && placedThisTick == 0) {
            level.playSound(null, position, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
                    0.35F, 0.85F + level.random.nextFloat() * 0.2F);
        }
    }
}

