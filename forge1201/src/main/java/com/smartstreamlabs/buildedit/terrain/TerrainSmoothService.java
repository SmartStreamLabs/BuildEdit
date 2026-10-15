package com.smartstreamlabs.buildedit.terrain;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import net.minecraft.server.level.ServerPlayer;

/** Connects axe selection, terrain planning, and the normal BuildEdit preview transaction. */
public final class TerrainSmoothService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final TerrainSmoothPlanner planner = new TerrainSmoothPlanner();

    public TerrainSmoothService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public TerrainSmoothPlan preview(ServerPlayer player) throws BuildEditException {
        ForestSelection selection = selections.require(player);
        TerrainSmoothPlan plan = planner.plan(player.serverLevel(), selection);
        // Terrain lowering produces intentional air changes, so this preview opts into the existing
        // placement-air path without changing the global or schematic-specific Carve setting.
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.anchor(), true);
        if (preview.schematic().blocks().isEmpty() && preview.schematic().carveAirCells().length == 0) {
            throw new BuildEditException("Terrain smoothing produced no changes.");
        }
        return plan;
    }
}
