package com.smartstreamlabs.buildedit.road;

/** Defines how a road's path samples receive their Y height. */
public enum RoadTerrainMode {
    FOLLOW_TERRAIN("Follow Terrain"),
    SMOOTH("Smooth Terrain"),
    STRAIGHT_SLOPE("Straight Slope"),
    FLAT("Flat");

    private final String displayName;

    RoadTerrainMode(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public RoadTerrainMode next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
