package com.smartstreamlabs.buildedit.config;

/** Categories are metadata only; values remain in the existing Forge common config. */
public enum BuildEditConfigCategory {
    BUILD("buildedit.config.category.build"),
    PLACEMENT("buildedit.config.category.placement"),
    FEEDBACK("buildedit.config.category.feedback"),
    SAFETY("buildedit.config.category.safety"),
    PREVIEW("buildedit.config.category.preview"),
    TERRAIN("buildedit.config.category.terrain"),
    FOREST("buildedit.config.category.forest"),
    PERMISSIONS("buildedit.config.category.permissions");

    private final String translationKey;

    BuildEditConfigCategory(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }
}
