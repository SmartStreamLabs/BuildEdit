package com.smartstreamlabs.buildedit.biome;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.terrain.TerrainClassifier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Normal biome conversion preserves the existing world. It attaches real biome palette changes
 * to the existing BuildEdit operation and plans conservative climate effects. Cold targets add
 * natural-looking snow/ice; warm targets reverse those same surface effects without touching
 * structures or deeper terrain.
 */
final class BiomeTransformationPlanner {
    private static final long MAX_SURFACE_COLUMNS = 1_000_000L;
    private final TerrainClassifier terrain = new TerrainClassifier();

    BiomeTransformationPlan plan(ServerLevel level, ForestSelection selection, ResourceLocation targetId, long seed)
            throws BuildEditException {
        if (selection.surfaceArea() > MAX_SURFACE_COLUMNS) {
            throw new BuildEditException("Biome selection has " + selection.surfaceArea()
                    + " surface columns; reduce it below " + MAX_SURFACE_COLUMNS + ".");
        }
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> target = registry.getHolder(ResourceKey.create(Registries.BIOME, targetId))
                .orElseThrow(() -> new BuildEditException("Unknown biome '" + targetId + "'."));
        SafeBiomeEffects effects = SafeBiomeEffects.from(target);
        Map<BlockPos, BlockState> additions = new LinkedHashMap<>();
        Set<BlockPos> removals = new LinkedHashSet<>();
        Counters counters = new Counters();

        for (int x = selection.min().getX(); x <= selection.max().getX(); x++) {
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++) {
                counters.surfaceColumns++;
                BlockPos surface = worldSurface(level, x, z);
                if (surface == null) continue;
                if (tryMeltNaturalSnow(level, surface, effects, removals)) {
                    counters.meltedSnow++;
                    continue;
                }
                if (tryThawNaturalIce(level, surface, effects, additions)) {
                    counters.thawedIce++;
                    continue;
                }
                if (tryFreezeNaturalWater(level, surface, effects, additions)) {
                    counters.frozenWater++;
                    continue;
                }
                BlockPos snowPosition = surface.above();
                if (canAddSnow(level, surface, snowPosition, effects)) {
                    additions.put(snowPosition.immutable(), Blocks.SNOW.defaultBlockState());
                    counters.snowLayers++;
                }
            }
        }

