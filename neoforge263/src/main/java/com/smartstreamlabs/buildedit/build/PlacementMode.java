package com.smartstreamlabs.buildedit.build;

import java.util.Locale;

/** The execution policy selected by a BuildEdit player. */
public enum PlacementMode {
    INSTANT,
    PERFORMANCE,
    FLOOR_BY_FLOOR;

    public static PlacementMode parse(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "instant" -> INSTANT;
            case "performance" -> PERFORMANCE;
            case "floor_by_floor", "floor-by-floor", "floorbyfloor" -> FLOOR_BY_FLOOR;
            default -> throw new IllegalArgumentException(
                    "Placement mode must be instant, performance, or floor_by_floor.");
        };
    }

    public String displayName() {
        return this == FLOOR_BY_FLOOR ? "Floor by Floor" : name();
    }
}
