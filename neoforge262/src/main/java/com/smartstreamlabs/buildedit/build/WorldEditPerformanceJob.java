package com.smartstreamlabs.buildedit.build;

import net.minecraft.core.BlockPos;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.WorldEditProgressPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Applies writes that WorldEdit has already parsed and recorded in its own ChangeSet.
 * The mutable list is filled synchronously while WorldEdit closes the intercepted session;
 * the first server tick runs only after that command has returned.
 */
public final class WorldEditPerformanceJob {
    private final UUID id = UUID.randomUUID();
    private final UUID ownerId;
    private final ResourceKey<Level> dimension;
    private final String sourceCommand;
    private final List<Change> changes = new ArrayList<>();
    private final long startedAtNanos = System.nanoTime();
    private int cursor;
    private int speed;
    private int appliedLastTick;
    private int ticks;
    private boolean prepared;
    private boolean paused;
    private boolean stopped;
    private boolean failed;

    public WorldEditPerformanceJob(UUID ownerId, ResourceKey<Level> dimension, String sourceCommand, int speed) {
        this.ownerId = ownerId;
        this.dimension = dimension;
        this.sourceCommand = sourceCommand;
        this.speed = Math.max(1, speed);
    }

    public UUID ownerId() {
        return ownerId;
    }

    public UUID id() {
        return id;
    }

    public void capture(BlockPos position, BlockState state) {
        if (prepared || stopped) {
            return;
        }
        changes.add(new Change(position.immutable(), state));
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
    }

    public void stop() {
        stopped = true;
    }

    public void setSpeed(int speed) {
        this.speed = Math.max(1, speed);
    }

    public boolean failed() {
        return failed;
    }

    public int totalChanges() {
        return changes.size();
    }

    public int appliedChanges() {
        return cursor;
    }

    public boolean tick(MinecraftServer server, int performanceBudget) {
        if (stopped) {
            return true;
        }
        if (!prepared) {
            prepare();
        }

        ticks++;
        appliedLastTick = 0;
        if (paused) {
            sendProgressHud(server);
            return false;
        }

        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            failed = true;
            return true;
        }

        int limit = speed;
        while (appliedLastTick < limit && cursor < changes.size()) {
            Change change = changes.get(cursor++);
            if (!level.isOutsideBuildHeight(change.position())) {
                level.setBlock(change.position(), change.state(), Block.UPDATE_ALL);
            }
            appliedLastTick++;
        }

        sendProgressHud(server);
        return cursor >= changes.size();
    }

    public String statusText() {
        int total = changes.size();
        int remaining = Math.max(0, total - cursor);
        double percent = total == 0 ? 100.0D : cursor * 100.0D / total;
        int effectiveSpeed = Math.max(1, appliedLastTick == 0 ? speed : appliedLastTick);
        int seconds = (int) Math.ceil(remaining / (double) effectiveSpeed / 20.0D);
        String state = paused ? "paused" : "running";
        return "WorldEdit " + sourceCommand + " " + state + ": "
                + String.format(Locale.ROOT, "%.1f", percent) + "% (" + cursor + "/" + total + ")"
                + ", Speed " + (appliedLastTick * 20) + " blocks/s, ETA " + seconds + "s";
    }

    public String completionMessage() {
        double seconds = (System.nanoTime() - startedAtNanos) / 1_000_000_000.0D;
        return "WorldEdit " + sourceCommand + " completed: " + cursor + " changes in "
                + String.format(Locale.ROOT, "%.1f", seconds) + "s.";
    }

    private void prepare() {
        boolean clearing = !changes.isEmpty() && changes.stream().allMatch(change -> change.state().isAir());
        Comparator<Change> order = Comparator
                .comparingInt((Change change) -> change.position().getY())
                .thenComparingInt(change -> Math.floorDiv(change.position().getX(), 16))
                .thenComparingInt(change -> Math.floorDiv(change.position().getZ(), 16))
                .thenComparingInt(change -> change.position().getX())
                .thenComparingInt(change -> change.position().getZ());
        changes.sort(clearing ? order.reversed() : order);
        prepared = true;
    }

    private void sendProgressHud(MinecraftServer server) {
        if (ticks % 5 != 0) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            BuildEditNetworking.sendWorldEditProgress(owner, new WorldEditProgressPayload(id, "WorldEdit " + sourceCommand, cursor,
                    changes.size(), paused, false));
        }
    }

    private record Change(BlockPos position, BlockState state) {
    }
}
