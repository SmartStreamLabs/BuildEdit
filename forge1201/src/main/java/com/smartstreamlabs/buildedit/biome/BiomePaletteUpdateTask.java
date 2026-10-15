package com.smartstreamlabs.buildedit.biome;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.build.ProgressBar;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Changes real 1.20.1 section biome palettes in bounded batches. It deliberately uses the
 * vanilla section container and ChunkMap biome-resend path, not a client-side color override.
 */
public final class BiomePaletteUpdateTask {
    /** Vanilla renders precipitation around the camera, not just at the player's exact block. */
    private static final int WEATHER_MARGIN_BLOCKS = 16;
    /**
     * Biome writes only replace entries in section palettes: they do not run block updates,
     * lighting, neighbour notifications, physics, or block-entity work. A normal placement
     * budget is therefore unnecessarily slow here. This batch makes typical selections atomic
     * while still yielding between ticks for very large selections.
     */
    public static final int FAST_CELLS_PER_TICK = 262_144;
    private final ResourceKey<Level> dimension;
    private final ResourceLocation targetBiome;
    private final int minQuartX;
    private final int maxQuartX;
    private final int minQuartY;
    private final int maxQuartY;
    private final int minQuartZ;
    private final int maxQuartZ;
    private final int minChunkX;
    private final int maxChunkX;
    private final int minChunkZ;
    private final int maxChunkZ;
    private final boolean restoring;
    private final BiomeUndoData restoreData;
    private final List<BiomeQuartUndo> undoChunks = new ArrayList<>();
    private final Set<LevelChunk> dirtyChunks = new LinkedHashSet<>();
    private int chunkX;
    private int chunkZ;
    private int quartX;
    private int quartY;
    private int quartZ;
    private int restoreChunkIndex;
    private int restoreEntryIndex;
    private int processed;
    private int changed;
    private int totalCells;
    private int ticks;
    private boolean initialized;
    private boolean completed;
    private boolean paused;

    public BiomePaletteUpdateTask(BiomePlacement placement) {
        this.dimension = placement.dimension();
        this.targetBiome = placement.targetBiome();
        // Keep a one-chunk climate skirt around the visible terrain selection. It changes no
        // terrain blocks, but stops Vanilla's local weather renderer from showing rain just
        // outside a snowy selection when the player stands near its edge.
        int minX = placement.anchor().getX() - WEATHER_MARGIN_BLOCKS;
        int maxX = placement.anchor().getX() + placement.transformedSize().getX() - 1 + WEATHER_MARGIN_BLOCKS;
        int minZ = placement.anchor().getZ() - WEATHER_MARGIN_BLOCKS;
        int maxZ = placement.anchor().getZ() + placement.transformedSize().getZ() - 1 + WEATHER_MARGIN_BLOCKS;
        this.minQuartX = QuartPos.fromBlock(minX);
        this.maxQuartX = QuartPos.fromBlock(maxX);
        this.minQuartZ = QuartPos.fromBlock(minZ);
        this.maxQuartZ = QuartPos.fromBlock(maxZ);
        this.minQuartY = Integer.MIN_VALUE;
        this.maxQuartY = Integer.MAX_VALUE;
        this.minChunkX = Math.floorDiv(minQuartX, 4);
        this.maxChunkX = Math.floorDiv(maxQuartX, 4);
        this.minChunkZ = Math.floorDiv(minQuartZ, 4);
        this.maxChunkZ = Math.floorDiv(maxQuartZ, 4);
        this.restoring = false;
        this.restoreData = BiomeUndoData.EMPTY;
        this.totalCells = 0;
    }

    private BiomePaletteUpdateTask(ResourceKey<Level> dimension, BiomeUndoData restoreData) {
        this.dimension = dimension;
        this.targetBiome = null;
        this.minQuartX = this.maxQuartX = this.minQuartY = this.maxQuartY = this.minQuartZ = this.maxQuartZ = 0;
        this.minChunkX = this.maxChunkX = this.minChunkZ = this.maxChunkZ = 0;
        this.restoring = true;
        this.restoreData = restoreData;
        this.totalCells = Math.toIntExact(Math.min(Integer.MAX_VALUE,
                restoreData.chunks().stream().mapToLong(chunk -> chunk.entries().length).sum()));
    }

    public static BiomePaletteUpdateTask restore(ResourceKey<Level> dimension, BiomeUndoData undoData) {
        return new BiomePaletteUpdateTask(dimension, undoData == null ? BiomeUndoData.EMPTY : undoData);
    }

