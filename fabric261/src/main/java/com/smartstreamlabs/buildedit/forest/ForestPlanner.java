package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelSimulatedReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.server.level.ServerLevel;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Builds an in-memory forest change set. It invokes registered trunk and foliage placers but captures their
 * output, so biome vegetation is never executed directly against the live world before confirmation.
 */
public final class ForestPlanner {
    public ForestPlan plan(ServerLevel level, ForestSelection selection, ForestSettings settings,
                           BiomeVegetationResolver.ResolvedBiome biome) throws BuildEditException {
        validateSelection(selection);
        BiomeVegetationResolver.VegetationProfile vegetation = biome.vegetation();

        Map<Long, BlockPos> surfaces = findSurfaces(level, selection);
        if (surfaces.isEmpty()) {
            throw new BuildEditException("The selection contains no usable terrain surface.");
        }

        RandomSource random = RandomSource.create(settings.seed());
        Map<BlockPos, BlockState> planned = new LinkedHashMap<>();
        TreePlanningStats treeStats = new TreePlanningStats();
        int trees = planTrees(level, selection, settings, vegetation.trees(), surfaces, random, planned, treeStats);
        int plants = planPlants(level, selection, settings, vegetation.plants(), surfaces, random, planned);
        BuildEdit.LOGGER.info("BuildEdit Forest {}: tree features={}, attempts={}, placed={}, rejected ground={}, feature={}, bounds={}, collision={}, captured logs={}, leaves={}",
                biome.id(), vegetation.trees().size(), treeStats.attempts, treeStats.placed, treeStats.invalidGround,
                treeStats.featureFailure, treeStats.outsideBounds, treeStats.collision,
                treeStats.capturedLogs, treeStats.capturedLeaves);
        if (planned.size() > BuildEditConfig.maxForestGeneratedBlocks()) {
            throw new BuildEditException("Forest preview would contain " + planned.size() + " blocks, exceeding maxForestGeneratedBlocks "
                    + BuildEditConfig.maxForestGeneratedBlocks() + ".");
        }

        int originY = surfaces.values().stream().mapToInt(BlockPos::getY).min().orElse(selection.min().getY());
        int maximumY = Math.max(originY, planned.keySet().stream().mapToInt(BlockPos::getY).max().orElse(originY));
        BlockPos origin = new BlockPos(selection.min().getX(), originY, selection.min().getZ());
        List<SchematicBlock> blocks = planned.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> entry) -> entry.getKey().getY())
                        .thenComparingInt(entry -> entry.getKey().getX())
                        .thenComparingInt(entry -> entry.getKey().getZ()))
                .map(entry -> new SchematicBlock(
                        entry.getKey().getX() - origin.getX(),
                        entry.getKey().getY() - origin.getY(),
                        entry.getKey().getZ() - origin.getZ(),
                        entry.getValue(), null))
                .toList();
        SchematicData schematic = new SchematicData(
                "forest/" + biome.id().getNamespace() + "/" + biome.id().getPath() + "/" + settings.seed(),
                new Dimensions(selection.width(), maximumY - originY + 1, selection.depth()), blocks,
                (long) selection.width() * (maximumY - originY + 1) * selection.depth());
        return new ForestPlan(schematic, biome.id(), settings.seed(), selection, origin, trees, plants,
                vegetation.trees().size(), vegetation.plants().size());
    }

    private static int planTrees(ServerLevel level, ForestSelection selection, ForestSettings settings,
                                 List<TreeConfiguration> treeFeatures, Map<Long, BlockPos> surfaces,
                                 RandomSource random, Map<BlockPos, BlockState> planned, TreePlanningStats stats) {
        if (treeFeatures.isEmpty() || settings.density() <= 0.0D || settings.treeMultiplier() <= 0.0D) {
            return 0;
        }
        int target = Math.max(1, (int) Math.round(selection.surfaceArea() * 0.0035D
                * settings.density() * settings.treeMultiplier()));
        int attempts = Math.max(target * 7, 32);
        int placed = 0;
        for (int attempt = 0; attempt < attempts && placed < target; attempt++) {
            stats.attempts++;
            BlockPos surface = randomSurface(selection, surfaces, random);
            if (surface == null || !isNaturalGround(level, surface)) {
                stats.invalidGround++;
                continue;
            }
            BlockPos base = surface.above();
            TreeConfiguration configuration = treeFeatures.get(random.nextInt(treeFeatures.size()));
            BlockState dirt = configuration.belowTrunkProvider.getState(level, random, surface);
            Map<BlockPos, BlockState> candidate = captureTree(level, configuration, base, random);
            if (candidate.isEmpty()) {
                stats.featureFailure++;
                continue;
            }
            stats.capture(candidate);
            if (escapesSelectionFootprint(selection, candidate)) {
                stats.outsideBounds++;
                continue;
            }
            if (!canPlace(level, selection, settings.replaceMode(), candidate, planned)) {
                stats.collision++;
                continue;
            }
            if (isSafeGroundReplacement(level, surface, settings.replaceMode())) {
                candidate.put(surface, dirt);
            }
            planned.putAll(candidate);
            placed++;
            stats.placed++;
        }
        return placed;
    }

    private static int planPlants(ServerLevel level, ForestSelection selection, ForestSettings settings,
                                  List<BlockStateProvider> plantProviders, Map<Long, BlockPos> surfaces,
                                  RandomSource random, Map<BlockPos, BlockState> planned) {
        if (plantProviders.isEmpty() || settings.density() <= 0.0D || settings.plantMultiplier() <= 0.0D) {
            return 0;
        }
        int target = Math.max(1, (int) Math.round(selection.surfaceArea() * 0.12D
                * settings.density() * settings.plantMultiplier()));
        int attempts = Math.max(target * 3, 32);
        int placed = 0;
        for (int attempt = 0; attempt < attempts && placed < target; attempt++) {
            BlockPos surface = randomSurface(selection, surfaces, random);
            if (surface == null || !isNaturalGround(level, surface)) {
                continue;
            }
            BlockPos position = surface.above();
            BlockState state = plantProviders.get(random.nextInt(plantProviders.size())).getState(level, random, position);
            if (state.isAir() || !isForestUnderstory(state) || !state.canSurvive(level, position)) {
                continue;
            }
            Map<BlockPos, BlockState> candidate = new LinkedHashMap<>();
            addPlant(candidate, position, state);
            if (!canPlace(level, selection, settings.replaceMode(), candidate, planned)) {
                continue;
            }
            planned.putAll(candidate);
            placed++;
        }
        return placed;
    }

    /** Crop and gourd patches are biome decoration, but are not natural forest undergrowth. */
    static boolean isForestUnderstory(BlockState state) {
        return !state.is(Blocks.PUMPKIN)
                && !state.is(Blocks.CARVED_PUMPKIN)
                && !state.is(Blocks.JACK_O_LANTERN)
                && !state.is(Blocks.PUMPKIN_STEM)
                && !state.is(Blocks.ATTACHED_PUMPKIN_STEM)
                && !state.is(Blocks.MELON)
                && !state.is(Blocks.MELON_STEM)
                && !state.is(Blocks.ATTACHED_MELON_STEM);
    }

    private static Map<Long, BlockPos> findSurfaces(ServerLevel level, ForestSelection selection) {
        Map<Long, BlockPos> surfaces = new HashMap<>();
        for (int x = selection.min().getX(); x <= selection.max().getX(); x++) {
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockPos surface = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(surface);
                if (!state.getFluidState().isEmpty() || !isNaturalGround(level, surface)) {
                    continue;
                }
                surfaces.put(columnKey(x, z), surface);
            }
        }
        return surfaces;
    }

    private static Map<BlockPos, BlockState> captureTree(ServerLevel level, TreeConfiguration configuration,
                                                          BlockPos base, RandomSource random) {
        Map<BlockPos, BlockState> captured = new LinkedHashMap<>();
        int height = configuration.trunkPlacer.getTreeHeight(random);
        List<FoliagePlacer.FoliageAttachment> attachments = configuration.trunkPlacer.placeTrunk(
                level, (position, state) -> captured.put(position.immutable(), state), random, height, base, configuration);
        CapturingFoliageSetter setter = new CapturingFoliageSetter(captured);
        int foliageHeight = configuration.foliagePlacer.foliageHeight(random, height, configuration);
        for (FoliagePlacer.FoliageAttachment attachment : attachments) {
            int foliageRadius = configuration.foliagePlacer.foliageRadius(random, attachment.radiusOffset());
            configuration.foliagePlacer.createFoliage(level, setter, random, configuration, height,
                    attachment, foliageHeight, foliageRadius);
        }
        return captured;
    }

    private static void addPlant(Map<BlockPos, BlockState> target, BlockPos position, BlockState state) {
        if (state.isAir()) {
            return;
        }
        if (state.getBlock() instanceof DoublePlantBlock) {
            target.put(position, state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER));
            target.put(position.above(), state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
            return;
        }
        target.put(position, state);
    }

    private static boolean canPlace(ServerLevel level, ForestSelection selection, ForestSettings.ReplaceMode replaceMode,
                                    Map<BlockPos, BlockState> candidate, Map<BlockPos, BlockState> planned) {
        for (Map.Entry<BlockPos, BlockState> entry : candidate.entrySet()) {
            BlockPos position = entry.getKey();
            if (!selection.containsColumn(position) || level.isOutsideBuildHeight(position) || !level.getWorldBorder().isWithinBounds(position)) {
                return false;
            }
            if (planned.containsKey(position)) {
                return false;
            }
            BlockState existing = level.getBlockState(position);
            if (!canReplace(level, position, existing, replaceMode)
                    && !isSafeGroundReplacement(level, position, replaceMode)) {
                return false;
            }
        }
        return true;
    }

    private static boolean escapesSelectionFootprint(ForestSelection selection, Map<BlockPos, BlockState> candidate) {
        return candidate.keySet().stream().anyMatch(position -> !selection.containsColumn(position));
    }

    private static boolean isNaturalGround(ServerLevel level, BlockPos position) {
        BlockState state = level.getBlockState(position);
        return state.isFaceSturdy(level, position, Direction.UP)
                && (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.MYCELIUM) || state.is(Blocks.PODZOL));
    }

    private static boolean isSafeGroundReplacement(ServerLevel level, BlockPos position, ForestSettings.ReplaceMode mode) {
        return level.getBlockEntity(position) == null && isNaturalGround(level, position);
    }

    private static boolean canReplace(ServerLevel level, BlockPos position, BlockState state, ForestSettings.ReplaceMode mode) {
        if (level.getBlockEntity(position) != null) {
            return false;
        }
        return state.isAir() || state.canBeReplaced() || state.is(BlockTags.LEAVES)
                || state.getBlock() instanceof BushBlock || state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK);
    }

    private static BlockPos randomSurface(ForestSelection selection, Map<Long, BlockPos> surfaces, RandomSource random) {
        if (surfaces.isEmpty()) {
            return null;
        }
        int x = selection.min().getX() + random.nextInt(selection.width());
        int z = selection.min().getZ() + random.nextInt(selection.depth());
        BlockPos direct = surfaces.get(columnKey(x, z));
        if (direct != null) {
            return direct;
        }
        int attempts = 8;
        while (attempts-- > 0) {
            x = selection.min().getX() + random.nextInt(selection.width());
            z = selection.min().getZ() + random.nextInt(selection.depth());
            BlockPos candidate = surfaces.get(columnKey(x, z));
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static void validateSelection(ForestSelection selection) throws BuildEditException {
        if (selection.surfaceArea() > BuildEditConfig.maxForestSurfaceArea()) {
            throw new BuildEditException("Forest selection surface " + selection.surfaceArea() + " exceeds maxForestSurfaceArea "
                    + BuildEditConfig.maxForestSurfaceArea() + ".");
        }
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private static final class TreePlanningStats {
        private int attempts;
        private int placed;
        private int invalidGround;
        private int featureFailure;
        private int outsideBounds;
        private int collision;
        private int capturedLogs;
        private int capturedLeaves;

        private void capture(Map<BlockPos, BlockState> candidate) {
            for (BlockState state : candidate.values()) {
                if (state.is(BlockTags.LOGS)) {
                    capturedLogs++;
                }
                if (state.is(BlockTags.LEAVES)) {
                    capturedLeaves++;
                }
            }
        }
    }

    private static final class CapturingFoliageSetter implements FoliagePlacer.FoliageSetter {
        private final Map<BlockPos, BlockState> blocks;

        private CapturingFoliageSetter(Map<BlockPos, BlockState> blocks) {
            this.blocks = blocks;
        }

        @Override
        public void set(BlockPos position, BlockState state) {
            blocks.put(position.immutable(), state);
        }

        @Override
        public boolean isSet(BlockPos position) {
            return blocks.containsKey(position);
        }
    }

    private static final class CapturingReader implements LevelSimulatedReader {
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> captured;

        private CapturingReader(ServerLevel level, Map<BlockPos, BlockState> captured) {
            this.level = level;
            this.captured = captured;
        }

        @Override
        public boolean isStateAtPosition(BlockPos position, java.util.function.Predicate<BlockState> predicate) {
            return predicate.test(captured.getOrDefault(position, level.getBlockState(position)));
        }

        @Override
        public boolean isFluidAtPosition(BlockPos position, java.util.function.Predicate<net.minecraft.world.level.material.FluidState> predicate) {
            return predicate.test(level.getFluidState(position));
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> Optional<T> getBlockEntity(BlockPos position, BlockEntityType<T> type) {
            BlockEntity entity = level.getBlockEntity(position);
            return entity != null && entity.getType() == type ? Optional.of((T) entity) : Optional.empty();
        }

        @Override
        public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos position) {
            return new BlockPos(position.getX(), level.getHeight(type, position.getX(), position.getZ()), position.getZ());
        }
    }
}
