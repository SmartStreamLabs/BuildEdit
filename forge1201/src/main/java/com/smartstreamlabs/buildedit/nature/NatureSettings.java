package com.smartstreamlabs.buildedit.nature;

/** High-level, player-facing Nature Takeover settings. Values are validated again on the server. */
public record NatureSettings(
        NaturePreset preset,
        int years,
        long seed,
        int vegetation,
        int moss,
        int vines,
        int trees,
        int damage,
        int rubble,
        boolean protectFunctionalBlocks,
        boolean interiorGrowth
) {
    public NatureSettings {
        preset = preset == null ? NaturePreset.RECLAIMING : preset;
        years = clamp(years, 5, 500);
        vegetation = clamp(vegetation, 0, 4);
        moss = clamp(moss, 0, 4);
        vines = clamp(vines, 0, 4);
        trees = clamp(trees, 0, 4);
        damage = clamp(damage, 0, 4);
        rubble = clamp(rubble, 0, 4);
    }

    public static NatureSettings defaults(long seed) {
        return new NatureSettings(NaturePreset.RECLAIMING, 50, seed,
                2, 2, 2, 1, 1, 1, true, false);
    }

    public NatureSettings withSeed(long value) {
        return new NatureSettings(preset, years, value, vegetation, moss, vines, trees, damage, rubble,
                protectFunctionalBlocks, interiorGrowth);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
