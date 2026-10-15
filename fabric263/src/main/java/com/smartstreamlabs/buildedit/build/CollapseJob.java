package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.entity.CollapseFragmentEntity;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.CollapseEffectPayload;
import com.smartstreamlabs.buildedit.undo.SavedBlock;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Random;

/** Server-authoritative collapse with bounded, client-side-only visual physics. */
public final class CollapseJob {
    private static final int MAX_PHYSICAL_FRAGMENT_BLOCKS = 512;
    private static final int MAX_TOPPLE_FRAGMENT_BLOCKS = 768;
    private static final int MAX_ACTIVE_STRUCTURAL_FRAGMENTS = 64;
    private final UUID id;
    private final UUID ownerId;
    private final ResourceKey<Level> dimension;
    private final BlockPos origin;
    private final CollapseDirection direction;
    private final CollapseMode mode;
    private final int downSupportCutY;
    private final List<WaveBlock> positions;
    private final List<SavedBlock> undoBlocks = new ArrayList<>();
    private final Set<BlockPos> remainingPositions;
    private final Deque<Impact> pendingImpacts = new ArrayDeque<>();
    private final boolean undoEnabled;
    private int cursor, speed, visualDebris, removed, skipped, ticks, activeZone = -1, zoneDelay;
    private int activeFragments;
    private boolean paused, failed;
    private boolean remainingInitialized;
    private boolean toppleLaunched;
    private final List<CapturedBlock> toppleCaptured = new ArrayList<>();
    private final List<CapturedBlock> downCaptured = new ArrayList<>();
    private final Deque<List<CapturedBlock>> pendingDownFragments = new ArrayDeque<>();
    private int preparationCursor, clearingCursor;
    private int currentLaunchBand = Integer.MIN_VALUE;
    private int launchDelay;
    private boolean downPrepared, sourceGeometryCleared;
    private final double selectionCenterX, selectionCenterZ;

    public CollapseJob(UUID id, UUID ownerId, ResourceKey<Level> dimension, List<BlockPos> positions,
                       BlockPos origin, CollapseDirection direction, CollapseMode mode, int speed, boolean undoEnabled) {
        this.id = id;
        this.ownerId = ownerId;
        this.dimension = dimension;
        this.origin = origin.immutable();
        this.direction = direction;
        this.mode = mode;
        this.speed = Math.max(1, speed);
        this.undoEnabled = undoEnabled;
        int zoneSize = BuildEditConfig.collapseZoneSize();
        Comparator<WaveBlock> order = mode == CollapseMode.DOWN
                ? Comparator.comparingInt((WaveBlock w) -> w.pos().getY())
                    .thenComparingLong(w -> clusterKey(w.pos()))
                    .thenComparingInt(w -> w.pos().getX()).thenComparingInt(w -> w.pos().getZ())
                : Comparator.comparingInt(WaveBlock::zone)
                    .thenComparingLong(w -> clusterKey(w.pos()))
                    .thenComparingInt(w -> w.pos().getY())
                    .thenComparingInt(w -> w.pos().getX()).thenComparingInt(w -> w.pos().getZ());
        this.positions = positions.stream().distinct()
                .map(pos -> new WaveBlock(pos.immutable(), (int) Math.floor(direction.waveDistance(pos, origin) / zoneSize)))
                .sorted(order)
                .toList();
        int minimumY = this.positions.stream().mapToInt(w -> w.pos().getY()).min().orElse(origin.getY());
        int maximumY = this.positions.stream().mapToInt(w -> w.pos().getY()).max().orElse(minimumY);
        int supportDepth = Mth.clamp((maximumY - minimumY + 16) / 16, 2, 6);
        this.downSupportCutY = minimumY + supportDepth - 1;
        this.remainingPositions = new HashSet<>();
        for (WaveBlock block : this.positions) this.remainingPositions.add(block.pos());
        this.selectionCenterX = this.positions.stream().mapToInt(w -> w.pos().getX()).average().orElse(origin.getX());
        this.selectionCenterZ = this.positions.stream().mapToInt(w -> w.pos().getZ()).average().orElse(origin.getZ());
    }

    public UUID id() { return id; }
    public UUID ownerId() { return ownerId; }
    public boolean failed() { return failed; }
    public void pause() { paused = true; }
    public void resume() { paused = false; }
    public void setSpeed(int speed) {
        this.speed = Math.max(1, speed);
    }
    public int totalPositions() { return positions.size(); }
    public int falling() { return visualDebris; }
    public int removed() { return removed; }
    public int skippedBlocks() { return skipped; }
    public boolean paused() { return paused; }

