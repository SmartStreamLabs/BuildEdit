package com.smartstreamlabs.buildedit.biome;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Runtime-derived description of a biome's visible, surface-safe character. The biome tags and
 * climate choose the terrain domain; the registered vegetation graph determines what may grow.
 */
final class BiomeTransformationProfile {
    private static final TagKey<Biome> BADLANDS = tag("is_badlands");
    private static final TagKey<Biome> FOREST = tag("is_forest");
    private static final TagKey<Biome> TAIGA = tag("is_taiga");
    private static final TagKey<Biome> JUNGLE = tag("is_jungle");
    private static final TagKey<Biome> SAVANNA = tag("is_savanna");
    private static final TagKey<Biome> MOUNTAIN = tag("is_mountain");
    private static final TagKey<Biome> OCEAN = tag("is_ocean");
    private static final TagKey<Biome> RIVER = tag("is_river");
    private static final TagKey<Biome> BEACH = tag("is_beach");
    private static final TagKey<Biome> NETHER = tag("is_nether");
    private static final TagKey<Biome> END = tag("is_end");

    enum Domain {
        ARID, BADLANDS, ALPINE, SNOWY, WETLAND, AQUATIC, FOREST, SPARSE, NETHER, END, GENERIC
    }

    private final Domain domain;
    private final int maxRelief;
    private final int surfaceDepth;
    private final double treeDensity;
    private final double plantDensity;
    private final boolean clearsVegetation;
    private final boolean snow;

    private BiomeTransformationProfile(Domain domain, int maxRelief, int surfaceDepth, double treeDensity,
                                       double plantDensity, boolean clearsVegetation, boolean snow) {
        this.domain = domain;
        this.maxRelief = maxRelief;
        this.surfaceDepth = surfaceDepth;
        this.treeDensity = treeDensity;
        this.plantDensity = plantDensity;
        this.clearsVegetation = clearsVegetation;
        this.snow = snow;
    }

    static BiomeTransformationProfile from(Holder<Biome> target, int treeFeatures, int plantFeatures) {
        Biome biome = target.value();
        Domain domain = classify(target);
        boolean snowy = biome.coldEnoughToSnow(BlockPos.ZERO, 63);
        double trees = treeFeatures == 0 ? 0.0D : Math.min(0.014D, 0.0015D + treeFeatures * 0.00175D);
        double plants = plantFeatures == 0 ? 0.0D : Math.min(0.15D, 0.008D + plantFeatures * 0.012D);
        return switch (domain) {
            case ARID -> new BiomeTransformationProfile(domain, 6, 5, 0.0D,
                    plantFeatures == 0 ? 0.0D : Math.min(0.006D, plants * 0.08D), true, false);
            case BADLANDS -> new BiomeTransformationProfile(domain, 11, 6, 0.0D,
                    plantFeatures == 0 ? 0.0D : Math.min(0.008D, plants * 0.08D), true, false);
            case ALPINE -> new BiomeTransformationProfile(domain, 13, 4, trees * 0.35D,
                    plants * 0.22D, true, snowy);
            case SNOWY -> new BiomeTransformationProfile(domain, 8, 4, trees * 0.45D,
                    plants * 0.2D, true, true);
            case WETLAND -> new BiomeTransformationProfile(domain, 4, 4, trees * 0.65D,
                    plants * 0.45D, true, false);
            case AQUATIC -> new BiomeTransformationProfile(domain, 5, 4, 0.0D, 0.0D, true, false);
            case FOREST -> new BiomeTransformationProfile(domain, 4, 4, trees, plants, true, false);
            case SPARSE -> new BiomeTransformationProfile(domain, 3, 3, trees * 0.25D, plants * 0.3D, true, snowy);
            case NETHER, END -> new BiomeTransformationProfile(domain, 2, 2, 0.0D, 0.0D, false, false);
            case GENERIC -> new BiomeTransformationProfile(domain, 3, 3, trees * 0.5D, plants * 0.35D, true, snowy);
        };
    }

    Domain domain() {
        return domain;
    }

    int surfaceDepth() {
        return surfaceDepth;
    }

    double treeDensity() {
        return treeDensity;
    }

    double plantDensity() {
        return plantDensity;
    }

    boolean clearsVegetation() {
        return clearsVegetation;
    }

    boolean supportsSnow() {
        return snow;
    }

