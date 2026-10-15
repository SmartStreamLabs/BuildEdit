package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.BuildEditException;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads only a biome's VEGETAL_DECORATION feature graph; ores and terrain features are never considered. */
public final class BiomeVegetationResolver {
    public ResolvedBiome resolve(ServerLevel level, Identifier biomeId) throws BuildEditException {
        Registry<Biome> registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
        Biome biome = registry.getValue(biomeId);
        if (biome == null) {
            throw new BuildEditException("Unknown biome '" + biomeId + "'.");
        }
        return new ResolvedBiome(biomeId, inspect(biome));
    }

    public List<String> biomeIds(ServerLevel level) {
        Registry<Biome> registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
        return registry.keySet().stream().map(Identifier::toString).sorted().toList();
    }

    private static VegetationProfile inspect(Biome biome) {
        Set<TreeFeature> trees = new LinkedHashSet<>();
        Set<BlockStateProvider> plants = new LinkedHashSet<>();
        List<HolderSet<PlacedFeature>> steps = biome.getGenerationSettings().features();
        int vegetationStep = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        if (vegetationStep >= steps.size()) {
            return new VegetationProfile(List.of(), List.of());
        }

        for (Holder<PlacedFeature> placed : steps.get(vegetationStep)) {
            inspectFeature(placed.value().feature().value(), trees, plants, new LinkedHashSet<>());
        }
        return new VegetationProfile(List.copyOf(trees), List.copyOf(plants));
    }

    private static void inspectFeature(Feature feature, Set<TreeFeature> trees,
                                       Set<BlockStateProvider> plants, Set<Feature> visited) {
        if (!visited.add(feature)) {
            return;
        }
        if (feature instanceof TreeFeature tree) {
            trees.add(tree);
            return;
        }
        if (feature instanceof SimpleBlockFeature simpleBlock) {
            plants.add(simpleBlock.toPlace().value());
            return;
        }
        feature.getSubFeatures()
                .forEach(child -> inspectFeature(child.value(), trees, plants, visited));
    }

    public record ResolvedBiome(Identifier id, VegetationProfile vegetation) {
    }

    public record VegetationProfile(List<TreeFeature> trees, List<BlockStateProvider> plants) {
    }
}
