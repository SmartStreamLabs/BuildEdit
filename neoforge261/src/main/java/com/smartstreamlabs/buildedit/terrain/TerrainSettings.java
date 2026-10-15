package com.smartstreamlabs.buildedit.terrain;

public record TerrainSettings(
        int width,
        int height,
        int depth,
        long seed,
        String variant,
        double roughness,
        double caveDensity,
        double treeDensity,
        int snowHeight
) {
}