    public boolean tick(MinecraftServer server, int budget) throws BuildEditException {
        if (completed) {
            return true;
        }
        ticks++;
        if (paused) {
            return false;
        }
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            throw new BuildEditException("Biome operation world is no longer available.");
        }
        int limit = Math.max(64, Math.min(FAST_CELLS_PER_TICK, budget));
        if (restoring) {
            tickRestore(level, limit);
        } else {
            tickApply(level, limit);
        }
        // Keep the client transition atomic. Streaming individual chunks creates a very visible
        // rain/snow seam while a large selection is still being processed.
        if (completed && !dirtyChunks.isEmpty()) {
            resend(level, dirtyChunks);
        }
        return completed;
    }

    public int processed() {
        return processed;
    }

    public int changed() {
        return changed;
    }

    /**
     * Lets the placement scheduler finish the block and biome phases independently while
     * retaining one shared undo record.
     */
    public boolean isCompleted() {
        return completed;
    }

    public BiomeUndoData undoData() {
        return new BiomeUndoData(undoChunks);
    }

    public String statusText() {
        return restoring ? "Restoring biome data... " + processed + " quart cells" :
                "Applying biome data... " + changed + " quart cells";
    }

    public MutableComponent progressMessage() {
        String phase = restoring ? "Restoring biome" : "Updating biome";
        return Component.literal("BuildEdit " + phase + " " + ProgressBar.render(percentComplete()) + " "
                        + String.format("%.1f", percentComplete()) + "%")
                .withStyle(paused ? ChatFormatting.YELLOW : ChatFormatting.AQUA);
    }

    public boolean shouldSendProgressUpdate() {
        return ticks % 5 == 0;
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
    }

    private void tickApply(ServerLevel level, int limit) throws BuildEditException {
        Holder<Biome> target = resolveBiome(level, targetBiome);
        if (!initialized) {
            initialized = true;
            chunkX = minChunkX;
            chunkZ = minChunkZ;
            quartX = Math.max(minQuartX, chunkX * 4);
            quartZ = Math.max(minQuartZ, chunkZ * 4);
            quartY = QuartPos.fromBlock(level.getMinBuildHeight());
        }
        int maxY = QuartPos.fromBlock(level.getMaxBuildHeight() - 1);
        if (totalCells == 0) {
            totalCells = Math.toIntExact(Math.min(Integer.MAX_VALUE,
                    (long) (maxQuartX - minQuartX + 1)
                            * (maxQuartZ - minQuartZ + 1)
                            * (maxY - quartY + 1)));
        }
        int used = 0;
        while (used < limit && chunkX <= maxChunkX) {
            LevelChunk chunk = level.getChunk(chunkX, chunkZ);
            ChunkUndoBuilder snapshot = new ChunkUndoBuilder(chunkX, chunkZ, QuartPos.fromBlock(level.getMinBuildHeight()));
            boolean changedChunk = false;
            while (used < limit && quartX <= Math.min(maxQuartX, chunkX * 4 + 3)) {
                while (used < limit && quartZ <= Math.min(maxQuartZ, chunkZ * 4 + 3)) {
                    while (used < limit && quartY <= maxY) {
                        Holder<Biome> previous = biomeAt(chunk, quartX, quartY, quartZ);
                        if (!previous.equals(target)) {
                            snapshot.add(quartX & 3, quartY & 3, quartZ & 3, biomeId(previous));
                            setBiome(chunk, quartX, quartY, quartZ, target);
                            changed++;
                            changedChunk = true;
                        }
                        quartY++;
                        processed++;
                        used++;
                    }
                    if (quartY > maxY) {
                        quartY = QuartPos.fromBlock(level.getMinBuildHeight());
                        quartZ++;
                    }
                }
                if (quartZ > Math.min(maxQuartZ, chunkZ * 4 + 3)) {
                    quartZ = Math.max(minQuartZ, chunkZ * 4);
                    quartX++;
                }
            }
            if (changedChunk) {
                chunk.setUnsaved(true);
                dirtyChunks.add(chunk);
                if (!snapshot.isEmpty()) {
                    undoChunks.add(snapshot.build());
                }
            }
            if (quartX > Math.min(maxQuartX, chunkX * 4 + 3)) {
                advanceChunk(level);
            }
        }
        if (chunkX > maxChunkX) {
            completed = true;
        }
    }

    private void tickRestore(ServerLevel level, int limit) throws BuildEditException {
        int used = 0;
        while (used < limit && restoreChunkIndex < restoreData.chunks().size()) {
            BiomeQuartUndo snapshot = restoreData.chunks().get(restoreChunkIndex);
            LevelChunk chunk = level.getChunk(snapshot.chunkX(), snapshot.chunkZ());
            boolean changedChunk = false;
            while (used < limit && restoreEntryIndex < snapshot.entries().length) {
                int packed = snapshot.entries()[restoreEntryIndex++];
                int local = packed >>> 16;
                int paletteIndex = packed & 0xFFFF;
                if (paletteIndex >= snapshot.palette().size()) {
                    continue;
                }
                ResourceLocation source = snapshot.palette().get(paletteIndex);
                Holder<Biome> biome = resolveBiome(level, source);
                setBiome(chunk, Math.floorDiv(chunk.getPos().getMinBlockX(), 4) + (local & 3),
                        QuartPos.fromBlock(level.getMinBuildHeight()) + ((local >>> 2) & 0x7F),
                        Math.floorDiv(chunk.getPos().getMinBlockZ(), 4) + ((local >>> 9) & 3), biome);
                processed++;
                used++;
                changedChunk = true;
            }
            if (changedChunk) {
                chunk.setUnsaved(true);
                dirtyChunks.add(chunk);
            }
            if (restoreEntryIndex >= snapshot.entries().length) {
                restoreEntryIndex = 0;
                restoreChunkIndex++;
            }
        }
        if (restoreChunkIndex >= restoreData.chunks().size()) {
            completed = true;
        }
    }

    private void advanceChunk(ServerLevel level) {
        chunkZ++;
        if (chunkZ > maxChunkZ) {
            chunkZ = minChunkZ;
            chunkX++;
        }
        if (chunkX <= maxChunkX) {
            quartX = Math.max(minQuartX, chunkX * 4);
            quartZ = Math.max(minQuartZ, chunkZ * 4);
            quartY = QuartPos.fromBlock(level.getMinBuildHeight());
        }
    }

    private double percentComplete() {
        if (completed) {
            return 100.0D;
        }
        return totalCells <= 0 ? 0.0D : Math.min(100.0D, processed * 100.0D / totalCells);
    }

    private static Holder<Biome> biomeAt(LevelChunk chunk, int quartX, int quartY, int quartZ) {
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(Math.floorDiv(quartY, 4)));
        return section.getNoiseBiome(quartX & 3, quartY & 3, quartZ & 3);
    }

    @SuppressWarnings("unchecked")
    private static void setBiome(LevelChunk chunk, int quartX, int quartY, int quartZ, Holder<Biome> biome) {
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(Math.floorDiv(quartY, 4)));
        PalettedContainer<Holder<Biome>> container = (PalettedContainer<Holder<Biome>>) section.getBiomes();
        container.set(quartX & 3, quartY & 3, quartZ & 3, biome);
    }

    private static Holder<Biome> resolveBiome(ServerLevel level, ResourceLocation id) throws BuildEditException {
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, id);
        return registry.getHolder(key).orElseThrow(() -> new BuildEditException("Unknown biome '" + id + "'."));
    }

    private static ResourceLocation biomeId(Holder<Biome> holder) throws BuildEditException {
        return holder.unwrapKey().map(ResourceKey::location)
                .orElseThrow(() -> new BuildEditException("Cannot save an unregistered biome for undo."));
    }

    private static void resend(ServerLevel level, Set<LevelChunk> chunks) {
        if (!chunks.isEmpty()) {
            level.getChunkSource().chunkMap.resendBiomesForChunks(new ArrayList<>(chunks));
        }
    }

    private static final class ChunkUndoBuilder {
        private final int chunkX;
        private final int chunkZ;
        private final int minQuartY;
        private final Map<ResourceLocation, Integer> paletteIndexes = new LinkedHashMap<>();
        private final IntArrayList entries = new IntArrayList();

        private ChunkUndoBuilder(int chunkX, int chunkZ, int minQuartY) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minQuartY = minQuartY;
        }

        private void add(int localX, int localY, int localZ, ResourceLocation biome) {
            int palette = paletteIndexes.computeIfAbsent(biome, ignored -> paletteIndexes.size());
            int local = (localX & 3) | (((localY - minQuartY) & 0x7F) << 2) | ((localZ & 3) << 9);
            entries.add((local << 16) | (palette & 0xFFFF));
        }

        private boolean isEmpty() {
            return entries.isEmpty();
        }

        private BiomeQuartUndo build() {
            return new BiomeQuartUndo(chunkX, chunkZ, new ArrayList<>(paletteIndexes.keySet()), entries.toIntArray());
        }
    }
}
