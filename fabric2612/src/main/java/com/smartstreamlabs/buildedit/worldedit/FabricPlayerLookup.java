package com.smartstreamlabs.buildedit.worldedit;

import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Loader bridge used to resolve WorldEdit actors without exposing Fabric internals. */
public final class FabricPlayerLookup {
    private static final Map<UUID, ServerPlayer> PLAYERS = new ConcurrentHashMap<>();

    private FabricPlayerLookup() {
    }

    public static void joined(ServerPlayer player) {
        PLAYERS.put(player.getUUID(), player);
    }

    public static void left(ServerPlayer player) {
        PLAYERS.remove(player.getUUID(), player);
    }

    public static ServerPlayer get(UUID id) {
        return PLAYERS.get(id);
    }
}
