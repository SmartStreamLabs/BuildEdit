package com.smartstreamlabs.buildedit.road;

/** The horizontal route shape connecting the two BuildEdit axe endpoints. */
public enum RoadPathMode {
    STRAIGHT("Straight"),
    NATURAL("Natural");

    private final String displayName;

    RoadPathMode(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public RoadPathMode next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
