package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Coordinates registry lookup, in-memory planning, and the existing BuildEdit preview transaction. */
public final class ForestService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final BiomeVegetationResolver biomes = new BiomeVegetationResolver();
    private final ForestPlanner planner = new ForestPlanner();
    private final Map<UUID, ForestPreviewRequest> lastRequestByPlayer = new HashMap<>();
    /** Last selection imported from WorldEdit, used to detect later //pos1 and //pos2 updates. */
    private final Map<UUID, ForestSelection> importedWorldEditSelections = new HashMap<>();

    public ForestService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public ForestPlan preview(ServerPlayer player, ResourceLocation biomeId, long seed) throws BuildEditException {
        ForestSelection selection = selectionFor(player);
        BiomeVegetationResolver.ResolvedBiome biome = biomes.resolve(player.serverLevel(), biomeId);
        ForestSettings settings = ForestSettings.automatic(biomeId, seed, biome.vegetation());
        ForestPlan plan = planner.plan(player.serverLevel(), selection, settings, biome);
        resetClientForestPreview(player);
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.origin());
        lastRequestByPlayer.put(player.getUUID(), new ForestPreviewRequest(selection, settings, preview.id()));
        return plan;
    }

    public ForestPlan regenerate(ServerPlayer player, long newSeed) throws BuildEditException {
        ForestPreviewRequest request = lastRequestByPlayer.get(player.getUUID());
        if (request == null || previews.get(player).map(SchematicPreview::id).filter(request.previewId()::equals).isEmpty()) {
            throw new BuildEditException("Create a forest preview first before regenerating it.");
        }
        ForestSettings settings = request.settings().withSeed(newSeed);
        BiomeVegetationResolver.ResolvedBiome biome = biomes.resolve(player.serverLevel(), settings.biomeId());
        ForestPlan plan = planner.plan(player.serverLevel(), request.selection(), settings, biome);
        resetClientForestPreview(player);
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.origin());
        lastRequestByPlayer.put(player.getUUID(), new ForestPreviewRequest(request.selection(), settings, preview.id()));
        return plan;
    }

    public void setPos1(ServerPlayer player, net.minecraft.core.BlockPos position) {
        selections.setPos1(player, position);
    }

    public void setPos2(ServerPlayer player, net.minecraft.core.BlockPos position) {
        selections.setPos2(player, position);
    }

    public Optional<ForestSelection> selection(ServerPlayer player) {
        return selections.selection(player);
    }

    public Optional<ForestSelectionManager.Endpoints> endpoints(ServerPlayer player) {
        return selections.endpoints(player);
    }

    public Optional<BlockPos> pos1(ServerPlayer player) {
        return selections.pos1(player);
    }

    public Optional<BlockPos> pos2(ServerPlayer player) {
        return selections.pos2(player);
    }

    public List<String> biomeIds(ServerPlayer player) {
        return biomes.biomeIds(player.serverLevel());
    }

    /** Returns the actual server-side biome at the player's current block position. */
    public ResourceLocation biomeAtPlayer(ServerPlayer player) throws BuildEditException {
        Holder<Biome> holder = player.serverLevel().getBiome(player.blockPosition());
        Optional<ResourceLocation> holderKey = holder.unwrapKey().map(key -> key.location());
        if (holderKey.isPresent()) {
            return holderKey.get();
        }
        Registry<Biome> registry = player.serverLevel().registryAccess().registryOrThrow(Registries.BIOME);
        ResourceLocation registryKey = registry.getKey(holder.value());
        if (registryKey == null) {
            throw new BuildEditException("Could not identify the current server biome at your position.");
        }
        return registryKey;
    }

    /**
     * Forest plans are generated repeatedly at potentially different terrain heights. Clear the
     * prior client transaction before streaming a replacement so its cached sections cannot be
     * drawn at the old anchor while the new plan is arriving.
     */
    private static void resetClientForestPreview(ServerPlayer player) {
        BuildEditNetworking.clearPreview(player);
    }

    private ForestSelection selectionFor(ServerPlayer player) throws BuildEditException {
        Optional<ForestSelection> buildEditSelection = selections.selection(player);
        ForestSelection worldEditSelection = importWorldEditSelection(player);
        ForestSelection lastImported = importedWorldEditSelections.get(player.getUUID());

        if (buildEditSelection.isEmpty()) {
            if (worldEditSelection == null) {
                throw new BuildEditException("Select an area with the BuildEdit Selection Axe first.");
            }
            updateImportedWorldEditSelection(player, worldEditSelection, true);
            return worldEditSelection;
        }

        // A previously imported WorldEdit selection must not become permanently stale. If the
        // player has since used //pos1 and //pos2, use the new WorldEdit area for this plan.
        if (lastImported != null
                && buildEditSelection.get().equals(lastImported)
                && worldEditSelection != null
                && !worldEditSelection.equals(lastImported)) {
            updateImportedWorldEditSelection(player, worldEditSelection, false);
            return worldEditSelection;
        }

        return buildEditSelection.get();
    }

    private void updateImportedWorldEditSelection(ServerPlayer player, ForestSelection selection, boolean announceImport) {
        selections.setPos1(player, selection.min());
        selections.setPos2(player, selection.max());
        importedWorldEditSelections.put(player.getUUID(), selection);
        if (announceImport) {
            player.displayClientMessage(Component.literal("BuildEdit: Imported your WorldEdit selection for this forest preview.")
                    .withStyle(ChatFormatting.AQUA), false);
        }
    }

    private static ForestSelection importWorldEditSelection(ServerPlayer player) {
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(NeoForgeAdapter.adaptPlayer(player));
            Region region = session.getSelection(NeoForgeAdapter.adapt(player.serverLevel()));
            BlockVector3 minimum = region.getMinimumPoint();
            BlockVector3 maximum = region.getMaximumPoint();
            return new ForestSelection(
                    new BlockPos(minimum.getX(), minimum.getY(), minimum.getZ()),
                    new BlockPos(maximum.getX(), maximum.getY(), maximum.getZ()));
        } catch (IncompleteRegionException ignored) {
            return null;
        }
    }

    private record ForestPreviewRequest(ForestSelection selection, ForestSettings settings, UUID previewId) {
    }
}
