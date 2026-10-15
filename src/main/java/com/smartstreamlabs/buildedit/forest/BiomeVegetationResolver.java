package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.BuildEditException;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.SimpleRandomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads only a biome's VEGETAL_DECORATION feature graph; ores and terrain features are never considered. */
public final class BiomeVegetationResolver {
    public ResolvedBiome resolve(ServerLevel level, ResourceLocation biomeId) throws BuildEditException {
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        Biome biome = registry.get(biomeId);
        if (biome == null) {
            throw new BuildEditException("Unknown biome '" + biomeId + "'.");
        }
        return new ResolvedBiome(biomeId, inspect(biome));
    }

    public List<String> biomeIds(ServerLevel level) {
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        return registry.keySet().stream().map(ResourceLocation::toString).sorted().toList();
    }

    private static VegetationProfile inspect(Biome biome) {
        Set<TreeConfiguration> trees = new LinkedHashSet<>();
        Set<BlockStateProvider> plants = new LinkedHashSet<>();
        List<HolderSet<PlacedFeature>> steps = biome.getGenerationSettings().features();
        int vegetationStep = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        if (vegetationStep >= steps.size()) {
            return new VegetationProfile(List.of(), List.of());
        }

        for (Holder<PlacedFeature> placed : steps.get(vegetationStep)) {
            inspectConfigured(placed.value().feature().value(), trees, plants, new LinkedHashSet<>());
        }
        return new VegetationProfile(List.copyOf(trees), List.copyOf(plants));
    }

    private static void inspectConfigured(ConfiguredFeature<?, ?> configured, Set<TreeConfiguration> trees,
                                          Set<BlockStateProvider> plants, Set<ConfiguredFeature<?, ?>> visited) {
        if (!visited.add(configured)) {
            return;
        }
        FeatureConfiguration configuration = configured.config();
        if (configuration instanceof TreeConfiguration tree) {
            trees.add(tree);
            return;
        }
        if (configuration instanceof SimpleBlockConfiguration simpleBlock) {
            plants.add(simpleBlock.toPlace());
            return;
        }
        if (configuration instanceof RandomPatchConfiguration patch) {
            inspectConfigured(patch.feature().value().feature().value(), trees, plants, visited);
            return;
        }
        if (configuration instanceof SimpleRandomFeatureConfiguration simpleRandom) {
            simpleRandom.getFeatures().forEach(feature -> inspectConfigured(feature, trees, plants, visited));
            return;
        }
        if (configuration instanceof RandomFeatureConfiguration random) {
            random.getFeatures().forEach(feature -> inspectConfigured(feature, trees, plants, visited));
        }
    }

    public record ResolvedBiome(ResourceLocation id, VegetationProfile vegetation) {
    }

    public record VegetationProfile(List<TreeConfiguration> trees, List<BlockStateProvider> plants) {
    }
}