    int targetHeight(BiomeTerrainNoise noise, int x, int z, double edgeFalloff) {
        double relief = switch (domain) {
            case ARID -> noise.fractal(x, z, 0.022D, 3) * 0.8D + noise.fractal(x, z, 0.062D, 2) * 0.2D;
            case BADLANDS -> noise.ridged(x, z, 0.032D, 4) * 0.72D + noise.fractal(x, z, 0.09D, 2) * 0.28D;
            case ALPINE -> noise.ridged(x, z, 0.026D, 4) * 0.75D + noise.fractal(x, z, 0.075D, 3) * 0.25D;
            case SNOWY -> noise.ridged(x, z, 0.031D, 3) * 0.6D + noise.fractal(x, z, 0.065D, 2) * 0.4D;
            case WETLAND -> noise.fractal(x, z, 0.035D, 2) * 0.45D - 0.18D;
            case AQUATIC -> -Math.abs(noise.fractal(x, z, 0.028D, 3)) * 0.85D;
            case FOREST -> noise.fractal(x, z, 0.04D, 3) * 0.65D;
            case SPARSE, GENERIC -> noise.fractal(x, z, 0.05D, 2) * 0.45D;
            case NETHER, END -> 0.0D;
        };
        return (int) Math.round(relief * maxRelief * edgeFalloff);
    }

    BlockState surface(int depth, BlockState existing) {
        return switch (domain) {
            case ARID -> depth == 0 ? Blocks.SAND.defaultBlockState()
                    : depth < 4 ? Blocks.SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
            case BADLANDS -> badlands(depth);
            case ALPINE -> depth == 0 ? Blocks.STONE.defaultBlockState()
                    : depth < 3 ? Blocks.STONE.defaultBlockState() : Blocks.DEEPSLATE.defaultBlockState();
            case SNOWY -> depth == 0 ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : depth < 2 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            case WETLAND -> depth == 0 ? Blocks.GRASS_BLOCK.defaultBlockState()
                    : depth < 3 ? Blocks.MUD.defaultBlockState() : Blocks.DIRT.defaultBlockState();
            case AQUATIC -> depth == 0 ? Blocks.SAND.defaultBlockState()
                    : depth < 3 ? Blocks.SAND.defaultBlockState() : Blocks.CLAY.defaultBlockState();
            case FOREST -> depth == 0 ? Blocks.GRASS_BLOCK.defaultBlockState()
                    : depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.PODZOL.defaultBlockState();
            case SPARSE -> depth == 0 ? Blocks.GRASS_BLOCK.defaultBlockState()
                    : depth < 2 ? Blocks.DIRT.defaultBlockState() : existing;
            case NETHER, END, GENERIC -> depth == 0 ? existing : existing;
        };
    }

    BlockState snowState(BiomeTerrainNoise noise, int x, int y, int z, double slope) {
        if (!snow || slope > 0.8D || noise.random(x, y, z) < 0.18D) {
            return null;
        }
        return noise.random(x, y + 31, z) > 0.72D ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.SNOW.defaultBlockState();
    }

    private static Domain classify(Holder<Biome> target) {
        Biome biome = target.value();
        if (target.is(NETHER)) return Domain.NETHER;
        if (target.is(END)) return Domain.END;
        if (target.is(OCEAN) || target.is(RIVER) || target.is(BEACH)) return Domain.AQUATIC;
        if (target.is(BADLANDS)) return Domain.BADLANDS;
        if (!biome.hasPrecipitation() && biome.getBaseTemperature() >= 0.15F) return Domain.ARID;
        if (target.is(MOUNTAIN)) return biome.coldEnoughToSnow(BlockPos.ZERO, 63) ? Domain.ALPINE : Domain.SPARSE;
        if (biome.coldEnoughToSnow(BlockPos.ZERO, 63)) return Domain.SNOWY;
        if (target.is(FOREST) || target.is(TAIGA) || target.is(JUNGLE) || target.is(SAVANNA)) return Domain.FOREST;
        String path = target.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        if (path.contains("swamp") || path.contains("marsh") || path.contains("mangrove")) return Domain.WETLAND;
        return Domain.GENERIC;
    }

    private static BlockState badlands(int depth) {
        return switch (Math.floorMod(depth, 5)) {
            case 0 -> Blocks.RED_SAND.defaultBlockState();
            case 1 -> Blocks.TERRACOTTA.defaultBlockState();
            case 2 -> Blocks.DYED_TERRACOTTA.orange().defaultBlockState();
            case 3 -> Blocks.DYED_TERRACOTTA.yellow().defaultBlockState();
            default -> Blocks.DYED_TERRACOTTA.red().defaultBlockState();
        };
    }

    private static TagKey<Biome> tag(String path) {
        return TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", path));
    }
}
