package com.smartstreamlabs.buildedit.cityroad;

/** Readable starting points for the CityRoad designer. */
public enum CityRoadPreset {
    RESIDENTIAL("Residential"), MAIN_ROAD("City Main Road"), BOULEVARD("Boulevard"),
    DOWNTOWN("Downtown"), INDUSTRIAL("Industrial"), DUTCH_URBAN("Dutch Urban"), CUSTOM("Custom");

    private final String label;
    CityRoadPreset(String label) { this.label = label; }
    public String label() { return label; }
}
