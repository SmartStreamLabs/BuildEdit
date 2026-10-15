package com.smartstreamlabs.buildedit.river;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.preview.PreviewOperationInfo;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.forge.ForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Connects the two existing BuildEdit axe endpoints to one normal preview transaction. */
public final class RiverService {
    private static final int MIN_HEIGHT_OFFSET = -32;
    private static final int MAX_HEIGHT_OFFSET = 8;
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final RiverPlanner planner = new RiverPlanner();
    private final Map<UUID, Session> sessions = new HashMap<>();

    public RiverService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public RiverPlan preview(ServerPlayer player) throws BuildEditException {
        ForestSelectionManager.Endpoints endpoints = endpointsFor(player);
        Session session = new Session(RiverDefinition.of(endpoints.pos1(), endpoints.pos2()));
        sessions.put(player.getUUID(), session);
        PlannedPreview planned = regenerate(player, session, false);
        session.appliedRevision = session.revision;
        return planned.plan();
    }

    public boolean isActive(ServerPlayer player) {
        return sessions.containsKey(player.getUUID());
    }

    public SchematicPreview moveBy(ServerPlayer player, int x, int y, int z) throws BuildEditException {
        Session session = require(player);
        RiverDefinition next = session.definition.move(x, y, z);
        if (next.heightOffset() < MIN_HEIGHT_OFFSET || next.heightOffset() > MAX_HEIGHT_OFFSET) {
            throw new BuildEditException("River height must stay between " + MIN_HEIGHT_OFFSET + " and " + MAX_HEIGHT_OFFSET + " blocks.");
        }
        session.definition = next;
        return queue(player, session);
    }

    public SchematicPreview moveTo(ServerPlayer player, BlockPos anchor) throws BuildEditException {
        Session session = require(player);
        if (session.plan == null) throw new BuildEditException("River terrain is still regenerating.");
        BlockPos current = session.plan.anchor();
        return moveBy(player, anchor.getX() - current.getX(), anchor.getY() - current.getY(), anchor.getZ() - current.getZ());
    }

    public SchematicPreview rotate(ServerPlayer player) throws BuildEditException {
        return rotate(player, 90);
    }

    public SchematicPreview rotate(ServerPlayer player, int degrees) throws BuildEditException {
        if (degrees != 90 && degrees != 180 && degrees != 270) {
            throw new BuildEditException("Rotation must be 90, 180, or 270 degrees.");
        }
        Session session = require(player);
        RiverDefinition definition = session.definition;
        for (int turn = 0; turn < degrees / 90; turn++) definition = definition.rotate90();
        session.definition = definition;
        return queue(player, session);
    }

    public SchematicPreview mirror(ServerPlayer player, String axis) throws BuildEditException {
        Session session = require(player);
        session.definition = session.definition.mirror(axis);
        return queue(player, session);
    }

    public void requireReadyForConfirm(ServerPlayer player, SchematicPreview preview) throws BuildEditException {
        Session session = require(player);
        if (session.dirtyTicks > 0 || session.appliedRevision != session.revision || session.plan == null
                || session.previewId == null || !session.previewId.equals(preview.id())) {
            throw new BuildEditException("River terrain is still regenerating. Please wait a moment.");
        }
    }

    public void finish(ServerPlayer player) {
        sessions.remove(player.getUUID());
    }

    public void cancel(ServerPlayer player) {
        sessions.remove(player.getUUID());
    }

    /** Coalesce held movement keys into one destination-world terrain plan. */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Map.Entry<UUID, Session> entry : sessions.entrySet()) {
            Session session = entry.getValue();
            if (session.dirtyTicks <= 0) continue;
            if (--session.dirtyTicks > 0) continue;
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            try {
                PlannedPreview planned = regenerate(player, session, false);
                session.appliedRevision = session.revision;
                player.displayClientMessage(Component.literal("BuildEdit: River regenerated for the destination terrain.")
                        .withStyle(ChatFormatting.AQUA), true);
            } catch (BuildEditException exception) {
                session.appliedRevision = -1;
                player.displayClientMessage(Component.literal("BuildEdit: River regeneration failed: " + exception.getMessage())
                        .withStyle(ChatFormatting.RED), true);
            }
        }
    }

    private SchematicPreview queue(ServerPlayer player, Session session) throws BuildEditException {
        session.revision++;
        session.dirtyTicks = 3;
        player.displayClientMessage(Component.literal("BuildEdit: Regenerating river for destination terrain...")
                .withStyle(ChatFormatting.AQUA), true);
        return previews.get(player).orElseThrow(() -> new BuildEditException("You do not have an active river preview."));
    }

    private PlannedPreview regenerate(ServerPlayer player, Session session, boolean notify) throws BuildEditException {
        RiverDefinition.Endpoints endpoints = session.definition.endpoints();
        RiverPlan plan = planner.plan(player.serverLevel(), endpoints.first(), endpoints.second(), session.definition.heightOffset());
        SchematicPreview preview = previews.create(player, plan.schematic(), plan.anchor(), true,
                PreviewOperationInfo.river(plan.routeLength(), plan.averageWidth(), plan.maxDepth()));
        if (preview.placementBlockCount() == 0) {
            throw new BuildEditException("River planning produced no world changes.");
        }
        session.plan = plan;
        session.previewId = preview.id();
        return new PlannedPreview(plan, preview);
    }

    private Session require(ServerPlayer player) throws BuildEditException {
        Session session = sessions.get(player.getUUID());
        if (session == null) throw new BuildEditException("You do not have an active river preview.");
        return session;
    }

    /**
     * A river is directional, so retain WorldEdit's primary position instead of deriving its
     * direction from the region's normalized minimum and maximum points.
     */
    private ForestSelectionManager.Endpoints endpointsFor(ServerPlayer player) throws BuildEditException {
        if (selections.endpoints(player).isPresent()) {
            return selections.endpoints(player).get();
        }

        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(ForgeAdapter.adaptPlayer(player));
            com.sk89q.worldedit.world.World world = ForgeAdapter.adapt(player.serverLevel());
            RegionSelector selector = session.getRegionSelector(world);
            Region region = selector.getRegion();
            BlockVector3 first = selector.getPrimaryPosition();
            BlockVector3 minimum = region.getMinimumPoint();
            BlockVector3 maximum = region.getMaximumPoint();
            BlockVector3 second = BlockVector3.at(
                    first.getX() == minimum.getX() ? maximum.getX() : minimum.getX(),
                    first.getY() == minimum.getY() ? maximum.getY() : minimum.getY(),
                    first.getZ() == minimum.getZ() ? maximum.getZ() : minimum.getZ());

            player.displayClientMessage(Component.literal("BuildEdit: Using your WorldEdit Pos1/Pos2 as river endpoints.")
                    .withStyle(ChatFormatting.AQUA), false);
            return new ForestSelectionManager.Endpoints(
                    new BlockPos(first.getX(), first.getY(), first.getZ()),
                    new BlockPos(second.getX(), second.getY(), second.getZ()));
        } catch (IncompleteRegionException exception) {
            throw new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe or WorldEdit wand first.", exception);
        }
    }

    private static final class Session {
        private RiverDefinition definition;
        private RiverPlan plan;
        private UUID previewId;
        private long revision;
        private long appliedRevision;
        private int dirtyTicks;

        private Session(RiverDefinition definition) {
            this.definition = definition;
        }
    }

    private record PlannedPreview(RiverPlan plan, SchematicPreview preview) { }
}
