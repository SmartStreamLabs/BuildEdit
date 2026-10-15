package com.smartstreamlabs.buildedit.preview;

import java.util.Locale;

public enum PreviewMode {
    SIMPLE,
    FULL,
    SHELL,
    SAMPLE,
    OUTLINE_ONLY;

    public static PreviewMode parse(String value) {
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!normalized.equals("SIMPLE")) {
            throw new IllegalArgumentException("Only SIMPLE preview mode is available.");
        }
        return SIMPLE;
    }

    public String serializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}

