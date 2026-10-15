package com.smartstreamlabs.buildedit.structure.tomb;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.server.level.ServerPlayer;

/** Server-authoritative bridge from a player's existing axe selection to the normal preview session. */
public final class TombService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final AncientCryptGenerator generator = new AncientCryptGenerator();

    public TombService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public AncientCryptGenerator.Result previewAncientCrypt(ServerPlayer player, long seed) throws BuildEditException {
        ForestSelection selection = selections.require(player);
        if (selection.min().getY() < player.serverLevel().getMinBuildHeight()
                || selection.max().getY() >= player.serverLevel().getMaxBuildHeight()) {
            throw new BuildEditException("Selection must be inside the world's build height.");
        }
        AncientCryptGenerator.Result result = generator.generate(selection, seed);
        previews.create(player, result.data(), result.origin(), true);
        return result;
    }
}
