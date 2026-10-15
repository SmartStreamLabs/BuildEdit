package com.smartstreamlabs.buildedit.path;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import net.minecraft.server.level.ServerPlayer;

/** Connects the two axe endpoints to the normal BuildEdit preview transaction. */
public final class PathService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final PathPlanner planner = new PathPlanner();

    public PathService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public PathPlan preview(ServerPlayer player) throws BuildEditException {
        ForestSelectionManager.Endpoints endpoints = selections.endpoints(player)
                .orElseThrow(() -> new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe first."));
        PathPlan plan = planner.plan(player.serverLevel(), endpoints.pos1(), endpoints.pos2());
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.anchor(), true);
        if (preview.placementBlockCount() == 0) {
            throw new BuildEditException("Path planning produced no world changes.");
        }
        return plan;
    }
}