        BlockPos origin = new BlockPos(selection.min().getX(), selection.min().getY(), selection.min().getZ());
        SchematicData schematic = toSchematic(selection, origin, targetId, additions, removals);
        int minQuartX = Math.floorDiv(selection.min().getX(), 4);
        int maxQuartX = Math.floorDiv(selection.max().getX(), 4);
        int minQuartZ = Math.floorDiv(selection.min().getZ(), 4);
        int maxQuartZ = Math.floorDiv(selection.max().getZ(), 4);
        int quartY = Math.floorDiv(level.getMaxBuildHeight() - level.getMinBuildHeight() + 3, 4);
        int quartChanges = Math.toIntExact(Math.min(Integer.MAX_VALUE,
                (long) (maxQuartX - minQuartX + 1) * (maxQuartZ - minQuartZ + 1) * quartY));
        int chunks = (Math.floorDiv(selection.max().getX(), 16) - Math.floorDiv(selection.min().getX(), 16) + 1)
                * (Math.floorDiv(selection.max().getZ(), 16) - Math.floorDiv(selection.min().getZ(), 16) + 1);
        int physicalChanges = additions.size() + removals.size();
        BuildEdit.LOGGER.info("BuildEdit safe biome plan: target={}, columns={}, snowLayers={}, frozenWater={}, "
                        + "meltedSnow={}, thawedIce={}, physicalChanges={}, biomeQuartChanges={}, chunks={}",
                targetId, counters.surfaceColumns, counters.snowLayers, counters.frozenWater,
                counters.meltedSnow, counters.thawedIce, physicalChanges,
                quartChanges, chunks);
        return new BiomeTransformationPlan(targetId, seed, schematic, origin, counters.surfaceColumns, 0,
                physicalChanges, 0, 0, quartChanges, chunks);
    }

    private static BlockPos worldSurface(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) return null;
        return new BlockPos(x, y, z);
    }

    private boolean tryFreezeNaturalWater(ServerLevel level, BlockPos position, SafeBiomeEffects effects,
                                          Map<BlockPos, BlockState> additions) {
        BlockState state = level.getBlockState(position);
        if (!state.is(Blocks.WATER) || !state.getFluidState().isSource() || level.getBlockEntity(position) != null) {
            return false;
        }
        if (!effects.shouldFreeze(level, position) || !hasNaturalWaterContext(level, position)) return false;
        additions.put(position.immutable(), Blocks.ICE.defaultBlockState());
        return true;
    }

    /**
     * Removes the thin, exposed snow layer produced by a prior cold biome conversion. Snow can
     * legitimately sit on roofs and leaves, so requiring natural support leaves obvious climate
     * leftovers behind when the same selected area becomes warm again.
     */
    private boolean tryMeltNaturalSnow(ServerLevel level, BlockPos position, SafeBiomeEffects effects,
                                       Set<BlockPos> removals) {
        BlockState state = level.getBlockState(position);
        if (!state.is(Blocks.SNOW) || state.getValue(SnowLayerBlock.LAYERS) != 1
                || effects.shouldKeepSnow(level, position)) {
            return false;
        }
        if (!level.canSeeSky(position)) {
            return false;
        }
        removals.add(position.immutable());
        return true;
    }

    /** Restores shallow natural surface water after the planner previously froze it. */
    private boolean tryThawNaturalIce(ServerLevel level, BlockPos position, SafeBiomeEffects effects,
                                      Map<BlockPos, BlockState> additions) {
        if (!level.getBlockState(position).is(Blocks.ICE) || effects.shouldKeepIce(level, position)) {
            return false;
        }
        if (!hasNaturalWaterContext(level, position) || !level.canSeeSky(position.above())) {
            return false;
        }
        additions.put(position.immutable(), Blocks.WATER.defaultBlockState());
        return true;
    }

    private boolean hasNaturalWaterContext(ServerLevel level, BlockPos position) {
        BlockPos below = position.below();
        if (!terrain.isNatural(level, below, level.getBlockState(below))) return false;
        for (BlockPos nearby : BlockPos.betweenClosed(position.offset(-1, -1, -1), position.offset(1, 1, 1))) {
            if (level.getBlockEntity(nearby) != null) return false;
            TerrainClassifier.Kind kind = terrain.classify(level, nearby, level.getBlockState(nearby));
            if (kind == TerrainClassifier.Kind.STRUCTURE) return false;
        }
        return true;
    }

    private static boolean canAddSnow(ServerLevel level, BlockPos support, BlockPos position, SafeBiomeEffects effects) {
        if (level.getBlockEntity(support) != null || !level.getBlockState(position).isAir()) return false;
        return effects.shouldAddSnow(level, position);
    }

    private static SchematicData toSchematic(ForestSelection selection, BlockPos origin, ResourceLocation targetId,
                                             Map<BlockPos, BlockState> additions, Set<BlockPos> removals) {
        int maxY = Math.max(origin.getY(), selection.max().getY());
        List<SchematicBlock> blocks = new ArrayList<>(additions.size());
        for (Map.Entry<BlockPos, BlockState> entry : additions.entrySet()) {
            BlockPos pos = entry.getKey();
            maxY = Math.max(maxY, pos.getY());
            blocks.add(new SchematicBlock(pos.getX() - origin.getX(), pos.getY() - origin.getY(),
                    pos.getZ() - origin.getZ(), entry.getValue(), null));
        }
        Dimensions size = new Dimensions(selection.width(), Math.max(1, maxY - origin.getY() + 1), selection.depth());
        int[] carveAirCells = removals.stream()
                .mapToInt(position -> packAirCell(position, origin, size))
                .filter(cell -> cell >= 0)
                .toArray();
        return new SchematicData("Safe Biome Conversion - " + targetId, size, blocks, size.volume(), null, carveAirCells);
    }

    private static int packAirCell(BlockPos position, BlockPos origin, Dimensions size) {
        int x = position.getX() - origin.getX();
        int y = position.getY() - origin.getY();
        int z = position.getZ() - origin.getZ();
        if (x < 0 || x >= size.getX() || y < 0 || y >= size.getY() || z < 0 || z >= size.getZ()) {
            return -1;
        }
        return x + size.getX() * (z + size.getZ() * y);
    }

    private static final class Counters {
        private int surfaceColumns;
        private int snowLayers;
        private int frozenWater;
        private int meltedSnow;
        private int thawedIce;
    }
}
