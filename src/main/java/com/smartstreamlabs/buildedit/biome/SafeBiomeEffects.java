package com.smartstreamlabs.buildedit.biome;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

/** Safe, additive climate effects driven by the requested biome's real temperature rules. */
final class SafeBiomeEffects {
    private final Biome target;

    private SafeBiomeEffects(Biome target) {
        this.target = target;
    }

    static SafeBiomeEffects from(Holder<Biome> target) {
        return new SafeBiomeEffects(target.value());
    }

    boolean shouldAddSnow(ServerLevel level, BlockPos position) {
        return level.canSeeSky(position) && target.shouldSnow(level, position);
    }

    boolean shouldFreeze(ServerLevel level, BlockPos position) {
        return level.canSeeSky(position.above()) && target.shouldFreeze(level, position, false);
    }

    boolean shouldKeepSnow(ServerLevel level, BlockPos position) {
        return shouldAddSnow(level, position);
    }

    boolean shouldKeepIce(ServerLevel level, BlockPos position) {
        return shouldFreeze(level, position);
    }
}
