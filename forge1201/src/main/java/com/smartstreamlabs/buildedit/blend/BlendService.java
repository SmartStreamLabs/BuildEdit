package com.smartstreamlabs.buildedit.blend;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.server.level.ServerPlayer;

/** Per-player switch for predictable schematic underside filling. */
public final class BlendService {
    private final BuildPreviewManager previews;

    public BlendService(BuildPreviewManager previews) {
        this.previews = previews;
    }

    public boolean isEnabled(ServerPlayer player) {
        return previews.isBlendEnabled(player);
    }

    public ToggleResult setEnabled(ServerPlayer player, boolean enabled) throws BuildEditException {
        BuildPreviewManager.BlendUpdate update = previews.setBlendEnabled(player, enabled);
        return new ToggleResult(enabled, update.previewUpdated(), update.fillBlocks());
    }

    public record ToggleResult(boolean enabled, boolean previewUpdated, int fillBlocks) {
    }
}
