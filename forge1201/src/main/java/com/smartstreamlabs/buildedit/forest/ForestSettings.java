package com.smartstreamlabs.buildedit.forest;

import net.minecraft.resources.ResourceLocation;

/** Automatically derived, safe settings for one biome-styled forest preview. */
public record ForestSettings(ResourceLocation biomeId, long seed, double density, double treeMultiplier,
                             double plantMultiplier, ReplaceMode replaceMode) {
    public enum ReplaceMode {
        SAFE
    }

    public static ForestSettings automatic(ResourceLocation biomeId, long seed,
                                           BiomeVegetationResolver.VegetationProfile vegetation) {
        return automatic(biomeId, seed, vegetation.trees().size(), vegetation.plants().size());
    }

    static ForestSettings automatic(ResourceLocation biomeId, long seed, int treeFeatureCount, int plantFeatureCount) {
        double density;
        if (treeFeatureCount >= 4) {
            density = 0.80D;
        } else if (treeFeatureCount >= 2) {
            density = 0.65D;
        } else if (treeFeatureCount == 1) {
            density = 0.50D;
        } else if (plantFeatureCount > 0) {
            density = 0.35D;
        } else {
            density = 0.0D;
        }

        double trees = treeFeatureCount == 0 ? 0.0D : Math.min(1.20D, 0.85D + treeFeatureCount * 0.10D);
        double plants = plantFeatureCount == 0 ? 0.0D : Math.min(1.0D, 0.60D + plantFeatureCount * 0.10D);
        return new ForestSettings(biomeId, seed, density, trees, plants, ReplaceMode.SAFE);
    }

    public ForestSettings withSeed(long replacementSeed) {
        return new ForestSettings(biomeId, replacementSeed, density, treeMultiplier, plantMultiplier, replaceMode);
    }
}
