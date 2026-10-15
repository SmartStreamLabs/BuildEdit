package com.smartstreamlabs.buildedit.fabric.client;

import com.smartstreamlabs.buildedit.client.render.PreviewRenderer;

/** Compatibility facade retained for the existing Fabric preview debug HUD. */
public final class FabricPreviewRenderer {
    private FabricPreviewRenderer() {
    }

    public static DebugInfo debugInfo() {
        PreviewRenderer.DebugInfo info = PreviewRenderer.debugInfo();
        return new DebugInfo(info.cameraInsideBounds(), info.fullAabbVisible(),
                info.visibleSections(), info.totalSections());
    }

    public record DebugInfo(boolean cameraInsideBounds, boolean fullAabbVisible,
                            int visibleSections, int totalSections) {
    }
}
