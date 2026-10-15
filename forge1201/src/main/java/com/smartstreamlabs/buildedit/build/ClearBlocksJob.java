package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class ClearBlocksJob {
    private final UUID id;
    private final UUID ownerId;
    private final ResourceKey<Level> dimension;
    private final List<BlockPos> positions;
    private final Vec3 dropPosition;
    private final PlacementMode mode;
    private int cursor;
    private int cleared;
    private int dropped;
    private int speed;
    private boolean paused;
    private boolean failed;
    private int ticks;
    private int processedLastTick;

    public ClearBlocksJob(UUID id, UUID ownerId, ResourceKey<Level> dimension,
                          List<BlockPos> positions, Vec3 dropPosition, int speed, PlacementMode mode) {
        this.id = id;
        this.ownerId = ownerId;
        this.dimension = dimension;
        this.positions = List.copyOf(positions);
        this.dropPosition = dropPosition;
        this.speed = Math.max(1, speed);
        this.mode = mode;
    }

    public UUID id() {
        return id;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public boolean failed() {
        return failed;
    }

    public PlacementMode mode() {
        return mode;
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

    public double percentComplete() {
        return positions.isEmpty() ? 100.0D : cursor * 100.0D / positions.size();
    }

    public boolean tick(MinecraftServer server, int performanceBudget) {
        ticks++;
        processedLastTick = 0;
        if (paused) {
            sendActionBar(server);
            return false;
        }

        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            failed = true;
            return true;
        }

        int remaining = positions.size() - cursor;
        int limit = mode == PlacementMode.INSTANT
                ? Math.min(BuildEditConfig.instantMaxBlocksPerTick(), remaining)
                : Math.min(speed, remaining);
        int processedThisTick = 0;
        while (processedThisTick < limit && cursor < positions.size()) {
            BlockPos position = positions.get(cursor++);
            if (level.isOutsideBuildHeight(position)) {
                processedThisTick++;
                continue;
            }

            BlockState state = level.getBlockState(position);
            if (state.isAir()) {
                processedThisTick++;
                continue;
            }

            dropBlockItem(level, state);
            level.setBlock(position, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            cleared++;
            processedThisTick++;
        }
        processedLastTick = processedThisTick;

        sendActionBar(server);
        return cursor >= positions.size();
    }

    public String statusText() {
        int total = positions.size();
        int remaining = Math.max(0, total - cursor);
        int effectiveSpeed = Math.max(1, processedLastTick == 0 ? speed : processedLastTick);
        int seconds = (int) Math.ceil(remaining / (double) effectiveSpeed / 20.0D);
        String state = paused ? "paused" : "clearing";
        return "BuildEdit " + state + ": clearblocks "
                + String.format("%.1f", percentComplete()) + "% (" + cursor + "/" + total
                + "), Mode " + mode.displayName() + ", Speed " + (processedLastTick * 20)
                + " blocks/s, removed " + cleared + ", dropped " + dropped + ", ETA " + seconds + "s";
    }

    public MutableComponent progressMessage() {
        return Component.literal("Clearing blocks... " + String.format("%.1f", percentComplete()) + "%")
                .withStyle(ChatFormatting.RED);
    }

    public int totalPositions() {
        return positions.size();
    }

    public int clearedBlocks() {
        return cleared;
    }

    public int droppedItems() {
        return dropped;
    }

    private void sendActionBar(MinecraftServer server) {
        if (ticks % 5 != 0) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            owner.displayClientMessage(progressMessage(), true);
        }
    }

    private void dropBlockItem(ServerLevel level, BlockState state) {
        Item item = state.getBlock().asItem();
        if (item == Items.AIR) {
            return;
        }
        Block.popResource(level, BlockPos.containing(dropPosition), new ItemStack(item));
        dropped++;
    }
}

