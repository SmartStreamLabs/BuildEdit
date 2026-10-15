package com.smartstreamlabs.buildedit.terrain;

import java.util.Locale;

public enum TerrainType {
    MOUNTAIN("mountain", "alpine", new String[]{"rocky", "alpine", "snowy", "volcano"}),
    CAVE("cave", "normal", new String[]{"normal", "giant", "lush", "deep"}),
    CLIFF("cliff", "normal", new String[]{"normal", "rocky", "snowy"}),
    CRATER("crater", "normal", new String[]{"normal", "water", "lava"}),
    VOLCANO("volcano", "volcano", new String[]{"volcano", "active", "dormant"}),
    ISLAND("island", "normal", new String[]{"normal", "lush", "snowy"}),
    CANYON("canyon", "normal", new String[]{"normal", "dry", "river"}),
    RIVER("river", "normal", new String[]{"normal", "wide", "lush"});

    private final String commandName;
    private final String defaultVariant;
    private final String[] variants;

    TerrainType(String commandName, String defaultVariant, String[] variants) {
        this.commandName = commandName;
        this.defaultVariant = defaultVariant;
        this.variants = variants;
    }

    public String commandName() {
        return commandName;
    }

    public String defaultVariant() {
        return defaultVariant;
    }

    public String[] variants() {
        return variants;
    }

    public String normalizeVariant(String variant) {
        String normalized = variant == null || variant.isBlank()
                ? defaultVariant
                : variant.trim().toLowerCase(Locale.ROOT);
        for (String allowed : variants) {
            if (allowed.equals(normalized)) {
                return normalized;
            }
        }
        throw new IllegalArgumentException("Unknown " + commandName + " preset '" + variant + "'.");
    }
}

