package com.smartstreamlabs.buildedit.preview;

/** Identifies the source operation while all previews share the same placement controls. */
public enum PreviewOperationType {
    SCHEMATIC(false),
    RIVER(false);

    private final boolean fixedWorldCoordinates;

    PreviewOperationType(boolean fixedWorldCoordinates) {
        this.fixedWorldCoordinates = fixedWorldCoordinates;
    }

    public boolean fixedWorldCoordinates() {
        return fixedWorldCoordinates;
    }
}
