package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.BuildEditException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Stores the two BuildEdit selection points without relying on any other mod's selection state. */
public final class ForestSelectionManager {
    private final Map<UUID, SelectionPoints> pointsByPlayer = new HashMap<>();

    public void setPos1(ServerPlayer player, BlockPos position) {
        pointsByPlayer.compute(player.getUUID(), (ignored, current) ->
                new SelectionPoints(position.immutable(), current == null ? null : current.pos2()));
    }

    public void setPos2(ServerPlayer player, BlockPos position) {
        pointsByPlayer.compute(player.getUUID(), (ignored, current) ->
                new SelectionPoints(current == null ? null : current.pos1(), position.immutable()));
    }

    public ForestSelection require(ServerPlayer player) throws BuildEditException {
        SelectionPoints points = pointsByPlayer.get(player.getUUID());
        if (points == null || points.pos1() == null && points.pos2() == null) {
            throw new BuildEditException("Select an area with the BuildEdit Selection Axe first.");
        }
        if (points.pos1() == null) {
            throw new BuildEditException("Set Pos1 with the BuildEdit Selection Axe first.");
        }
        if (points.pos2() == null) {
            throw new BuildEditException("Set Pos2 with the BuildEdit Selection Axe first.");
        }
        return new ForestSelection(points.pos1(), points.pos2());
    }

    public Optional<ForestSelection> selection(ServerPlayer player) {
        SelectionPoints points = pointsByPlayer.get(player.getUUID());
        if (points == null || points.pos1() == null || points.pos2() == null) {
            return Optional.empty();
        }
        return Optional.of(new ForestSelection(points.pos1(), points.pos2()));
    }

    public Optional<BlockPos> pos1(ServerPlayer player) {
        SelectionPoints points = pointsByPlayer.get(player.getUUID());
        return points == null ? Optional.empty() : Optional.ofNullable(points.pos1());
    }

    public Optional<BlockPos> pos2(ServerPlayer player) {
        SelectionPoints points = pointsByPlayer.get(player.getUUID());
        return points == null ? Optional.empty() : Optional.ofNullable(points.pos2());
    }

    /**
     * Returns the two axe clicks in their original order. Forest uses the normalized area above,
     * while line-based generators such as Road need an actual start and end point.
     */
    public Optional<Endpoints> endpoints(ServerPlayer player) {
        SelectionPoints points = pointsByPlayer.get(player.getUUID());
        if (points == null || points.pos1() == null || points.pos2() == null) {
            return Optional.empty();
        }
        return Optional.of(new Endpoints(points.pos1(), points.pos2()));
    }

    private record SelectionPoints(BlockPos pos1, BlockPos pos2) {
    }

    public record Endpoints(BlockPos pos1, BlockPos pos2) {
    }
}
