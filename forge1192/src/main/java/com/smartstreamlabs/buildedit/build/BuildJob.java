package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.undo.SavedBlock;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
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
    private final List<PlacementBlock> blocks;
    private final List<SavedBlock> undoBlocks = new ArrayList<>();
    private final boolean undoEnabled;
    private int cursor;
    private int speed;
    private boolean paused;
    private boolean failed;
    private int ticks;

    public BuildJob(UUID id, UUID ownerId, String schematicName, ResourceKey<Level> dimension,
                    BlockPos anchor, List<PlacementBlock> blocks, int speed, boolean undoEnabled) {
        this.id = id;
        this.ownerId = ownerId;
        this.schematicName = schematicName;
        this.dimension = dimension;
        this.anchor = anchor;
        this.blocks = List.copyOf(blocks);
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

    public double percentComplete() {
        return blocks.isEmpty() ? 100.0D : cursor * 100.0D / blocks.size();
    }

    public boolean failed() {
        return failed;
    }

    public boolean tick(MinecraftServer server) {
        ticks++;
        if (paused) {
            sendActionBar(server);
            return false;
        }

        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            failed = true;
            return true;
        }

        int placedThisTick = 0;
        while (placedThisTick < speed && cursor < blocks.size()) {
            PlacementBlock placement = blocks.get(cursor++);
            BlockPos position = anchor.offset(placement.getX(), placement.getY(), placement.getZ());
            if (level.isOutsideBuildHeight(position)) {
                continue;
            }

            BlockState previous = level.getBlockState(position);
            if (undoEnabled) {
                undoBlocks.add(new SavedBlock(position, previous, level.getFluidState(position),
                        BlockEntityNbt.save(level, position), previous.isAir(), placement.state()));
            }
            level.setBlock(position, placement.state(), Block.UPDATE_ALL);
            BlockEntityNbt.apply(level, position, placement.blockEntityTag());
            emitFeedback(level, position, placement.state(), placedThisTick);
            placedThisTick++;
        }

        sendActionBar(server);
        return cursor >= blocks.size();
    }

    public UndoRecord createUndoRecord() {
        return new UndoRecord(id, schematicName, dimension, System.currentTimeMillis(), undoBlocks);
    }

    public boolean undoEnabled() {
        return undoEnabled;
    }

    public String statusText() {
        int total = blocks.size();
        double percent = percentComplete();
        int remaining = Math.max(0, total - cursor);
        int seconds = (int) Math.ceil(remaining / (double) speed / 20.0D);
        String state = paused ? "paused" : "building";
        return "BuildEdit " + state + ": " + schematicName + " "
                + String.format("%.1f", percent) + "% (" + cursor + "/" + total + "), ETA " + seconds + "s";
    }

    private void sendActionBar(MinecraftServer server) {
        if (ticks % 5 != 0) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            owner.displayClientMessage(placementWarning(), true);
        }
    }

    public MutableComponent placementWarning() {
        String progress = String.format("%.1f", percentComplete());
        String state = paused ? "Paused" : "Placing";
        String warning = BuildEditConfig.showPlacementWarning() ? " - wait" : "";
        return Component.literal(state + "... " + progress + "%" + warning).withStyle(ChatFormatting.RED);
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

