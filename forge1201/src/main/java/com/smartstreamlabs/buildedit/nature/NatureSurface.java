package com.smartstreamlabs.buildedit.nature;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/** One exposed, editable block discovered during the single server-side analysis pass. */
record NatureSurface(BlockPos pos, BlockState state, Orientation orientation, Direction exposedSide,
                     boolean structural, boolean protectedBlock, boolean shaded) {
    enum Orientation { TOP, SIDE, UNDERSIDE, EDGE }
}
