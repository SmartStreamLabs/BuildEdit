package com.smartstreamlabs.buildedit.biome;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Server-authoritative bridge between a biome plan, the existing preview and the scheduler. */
public final class BiomeService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final BiomeTransformationPlanner planner = new BiomeTransformationPlanner();
    private final BiomeVegetationCatalog catalog = new BiomeVegetationCatalog();
    private final Map<UUID, PreviewRequest> previewsByPlayer = new HashMap<>();

    public BiomeService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public BiomeTransformationPlan preview(ServerPlayer player, ResourceLocation targetBiome, long seed)
            throws BuildEditException {
        ForestSelection selection = selections.require(player);
        if (selection.surfaceArea() < 4) {
            throw new BuildEditException("Select at least a 2 x 2 terrain area with the BuildEdit Selection Axe first.");
        }
        BiomeTransformationPlan plan = planner.plan(player.serverLevel(), selection, targetBiome, seed);
        BuildEditNetworking.clearPreview(player);
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.origin(),
                plan.schematic().carveAirCells().length > 0);
        previewsByPlayer.put(player.getUUID(), new PreviewRequest(preview.id(), targetBiome, seed));
        return plan;
    }

    /** Returns immutable metadata for this exact preview. Movement/rotation are read from the final preview at Confirm. */
    public Optional<BiomePlacement> placementFor(ServerPlayer player, SchematicPreview preview) {
        PreviewRequest request = previewsByPlayer.get(player.getUUID());
        if (request == null || !request.previewId().equals(preview.id())) {
            return Optional.empty();
        }
        return Optional.of(new BiomePlacement(player.level().dimension(), request.targetBiome(), preview.anchor(),
                preview.transformedSize(), request.seed()));
    }

    public void consume(ServerPlayer player, SchematicPreview preview) {
        PreviewRequest request = previewsByPlayer.get(player.getUUID());
        if (request != null && request.previewId().equals(preview.id())) {
            previewsByPlayer.remove(player.getUUID());
        }
    }

    public List<String> biomeIds(ServerPlayer player) {
        return catalog.biomeIds(player);
    }

    private record PreviewRequest(UUID previewId, ResourceLocation targetBiome, long seed) {
    }
}
