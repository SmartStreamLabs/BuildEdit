package com.smartstreamlabs.buildedit.build;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.Locale;
import java.util.UUID;

/** Counts one block in a bounded sphere over multiple ticks without loading new chunks. */
public final class CountNearJob {
    private final UUID id;
    private final UUID ownerId;
    private final ResourceKey<Level> dimension;
    private final BlockPos center;
    private final ResourceLocation blockId;
    private final Block targetBlock;
    private final int radius;
    private final int minY;
    private final int horizontalSpan;
    private final int verticalSpan;
    private final long totalPositions;
    private final long radiusSquared;
    private final BlockPos.MutableBlockPos cursorPosition = new BlockPos.MutableBlockPos();

    private long cursor;
    private long scanned;
    private long matches;
    private long skippedUnloaded;
    private int speed;
    private boolean paused;
    private boolean failed;

    public CountNearJob(UUID id, UUID ownerId, ResourceKey<Level> dimension, BlockPos center,
                        ResourceLocation blockId, Block targetBlock, int radius, int speed,
                        int minBuildHeight, int maxBuildHeight) {
        this.id = id;
        this.ownerId = ownerId;
        this.dimension = dimension;
        this.center = center.immutable();
        this.blockId = blockId;
        this.targetBlock = targetBlock;
        this.radius = radius;
        this.minY = Math.max(minBuildHeight, center.getY() - radius);
        int maxY = Math.min(maxBuildHeight - 1, center.getY() + radius);
        this.horizontalSpan = radius * 2 + 1;
        this.verticalSpan = maxY - this.minY + 1;
        this.totalPositions = (long) horizontalSpan * horizontalSpan * verticalSpan;
        this.radiusSquared = (long) radius * radius;
        this.speed = Math.max(1, speed);
    }

    public UUID id() { return id; }
    public UUID ownerId() { return ownerId; }
    public long matches() { return matches; }
    public long scanned() { return scanned; }
    public long skippedUnloaded() { return skippedUnloaded; }
    public int radius() { return radius; }
    public ResourceLocation blockId() { return blockId; }
    public boolean failed() { return failed; }
    public boolean paused() { return paused; }

    public void pause() { paused = true; }
    public void resume() { paused = false; }
    public void setSpeed(int speed) {
        this.speed = Math.max(1, speed);
    }

    public boolean tick(MinecraftServer server, int budget) {
        if (paused) {
            return false;
        }
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            failed = true;
            return true;
        }

        int limit = speed;
        for (int processed = 0; processed < limit && cursor < totalPositions; processed++, cursor++) {
            long horizontalIndex = cursor % ((long) horizontalSpan * horizontalSpan);
            int x = center.getX() + (int) (horizontalIndex % horizontalSpan) - radius;
            int z = center.getZ() + (int) (horizontalIndex / horizontalSpan) - radius;
            int y = minY + (int) (cursor / ((long) horizontalSpan * horizontalSpan));
            int xDistance = x - center.getX();
            int yDistance = y - center.getY();
            int zDistance = z - center.getZ();
            if ((long) xDistance * xDistance + (long) yDistance * yDistance
                    + (long) zDistance * zDistance > radiusSquared) {
                continue;
            }

            scanned++;
            if (!level.hasChunk(x >> 4, z >> 4)) {
                skippedUnloaded++;
                continue;
            }
            cursorPosition.set(x, y, z);
            if (level.getBlockState(cursorPosition).is(targetBlock)) {
                matches++;
            }
        }
        return cursor >= totalPositions;
    }

    public String statusText() {
        return "BuildEdit " + (paused ? "count paused" : "counting") + " " + blockId + ": "
                + String.format(Locale.ROOT, "%.1f", percent()) + "% (" + matches + " found)";
    }

    public Component completionMessage() {
        String message = "BuildEdit: Found " + matches + " " + blockId + " blocks within radius " + radius
                + " (" + scanned + " positions scanned";
        if (skippedUnloaded > 0) {
            message += ", " + skippedUnloaded + " unloaded positions skipped";
        }
        return Component.literal(message + ").");
    }

    private double percent() {
        return totalPositions == 0 ? 100.0D : cursor * 100.0D / totalPositions;
    }
}
