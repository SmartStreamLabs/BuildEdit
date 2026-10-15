package com.smartstreamlabs.buildedit.cityroad;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.server.level.ServerPlayer;

/** Owns CityRoad planning while deliberately reusing the normal preview transaction. */
public final class CityRoadService {
    private final ForestSelectionManager selections; private final BuildPreviewManager previews; private final CityRoadPlanner planner = new CityRoadPlanner();
    public CityRoadService(ForestSelectionManager selections, BuildPreviewManager previews) { this.selections=selections; this.previews=previews; }
    public CityRoadPlan preview(ServerPlayer player, CityRoadSettings settings) throws BuildEditException {
        ForestSelectionManager.Endpoints endpoints = selections.endpoints(player).orElseThrow(() -> new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe first."));
        CityRoadPlan plan = planner.plan(player.serverLevel(), endpoints, settings);
        BuildEditNetworking.clearPreview(player); previews.create(player, plan.schematic(), plan.origin(), false); return plan;
    }
}
