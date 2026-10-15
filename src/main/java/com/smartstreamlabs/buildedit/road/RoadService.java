package com.smartstreamlabs.buildedit.road;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Coordinates axe endpoints, the road planner, and the existing BuildEdit preview transaction. */
public final class RoadService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final RoadPlanner planner = new RoadPlanner();

    public RoadService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public RoadPlan preview(ServerPlayer player, RoadSettings settings) throws BuildEditException {
        ForestSelectionManager.Endpoints endpoints = endpointsFor(player);
        RoadPlan plan = planner.plan(player.serverLevel(), endpoints, settings);
        // Road operations can replace a completed preview with a differently sized route. Explicitly
        // clear the old client transaction before streaming its new cached sections.
        BuildEditNetworking.clearPreview(player);
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.origin(), plan.containsAirChanges());
        return new RoadPlan(preview.schematic(), plan.origin(), endpoints, settings, plan.pathSamples(),
                plan.roadBlocks(), plan.sidewalkBlocks(), plan.supportBlocks(), plan.clearedBlocks(), plan.lampBlocks());
    }

    public void validateRoadBlock(ResourceLocation blockId) throws BuildEditException {
        RoadSettings.validatePlaceableBlock(blockId, "road");
    }

    private ForestSelectionManager.Endpoints endpointsFor(ServerPlayer player) throws BuildEditException {
        if (selections.endpoints(player).isPresent()) {
            return selections.endpoints(player).get();
        }
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(NeoForgeAdapter.adaptPlayer(player));
            com.sk89q.worldedit.world.World world = NeoForgeAdapter.adapt(player.serverLevel());
            RegionSelector selector = session.getRegionSelector(world);
            Region region = selector.getRegion();
            BlockVector3 first = selector.getPrimaryPosition();
            BlockVector3 minimum = region.getMinimumPoint();
            BlockVector3 maximum = region.getMaximumPoint();
            // A WorldEdit cuboid exposes min/max through Region, but retains the actual first
            // click through RegionSelector. Reconstruct the second click axis by axis so a
            // diagonal Road follows Pos1 -> Pos2 instead of accidentally choosing the other
            // diagonal of the cuboid.
            BlockVector3 second = BlockVector3.at(
                    first.getX() == minimum.getX() ? maximum.getX() : minimum.getX(),
                    first.getY() == minimum.getY() ? maximum.getY() : minimum.getY(),
                    first.getZ() == minimum.getZ() ? maximum.getZ() : minimum.getZ());
            ForestSelectionManager.Endpoints endpoints = new ForestSelectionManager.Endpoints(
                    new BlockPos(first.getX(), first.getY(), first.getZ()),
                    new BlockPos(second.getX(), second.getY(), second.getZ()));
            player.displayClientMessage(Component.literal("BuildEdit: Using your WorldEdit Pos1/Pos2 as road endpoints.")
                    .withStyle(ChatFormatting.AQUA), false);
            return endpoints;
        } catch (IncompleteRegionException exception) {
            throw new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe first.", exception);
        }
    }
}
