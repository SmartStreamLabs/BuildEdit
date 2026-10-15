package com.smartstreamlabs.buildedit.worldedit;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.permission.ActorSelectorLimits;
import com.sk89q.worldedit.fabric.FabricAdapter;
import com.sk89q.worldedit.regions.RegionSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Keeps BuildEdit's axe selection and the authenticated player's WorldEdit selection identical. */
public final class WorldEditSelectionBridge {
    private WorldEditSelectionBridge() {
    }

    public static void select(ServerPlayer player, BlockPos position, boolean first) {
        var worldEditPlayer = FabricAdapter.adaptPlayer(player);
        var worldEditWorld = FabricAdapter.adapt(player.serverLevel());
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(worldEditPlayer);
        RegionSelector selector = session.getRegionSelector(worldEditWorld);
        if (first) {
            selector.selectPrimary(FabricAdapter.adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        } else {
            selector.selectSecondary(FabricAdapter.adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        }
    }
}

