package com.smartstreamlabs.buildedit.worldedit;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.permission.ActorSelectorLimits;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.regions.RegionSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Keeps BuildEdit's axe selection and the authenticated player's WorldEdit selection identical. */
public final class WorldEditSelectionBridge {
    private WorldEditSelectionBridge() {
    }

    public static void select(ServerPlayer player, BlockPos position, boolean first) {
        var worldEditPlayer = NeoForgeAdapter.get().fromNativePlayer(player);
        var worldEditWorld = NeoForgeAdapter.get().fromNativeWorld(player.level());
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(worldEditPlayer);
        RegionSelector selector = session.getRegionSelector(worldEditWorld);
        if (first) {
            selector.selectPrimary(NeoForgeAdapter.get().adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        } else {
            selector.selectSecondary(NeoForgeAdapter.get().adapt(position), ActorSelectorLimits.forActor(worldEditPlayer));
        }
    }
}
