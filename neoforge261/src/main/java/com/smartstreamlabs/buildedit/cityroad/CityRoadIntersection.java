package com.smartstreamlabs.buildedit.cityroad;

public enum CityRoadIntersection {
    NONE("Road Segment"), ROUNDABOUT("Roundabout");
    private final String label;
    CityRoadIntersection(String label) { this.label = label; }
    public String label() { return label; }
}