    public boolean tick(MinecraftServer server, int schedulerBudget) {
        ticks++;
        if (paused) { sendProgress(server); return false; }
        ServerLevel level = server.getLevel(dimension);
        if (level == null) { failed = true; return true; }
        if (mode == CollapseMode.TOPPLE) return tickTopple(server, level);
        return tickDown(server, level);
    }

    /**
     * Collapse-down is deliberately phased. In particular, no physical body is launched while any
     * selected source geometry is still present: that geometry used to catch the body's broad
     * collision box and was the reason high facades appeared to remain standing.
     */
    private boolean tickDown(MinecraftServer server, ServerLevel level) {
        int limit = Math.max(1, speed);
        if (!downPrepared) {
            // Capturing is read-only and must not inherit the deliberately conservative world-write
            // speed. A 300k-volume WorldEdit selection otherwise displayed no motion for 20+ seconds
            // even when it contained only ~25k real building blocks.
            int captureLimit = Math.max(limit, Math.min(32_768, positions.size()));
            int processed = 0;
            while (processed++ < captureLimit && preparationCursor < positions.size()) {
                BlockPos pos = positions.get(preparationCursor++).pos();
                if (!level.hasChunkAt(pos)) {
                    failed = true;
                    sendProgress(server);
                    return true;
                }
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || isProtected(state)
                        || BuildEditConfig.collapseProtectBlockEntities() && level.getBlockEntity(pos) != null) {
                    remainingPositions.remove(pos);
                    skipped++;
                    continue;
                }
                downCaptured.add(new CapturedBlock(pos, state, state.getMapColor(level, pos).col));
                if (undoEnabled) undoBlocks.add(new SavedBlock(pos, state, level.getFluidState(pos),
                        BlockEntityNbt.save(level, pos), false, Blocks.AIR.defaultBlockState()));
            }
            if (preparationCursor < positions.size()) {
                sendProgress(server);
                return false;
            }
            prepareDownFragments();
            downPrepared = true;
            if (downCaptured.isEmpty()) {
                remainingPositions.clear();
                cursor = positions.size();
                return true;
            }
        }

        if (!sourceGeometryCleared) {
            int processed = 0;
            while (processed++ < limit && clearingCursor < downCaptured.size()) {
                CapturedBlock captured = downCaptured.get(clearingCursor++);
                BlockPos pos = captured.pos();
                if (BuildEditConfig.collapseDropItems()) level.destroyBlock(pos, true);
                else level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                remainingPositions.remove(pos);
                removed++;
                visualDebris++;
            }
            cursor = positions.size() - remainingPositions.size();
            if (clearingCursor < downCaptured.size()) {
                sendProgress(server);
                return false;
            }
            sourceGeometryCleared = true;
            cursor = positions.size();
            playFractureSound(level, downCaptured.get(0).pos());
        }

