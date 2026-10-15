package com.smartstreamlabs.buildedit.preview;

/** Lightweight operation metadata for the HUD and input policy; it is not render data. */
public record PreviewOperationInfo(PreviewOperationType type, int routeLength, int averageWidth, int maxDepth) {
    public static final PreviewOperationInfo SCHEMATIC = new PreviewOperationInfo(PreviewOperationType.SCHEMATIC, 0, 0, 0);

    public static PreviewOperationInfo river(int routeLength, int averageWidth, int maxDepth) {
        return new PreviewOperationInfo(PreviewOperationType.RIVER, routeLength, averageWidth, maxDepth);
    }
}
