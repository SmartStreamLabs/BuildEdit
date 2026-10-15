package com.smartstreamlabs.buildedit.worldedit;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.permission.ActorSelectorLimits;
import com.sk89q.worldedit.forge.ForgeAdapter;
import com.sk89q.worldedit.regions.RegionSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Keeps BuildEdit's axe selection and the authenticated player's WorldEdit selection identical. */
public final class WorldEditSelectionBridge {
    private WorldEditSelectionBridge() {
    }

    public static void select(ServerPlayer player, BlockPos position, boolean first) {
        var worldEditPlayer = ForgeAdapter.adaptPlayer(player);
        var worldEditWorld = ForgeAdapter.adapt(player.serverLevel());
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(worldEditPlayer);
        RegionSelector selector = session.getRegionSelector(worldEditWorld);
        if (first) {
            selector.selectPrimary(ForgeAdapter.adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        } else {
            selector.selectSecondary(ForgeAdapter.adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        }
    }
}
