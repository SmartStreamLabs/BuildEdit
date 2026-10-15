package com.smartstreamlabs.buildedit.terrain;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;

/** Classifies a near-surface block using tags plus its local terrain context. */
public final class TerrainClassifier {
    public enum Kind { NATURAL, VEGETATION, TREE, WATER, STRUCTURE, UNKNOWN }

    public Kind classify(ServerLevel level, BlockPos position, BlockState state) {
        if (!state.getFluidState().isEmpty()) {
            return Kind.WATER;
        }
        if (isVegetation(state)) {
            return Kind.VEGETATION;
        }
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
            return Kind.TREE;
        }
        if (level.getBlockEntity(position) != null || isConstructed(state)) {
            return Kind.STRUCTURE;
        }
        if (isTaggedNatural(state) || hasNaturalColumnContext(level, position, state)) {
            return Kind.NATURAL;
        }
        return Kind.UNKNOWN;
    }

    public boolean isNatural(ServerLevel level, BlockPos position, BlockState state) {
        return classify(level, position, state) == Kind.NATURAL;
    }

    private static boolean isTaggedNatural(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.TERRACOTTA)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.END_STONE) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.MUD);
    }

    private static boolean hasNaturalColumnContext(ServerLevel level, BlockPos position, BlockState state) {
        if (!state.isSolidRender(level, position)) {
            return false;
        }
        int solidBelow = 0;
        for (int depth = 1; depth <= 3; depth++) {
            BlockPos below = position.below(depth);
            BlockState candidate = level.getBlockState(below);
            if (level.getBlockEntity(below) != null || !candidate.getFluidState().isEmpty()) {
                return false;
            }
            if (candidate.isSolidRender(level, below)) {
                solidBelow++;
            }
        }
        // Unknown modded soil and stone is considered terrain only when it is part of a dense column.
        return solidBelow >= 2;
    }

    private static boolean isVegetation(BlockState state) {
        return state.is(Blocks.SNOW) || state.canBeReplaced();
    }

    private static boolean isConstructed(BlockState state) {
        String path = state.getBlock().builtInRegistryHolder().key().location().getPath();
        return path.contains("concrete") || path.contains("brick") || path.contains("glass")
                || path.contains("plank") || path.contains("door") || path.contains("trapdoor")
                || path.contains("fence") || path.contains("wall") || path.contains("rail")
                || path.contains("redstone") || path.contains("lamp") || path.contains("lantern")
                || path.contains("sign") || path.contains("bed") || path.contains("chest")
                || path.contains("barrel") || path.contains("furnace") || path.contains("cobblestone")
                || path.contains("road") || path.contains("asphalt") || path.contains("pavement")
                || path.contains("sidewalk") || state.is(Blocks.DIRT_PATH);
    }
}