        sendImpactEffects(level);
        launchPendingDownFragments(level);
        sendProgress(server);
        return pendingDownFragments.isEmpty() && activeFragments <= 0 && pendingImpacts.isEmpty();
    }

    private void prepareDownFragments() {
        Map<Long, List<CapturedBlock>> groups = new LinkedHashMap<>();
        downCaptured.stream().sorted(Comparator.comparingInt((CapturedBlock block) -> block.pos().getY())
                        .thenComparingLong(block -> structuralClusterKey(block.pos()))
                        .thenComparingInt(block -> block.pos().getX()).thenComparingInt(block -> block.pos().getZ()))
                .forEach(block -> groups.computeIfAbsent(structuralClusterKey(block.pos()), ignored -> new ArrayList<>())
                        .add(block));
        for (List<CapturedBlock> group : groups.values()) {
            for (int offset = 0; offset < group.size(); offset += MAX_PHYSICAL_FRAGMENT_BLOCKS) {
                pendingDownFragments.addLast(new ArrayList<>(group.subList(offset,
                        Math.min(group.size(), offset + MAX_PHYSICAL_FRAGMENT_BLOCKS))));
            }
        }
    }

    private void launchPendingDownFragments(ServerLevel level) {
        if (launchDelay > 0) {
            launchDelay--;
            return;
        }
        int capacity = MAX_ACTIVE_STRUCTURAL_FRAGMENTS - activeFragments;
        if (capacity <= 0 || pendingDownFragments.isEmpty()) return;
        int budget = Math.min(capacity, Math.max(1, BuildEditConfig.collapseMaxEffectGroupsPerTick()));
        int launched = 0;
        while (launched < budget && !pendingDownFragments.isEmpty()) {
            List<CapturedBlock> next = pendingDownFragments.peekFirst();
            int band = Math.floorDiv(next.stream().mapToInt(block -> block.pos().getY()).min().orElse(0),
                    Math.max(1, BuildEditConfig.collapseZoneSize()));
            if (currentLaunchBand == Integer.MIN_VALUE) currentLaunchBand = band;
            if (band != currentLaunchBand) {
                currentLaunchBand = band;
                launchDelay = BuildEditConfig.collapseZoneDelayTicks();
                playFractureSound(level, next.get(0).pos());
                break;
            }
            pendingDownFragments.removeFirst();
            if (spawnDownFragment(level, next)) launched++;
            else {
                // A failed entity insertion must not strand an invisible part of the building.
                placeFailedFragmentAsRubble(level, next);
            }
        }
    }

    private boolean spawnDownFragment(ServerLevel level, List<CapturedBlock> captured) {
        int centerX = (int)Math.round(captured.stream().mapToInt(block -> block.pos().getX()).average().orElse(0));
        int centerZ = (int)Math.round(captured.stream().mapToInt(block -> block.pos().getZ()).average().orElse(0));
        int bottomY = captured.stream().mapToInt(block -> block.pos().getY()).min().orElse(0);
        BlockPos anchor = new BlockPos(centerX, bottomY, centerZ);
        List<CollapseFragmentEntity.FragmentBlock> physical = new ArrayList<>(captured.size());
        long red = 0, green = 0, blue = 0;
        for (CapturedBlock block : captured) {
            physical.add(new CollapseFragmentEntity.FragmentBlock(block.pos().subtract(anchor), block.state()));
            red += block.color() >> 16 & 255;
            green += block.color() >> 8 & 255;
            blue += block.color() & 255;
        }
        Vec3 lateral;
        if (direction.isHorizontal()) {
            lateral = new Vec3(direction.stepX(), 0, direction.stepZ());
        } else {
            lateral = new Vec3(selectionCenterX - centerX, 0, selectionCenterZ - centerZ);
            if (lateral.lengthSqr() > .01D) lateral = lateral.normalize();
        }
        Random deterministic = new Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ anchor.asLong());
        lateral = lateral.add((deterministic.nextDouble() - .5D) * .24D, 0,
                (deterministic.nextDouble() - .5D) * .24D);
        Vec3 motion = new Vec3(lateral.x * (.055D + deterministic.nextDouble() * .045D),
                -.055D - deterministic.nextDouble() * .035D,
                lateral.z * (.055D + deterministic.nextDouble() * .045D));
        CollapseFragmentEntity entity = new CollapseFragmentEntity(level, id, anchor, physical, motion);
        if (!level.addFreshEntity(entity)) return false;
        activeFragments++;
        int count = captured.size();
        int color = ((int)(red / count) << 16) | ((int)(green / count) << 8) | (int)(blue / count);
        BuildEditNetworking.sendCollapseEffect(level, new CollapseEffectPayload(id, anchor, (float)lateral.x,
                (float)lateral.z, Math.min(12F, 2F + count * .15F), color, List.of()));
        return true;
    }

    private void placeFailedFragmentAsRubble(ServerLevel level, List<CapturedBlock> captured) {
        BlockPos impact = captured.get(0).pos();
        int baseY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                impact.getX(), impact.getZ());
        List<SavedBlock> destinations = new ArrayList<>();
        int radius = Math.max(2, Mth.clamp((int)Math.ceil(Math.sqrt(captured.size()) / 2D), 2, 10));
        for (int index = 0; index < captured.size(); index++) {
            CapturedBlock block = captured.get(index);
            int ringX = Math.floorMod(index * 7, radius * 2 + 1) - radius;
            int ringZ = Math.floorMod(index * 11, radius * 2 + 1) - radius;
            int layer = index / ((radius * 2 + 1) * (radius * 2 + 1));
            BlockPos target = new BlockPos(impact.getX() + ringX, baseY + layer, impact.getZ() + ringZ);
            while (!level.isOutsideBuildHeight(target) && !level.getBlockState(target).canBeReplaced()) target = target.above();
            if (level.isOutsideBuildHeight(target)) continue;
            BlockState previous = level.getBlockState(target);
            destinations.add(new SavedBlock(target, previous, level.getFluidState(target),
                    BlockEntityNbt.save(level, target), previous.isAir(), block.state()));
            level.setBlock(target, block.state(), Block.UPDATE_ALL);
        }
        undoBlocks.addAll(destinations);
        pendingImpacts.addLast(new Impact(new BlockPos(impact.getX(), baseY, impact.getZ()), captured.size()));
    }

    private void sendImpactEffects(ServerLevel level) {
        int budget = Math.max(1, BuildEditConfig.collapseMaxEffectGroupsPerTick());
        while (budget-- > 0 && !pendingImpacts.isEmpty()) {
            Impact impact = pendingImpacts.removeFirst();
            float strength = Math.min(16F, 3F + (float)Math.sqrt(impact.mass()) * .7F);
            BuildEditNetworking.sendCollapseEffect(level, new CollapseEffectPayload(id, impact.pos(), 0, 0,
                    strength, 0x8A8175, List.of()));
            level.playSound(null, impact.pos(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS,
                    Math.min(2.5F, .8F + strength * .1F), .45F);
            level.playSound(null, impact.pos(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS,
                    Math.min(1.8F, .5F + strength * .07F), .52F);
        }
    }

    public UndoRecord createUndoRecord() {
        return new UndoRecord(id, "collapse", dimension, System.currentTimeMillis(), undoBlocks);
    }

    public String statusText() {
        int remaining = mode == CollapseMode.DOWN ? remainingPositions.size() : Math.max(0, positions.size() - cursor);
        int eta = (int) Math.ceil(remaining / (double) speed / 20.0D);
        return "BuildEdit " + (paused ? "collapse paused" : mode == CollapseMode.TOPPLE ? "toppling" : "collapsing down") + ": "
                + String.format("%.1f", percentComplete()) + "% (" + cursor + "/" + positions.size()
                + "), zone " + Math.max(0, activeZone) + ", debris " + visualDebris
                + ", protected/skipped " + skipped + ", ETA " + eta + "s";
    }

    private boolean tickTopple(MinecraftServer server, ServerLevel level) {
        if (!toppleLaunched) {
            int processed = 0;
            while (processed < speed && cursor < positions.size()) {
                BlockPos pos = positions.get(cursor++).pos();
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || isProtected(state) || BuildEditConfig.collapseProtectBlockEntities()
                        && level.getBlockEntity(pos) != null) {
                    skipped++;
                } else {
                    toppleCaptured.add(new CapturedBlock(pos, state, state.getMapColor(level, pos).col));
                }
                processed++;
            }
            if (cursor < positions.size()) { sendProgress(server); return false; }
            if (toppleCaptured.isEmpty()) { remainingPositions.clear(); return true; }
            if (!launchTopple(level)) { failed = true; return true; }
            toppleLaunched = true;
            remainingPositions.clear();
            toppleCaptured.clear();
            playFractureSound(level, origin);
        }
        sendProgress(server);
        return activeFragments <= 0;
    }

    private boolean launchTopple(ServerLevel level) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (CapturedBlock block : toppleCaptured) {
            minX = Math.min(minX, block.pos().getX()); minY = Math.min(minY, block.pos().getY());
            minZ = Math.min(minZ, block.pos().getZ()); maxX = Math.max(maxX, block.pos().getX());
            maxZ = Math.max(maxZ, block.pos().getZ());
        }
        double pivotX = direction.stepX() > 0 ? maxX + .5D : direction.stepX() < 0 ? minX + .5D : (minX + maxX + 1) * .5D;
        double pivotZ = direction.stepZ() > 0 ? maxZ + .5D : direction.stepZ() < 0 ? minZ + .5D : (minZ + maxZ + 1) * .5D;
        Vec3 pivot = new Vec3(pivotX, minY, pivotZ);
        Map<Long, List<CapturedBlock>> spatialGroups = new LinkedHashMap<>();
        toppleCaptured.stream().sorted(Comparator.comparingInt((CapturedBlock b) -> b.pos().getY())
                .thenComparingLong(b -> toppleClusterKey(b.pos()))
                .thenComparingInt(b -> b.pos().getX()).thenComparingInt(b -> b.pos().getZ()))
                .forEach(block -> spatialGroups.computeIfAbsent(toppleClusterKey(block.pos()), ignored -> new ArrayList<>())
                        .add(block));
        List<List<CapturedBlock>> toppleBodies = new ArrayList<>();
        for (List<CapturedBlock> group : spatialGroups.values()) {
            for (int offset = 0; offset < group.size(); offset += MAX_TOPPLE_FRAGMENT_BLOCKS) {
                toppleBodies.add(new ArrayList<>(group.subList(offset,
                        Math.min(group.size(), offset + MAX_TOPPLE_FRAGMENT_BLOCKS))));
            }
        }
        List<CollapseFragmentEntity> spawned = new ArrayList<>();
        for (List<CapturedBlock> slice : toppleBodies) {
            int anchorX = (int)Math.round(slice.stream().mapToInt(b -> b.pos().getX()).average().orElse(0));
            int anchorZ = (int)Math.round(slice.stream().mapToInt(b -> b.pos().getZ()).average().orElse(0));
            int anchorY = slice.stream().mapToInt(b -> b.pos().getY()).min().orElse(minY);
            BlockPos anchor = new BlockPos(anchorX, anchorY, anchorZ);
            List<CollapseFragmentEntity.FragmentBlock> physical = new ArrayList<>(slice.size());
            for (CapturedBlock block : slice) physical.add(new CollapseFragmentEntity.FragmentBlock(
                    block.pos().subtract(anchor), block.state()));
            CollapseFragmentEntity entity = CollapseFragmentEntity.toppling(level, id, anchor, physical, pivot,
                    direction.stepX(), direction.stepZ());
            if (!level.addFreshEntity(entity)) {
                for (CollapseFragmentEntity existing : spawned) existing.discard();
                activeFragments = 0;
                return false;
            }
            spawned.add(entity);
        }
        activeFragments = spawned.size();
        for (CapturedBlock block : toppleCaptured) {
            BlockPos pos = block.pos();
            if (undoEnabled) undoBlocks.add(new SavedBlock(pos, block.state(), level.getFluidState(pos),
                    BlockEntityNbt.save(level, pos), false, Blocks.AIR.defaultBlockState()));
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            removed++; visualDebris++;
        }
        int effects = Math.min(8, spawned.size());
        for (int index = 0; index < effects; index++) {
            CollapseFragmentEntity fragment = spawned.get(index);
            BlockPos pos = fragment.blockPosition();
            BuildEditNetworking.sendCollapseEffect(level, new CollapseEffectPayload(id, pos, direction.stepX(),
                    direction.stepZ(), 12F, 0x8A8175, List.of()));
        }
        return true;
    }

    private void collapseBlock(ServerLevel level, BlockPos position, Map<Long, List<CapturedBlock>> groups) {
        remainingPositions.remove(position);
        if (level.isOutsideBuildHeight(position)) { skipped++; return; }
        BlockState state = level.getBlockState(position);
        if (state.isAir() || isProtected(state) || BuildEditConfig.collapseProtectBlockEntities()
                && level.getBlockEntity(position) != null) { skipped++; return; }

        if (undoEnabled) {
            undoBlocks.add(new SavedBlock(position, state, level.getFluidState(position), BlockEntityNbt.save(level, position),
                    false, Blocks.AIR.defaultBlockState()));
        }
        int color = state.getMapColor(level, position).col;
        groups.computeIfAbsent(clusterKey(position), ignored -> new ArrayList<>())
                .add(new CapturedBlock(position.immutable(), state, color));
        visualDebris++;
        if (BuildEditConfig.collapseDropItems()) level.destroyBlock(position, true);
        else level.setBlock(position, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        removed++;
    }

    private void initializeRemaining(ServerLevel level) {
        if (remainingInitialized) return;
        remainingInitialized = true;
        remainingPositions.removeIf(pos -> {
            BlockState state = level.getBlockState(pos);
            return state.isAir() || isProtected(state)
                    || BuildEditConfig.collapseProtectBlockEntities() && level.getBlockEntity(pos) != null;
        });
    }

    /** Recomputes which selected blocks still have a six-neighbour path to real support. */
    private void detachUnsupported(ServerLevel level) {
        if (remainingPositions.isEmpty() || activeFragments >= 64) return;
        Set<BlockPos> unsupported;
        if (mode == CollapseMode.DOWN && cursor >= positions.size()) {
            // Once the selected bearing foot is gone, protected tile entities left in that foot must
            // not make the complete connected tower appear supported forever.
            unsupported = new HashSet<>(remainingPositions);
        } else {
            Set<BlockPos> supported = new HashSet<>();
            Deque<BlockPos> open = new ArrayDeque<>();
            for (BlockPos pos : remainingPositions) {
                BlockPos below = pos.below();
                if (!remainingPositions.contains(below)) {
                    BlockState foundation = level.getBlockState(below);
                    if (!foundation.isAir() && !foundation.getCollisionShape(level, below).isEmpty()) {
                        supported.add(pos); open.addLast(pos);
                    }
                }
            }
            while (!open.isEmpty()) {
                BlockPos pos = open.removeFirst();
                for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                    BlockPos neighbour = pos.relative(side);
                    if (remainingPositions.contains(neighbour) && supported.add(neighbour)) open.addLast(neighbour);
                }
            }
            if (supported.size() == remainingPositions.size()) return;
            unsupported = new HashSet<>(remainingPositions);
            unsupported.removeAll(supported);
        }
        Map<Long, List<BlockPos>> spatialGroups = new LinkedHashMap<>();
        unsupported.stream().sorted(Comparator.comparingInt((BlockPos pos) -> pos.getY())
                .thenComparingLong(CollapseJob::clusterKey)
                .thenComparingInt(pos -> pos.getX()).thenComparingInt(pos -> pos.getZ()))
                .forEach(pos -> spatialGroups.computeIfAbsent(clusterKey(pos), ignored -> new ArrayList<>()).add(pos));
        for (List<BlockPos> group : spatialGroups.values()) {
            for (int offset = 0; offset < group.size() && activeFragments < 64;
                 offset += MAX_PHYSICAL_FRAGMENT_BLOCKS) {
                spawnUnsupportedFragment(level, new ArrayList<>(group.subList(offset,
                        Math.min(group.size(), offset + MAX_PHYSICAL_FRAGMENT_BLOCKS))));
            }
            if (activeFragments >= 64) break;
        }
    }

    private void spawnUnsupportedFragment(ServerLevel level, List<BlockPos> positions) {
        List<CapturedBlock> captured = new ArrayList<>(positions.size());
        for (BlockPos pos : positions) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir()) captured.add(new CapturedBlock(pos, state, state.getMapColor(level, pos).col));
        }
        if (captured.isEmpty()) { remainingPositions.removeAll(positions); return; }
        int centerX = (int) Math.round(captured.stream().mapToInt(block -> block.pos().getX()).average().orElse(0));
        int centerZ = (int) Math.round(captured.stream().mapToInt(block -> block.pos().getZ()).average().orElse(0));
        int bottomY = captured.stream().mapToInt(block -> block.pos().getY()).min().orElse(0);
        BlockPos anchor = new BlockPos(centerX, bottomY, centerZ);
        List<CollapseFragmentEntity.FragmentBlock> physical = new ArrayList<>(captured.size());
        List<CollapseEffectPayload.VisualBlock> visual = new ArrayList<>(captured.size());
        long red = 0, green = 0, blue = 0;
        for (CapturedBlock block : captured) {
            BlockPos relative = block.pos().subtract(anchor);
            physical.add(new CollapseFragmentEntity.FragmentBlock(relative, block.state()));
            visual.add(new CollapseEffectPayload.VisualBlock(relative.getX(), relative.getY(), relative.getZ(), Block.getId(block.state())));
            red += block.color() >> 16 & 255; green += block.color() >> 8 & 255; blue += block.color() & 255;
        }
        Vec3 outward = direction.impulse(anchor, origin);
        CollapseFragmentEntity entity = new CollapseFragmentEntity(level, id, anchor, physical,
                new Vec3(outward.x * .12D, -.08D, outward.z * .12D));
        if (!level.addFreshEntity(entity)) return;
        activeFragments++;
        for (CapturedBlock block : captured) {
            BlockPos pos = block.pos();
            if (undoEnabled) undoBlocks.add(new SavedBlock(pos, block.state(), level.getFluidState(pos),
                    BlockEntityNbt.save(level, pos), false, Blocks.AIR.defaultBlockState()));
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            remainingPositions.remove(pos); removed++; visualDebris++;
        }
        int count = captured.size();
        int color = ((int)(red / count) << 16) | ((int)(green / count) << 8) | (int)(blue / count);
        BuildEditNetworking.sendCollapseEffect(level, new CollapseEffectPayload(id, anchor, (float)outward.x,
                (float)outward.z, Math.min(12F, 2F + count * .28F), color, visual));
    }

    private void sendVisualGroups(ServerLevel level, Map<Long, List<CapturedBlock>> groups) {
        List<List<CapturedBlock>> chunks = new ArrayList<>();
        for (List<CapturedBlock> group : groups.values()) {
            for (int offset = 0; offset < group.size(); offset += MAX_PHYSICAL_FRAGMENT_BLOCKS) {
                chunks.add(new ArrayList<>(group.subList(offset,
                        Math.min(group.size(), offset + MAX_PHYSICAL_FRAGMENT_BLOCKS))));
            }
        }
        // Prefer recognizable composites and use a position hash as a tie-breaker. This prevents a
        // high-speed collapse from spending every packet on the first scan-line of a large facade.
        chunks.sort(Comparator.<List<CapturedBlock>>comparingInt(List::size).reversed()
                .thenComparingLong(chunk -> fractureOrder(chunk.get(0).pos())));
        int packetLimit = Math.min(chunks.size(), BuildEditConfig.collapseMaxEffectGroupsPerTick());
        for (int index = 0; index < chunks.size(); index++) {
            List<CapturedBlock> slice = chunks.get(index);
            int centerX = (int) Math.round(slice.stream().mapToInt(block -> block.pos().getX()).average().orElse(0));
            int centerZ = (int) Math.round(slice.stream().mapToInt(block -> block.pos().getZ()).average().orElse(0));
            int bottomY = slice.stream().mapToInt(block -> block.pos().getY()).min().orElse(0);
            BlockPos anchor = new BlockPos(centerX, bottomY, centerZ);
            List<CollapseEffectPayload.VisualBlock> blocks = new ArrayList<>(slice.size());
            List<CollapseFragmentEntity.FragmentBlock> physical = new ArrayList<>(slice.size());
            long red = 0, green = 0, blue = 0;
            for (CapturedBlock captured : slice) {
                BlockPos relative = captured.pos().subtract(anchor);
                blocks.add(new CollapseEffectPayload.VisualBlock(relative.getX(), relative.getY(), relative.getZ(),
                        Block.getId(captured.state())));
                physical.add(new CollapseFragmentEntity.FragmentBlock(relative, captured.state()));
                red += captured.color() >> 16 & 255;
                green += captured.color() >> 8 & 255;
                blue += captured.color() & 255;
            }
            int count = slice.size();
            int color = ((int) (red / count) << 16) | ((int) (green / count) << 8) | (int) (blue / count);
            Vec3 impulse = direction.impulse(anchor, origin);
            Vec3 motion = new Vec3(impulse.x * (.18D + level.getRandom().nextDouble() * .18D),
                    -.035D - level.getRandom().nextDouble() * .055D,
                    impulse.z * (.24D + level.getRandom().nextDouble() * .22D));
            CollapseFragmentEntity fragment = new CollapseFragmentEntity(level, id, anchor, physical, motion);
            if (level.addFreshEntity(fragment)) {
                activeFragments++;
            } else {
                // Never leave material in the removed-without-fragment state.
                for (CapturedBlock captured : slice) {
                    level.setBlock(captured.pos(), captured.state(), Block.UPDATE_ALL);
                    undoBlocks.removeIf(saved -> saved.pos().equals(captured.pos()));
                    removed = Math.max(0, removed - 1);
                    visualDebris = Math.max(0, visualDebris - 1);
                }
                continue;
            }
            if (index < packetLimit) BuildEditNetworking.sendCollapseEffect(level, new CollapseEffectPayload(id, anchor,
                    (float) impulse.x, (float) impulse.z, Math.min(12.0F, 1.4F + count * 0.3F), color, blocks));
        }
    }

    public void fragmentSettled(List<SavedBlock> destinationUndo) {
        undoBlocks.addAll(destinationUndo);
        activeFragments = Math.max(0, activeFragments - 1);
    }

    public void fragmentImpact(BlockPos position, int mass) {
        pendingImpacts.addLast(new Impact(position.immutable(), mass));
    }

    private void processImpacts(ServerLevel level, Map<Long, List<CapturedBlock>> groups, int groupBudget) {
        while (!pendingImpacts.isEmpty() && groups.size() < groupBudget) {
            Impact impact = pendingImpacts.removeFirst();
            int radius = Mth.clamp((int)Math.ceil(Math.sqrt(impact.mass()) / 4D), 1, 3);
            for (int dx = -radius; dx <= radius; dx++) for (int dy = -1; dy <= 1; dy++)
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) continue;
                    BlockPos pos = impact.pos().offset(dx, dy, dz);
                    if (!remainingPositions.contains(pos)) continue;
                    long key = clusterKey(pos);
                    if (!groups.containsKey(key) && groups.size() >= groupBudget) return;
                    collapseBlock(level, pos, groups);
                }
        }
    }

    private static void playFractureSound(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, SoundSource.BLOCKS, 1.15F, 0.55F);
        level.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1.5F, 0.65F);
    }

    private static long clusterKey(BlockPos pos) {
        return BlockPos.asLong(Math.floorDiv(pos.getX(), 12), Math.floorDiv(pos.getY(), 8), Math.floorDiv(pos.getZ(), 12));
    }

    private static long structuralClusterKey(BlockPos pos) {
        // Six-block cells remain recognisable multi-block panels but do not turn a complete hollow
        // storey into one upright box that can reconstruct the original silhouette after landing.
        return BlockPos.asLong(Math.floorDiv(pos.getX(), 6), Math.floorDiv(pos.getY(), 6),
                Math.floorDiv(pos.getZ(), 6));
    }

    private static long toppleClusterKey(BlockPos pos) {
        return BlockPos.asLong(Math.floorDiv(pos.getX(), 12), Math.floorDiv(pos.getY(), 12), Math.floorDiv(pos.getZ(), 12));
    }

    private static long fractureOrder(BlockPos pos) {
        long value = pos.asLong() * 0x9E3779B97F4A7C15L;
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }

    private static boolean isProtected(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.BEDROCK || block == Blocks.BARRIER || block == Blocks.COMMAND_BLOCK
                || block == Blocks.CHAIN_COMMAND_BLOCK || block == Blocks.REPEATING_COMMAND_BLOCK
                || block == Blocks.STRUCTURE_BLOCK || block == Blocks.JIGSAW;
    }

    private double percentComplete() {
        if (positions.isEmpty()) return 100.0D;
        boolean complete = mode == CollapseMode.DOWN
                ? downPrepared && sourceGeometryCleared && pendingDownFragments.isEmpty()
                    && activeFragments <= 0 && pendingImpacts.isEmpty()
                : cursor >= positions.size() && remainingPositions.isEmpty() && activeFragments <= 0;
        double progress;
        if (mode != CollapseMode.DOWN) {
            progress = cursor * 100.0D / positions.size();
        } else if (!downPrepared) {
            progress = preparationCursor * 12.0D / positions.size();
        } else if (!sourceGeometryCleared) {
            progress = 12.0D + clearingCursor * 18.0D / Math.max(1, downCaptured.size());
        } else {
            int totalFragments = pendingDownFragments.size() + activeFragments;
            progress = totalFragments == 0 ? 100.0D : 30.0D + 69.0D * (1.0D - pendingDownFragments.size() / (double)totalFragments);
        }
        return complete ? 100.0D : Math.min(99.5D, progress);
    }

    private void sendProgress(MinecraftServer server) {
        if (ticks % 5 != 0) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) owner.sendSystemMessage(Component.literal("BuildEdit: " + progressPhase() + "... "
                + String.format("%.1f", percentComplete()) + "% | moving fragments " + activeFragments)
                .withStyle(ChatFormatting.RED), true);
    }

    private String progressPhase() {
        if (mode == CollapseMode.TOPPLE && !toppleLaunched) return "analyzing building";
        if (mode == CollapseMode.DOWN && !downPrepared) return "capturing structure";
        if (mode == CollapseMode.DOWN && !sourceGeometryCleared) return "support failing";
        if (mode == CollapseMode.DOWN && !pendingDownFragments.isEmpty()) return "structure falling";
        if (!remainingPositions.isEmpty()) return "collapse active";
        if (activeFragments > 0) return "debris settling";
        return "completing";
    }

    private record WaveBlock(BlockPos pos, int zone) {}
    private record CapturedBlock(BlockPos pos, BlockState state, int color) {}
    private record Impact(BlockPos pos, int mass) {}
}
