package com.smartstreamlabs.buildedit.nature;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Safe built-in ageing variants. Unknown and modded materials deliberately remain unchanged. */
final class AgeVariantRegistry {
    BlockState agedVariant(BlockState original, double ageNoise) {
        if (original.is(Blocks.STONE_BRICKS)) return ageNoise > .68D ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState() : Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        if (original.is(Blocks.COBBLESTONE)) return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        if (original.is(Blocks.DEEPSLATE_BRICKS)) return Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
        if (original.is(Blocks.DEEPSLATE_TILES)) return Blocks.CRACKED_DEEPSLATE_TILES.defaultBlockState();
        return original;
    }
}
