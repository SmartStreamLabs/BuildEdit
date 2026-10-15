package com.smartstreamlabs.buildedit.nature;

import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.terrain.TerrainClassifier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** Reads a selection once and indexes only exposed, non-functional surfaces for the planners. */
final class NatureAnalyzer {
    private static final long MAX_ANALYSIS_CELLS = 1_200_000L;
    private final TerrainClassifier terrain = new TerrainClassifier();

    NatureAnalysis analyze(ServerLevel level, ForestSelection selection) {
        int stride = Math.max(1, (int) Math.ceil(Math.cbrt(selection.volume() / (double) MAX_ANALYSIS_CELLS)));
        List<NatureSurface> surfaces = new ArrayList<>();
        int scanned = 0;
        int nonAir = 0;
        int protectedBlocks = 0;
        int tops = 0;
        int sides = 0;
        int edges = 0;
        int undersides = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = selection.min().getY(); y <= selection.max().getY(); y += stride) {
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z += stride) {
                for (int x = selection.min().getX(); x <= selection.max().getX(); x += stride) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    scanned++;
                    if (state.isAir() || !state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES)) continue;
                    nonAir++;
                    if (isProtected(level, cursor, state)) {
                        protectedBlocks++;
                        continue;
                    }
                    NatureSurface surface = classify(level, cursor, state);
                    if (surface != null) {
                        surfaces.add(surface);
                        switch (surface.orientation()) {
                            case TOP -> tops++;
                            case SIDE -> sides++;
                            case EDGE -> edges++;
                            case UNDERSIDE -> undersides++;
                        }
                    }
                }
            }
        }
        return new NatureAnalysis(List.copyOf(surfaces), scanned, nonAir, protectedBlocks, tops, sides, edges, undersides);
    }

    private NatureSurface classify(ServerLevel level, BlockPos pos, BlockState state) {
        boolean aboveAir = level.getBlockState(pos.above()).isAir();
        boolean belowAir = level.getBlockState(pos.below()).isAir();
        Direction side = firstOpenSide(level, pos);
        if (!aboveAir && !belowAir && side == null) return null;
        boolean structural = terrain.classify(level, pos, state) == TerrainClassifier.Kind.STRUCTURE
                || hasManufacturedMaterial(state);
        // Natural terrain is deliberately excluded from the primary Nature domain. It must never
        // win the planning budget merely because it has many easy exposed blocks.
        if (!structural) return null;
        NatureSurface.Orientation orientation = aboveAir && side != null ? NatureSurface.Orientation.EDGE
                : aboveAir ? NatureSurface.Orientation.TOP
                : side != null ? NatureSurface.Orientation.SIDE : NatureSurface.Orientation.UNDERSIDE;
        return new NatureSurface(pos.immutable(), state, orientation, side, structural, false,
                !level.canSeeSky(pos.above()) || !aboveAir);
    }

    private static Direction firstOpenSide(ServerLevel level, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.relative(direction)).isAir()) return direction;
        }
        return null;
    }

    private static boolean isProtected(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) != null || state.is(BlockTags.RAILS)
                || state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REPEATER) || state.is(Blocks.COMPARATOR)
                || state.is(Blocks.COMMAND_BLOCK) || state.is(Blocks.CHAIN_COMMAND_BLOCK)
                || state.is(Blocks.REPEATING_COMMAND_BLOCK) || state.is(Blocks.STRUCTURE_BLOCK)
                || state.is(Blocks.JIGSAW) || state.is(Blocks.BARRIER)) return true;
        String name = state.getBlock().builtInRegistryHolder().key().identifier().getPath();
        return name.contains("machine") || name.contains("generator") || name.contains("controller")
                || name.contains("terminal") || name.contains("storage") || name.contains("cable");
    }

    private static boolean hasManufacturedMaterial(BlockState state) {
        String name = state.getBlock().builtInRegistryHolder().key().identifier().getPath();
        return name.contains("brick") || name.contains("concrete") || name.contains("tile") || name.contains("asphalt")
                || name.contains("pavement") || name.contains("sidewalk") || name.contains("road")
                || name.contains("metal") || name.contains("plank") || name.contains("glass")
                || name.contains("wall") || name.contains("fence") || name.contains("bar") || name.contains("slab")
                || name.contains("stairs") || name.contains("pillar") || name.contains("column");
    }
}
