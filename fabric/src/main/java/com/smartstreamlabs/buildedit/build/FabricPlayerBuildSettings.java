package com.smartstreamlabs.buildedit.build;

import com.mojang.serialization.Codec;
import com.smartstreamlabs.buildedit.BuildEdit;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;

/** Persistent Fabric equivalent of NeoForge player persistent data for placement settings. */
final class FabricPlayerBuildSettings {
    private static final AttachmentType<String> PLACEMENT_MODE = AttachmentRegistry.create(
            BuildEdit.id("placement_mode"), builder -> builder.persistent(Codec.STRING).initializer(() -> ""));
    private static final AttachmentType<Integer> FLOOR_HEIGHT = AttachmentRegistry.create(
            BuildEdit.id("floor_by_floor_height"), builder -> builder.persistent(Codec.INT).initializer(() -> 0));

    private FabricPlayerBuildSettings() {
    }

    static String placementMode(ServerPlayer player) {
        return ((AttachmentTarget) player).getAttachedOrCreate(PLACEMENT_MODE);
    }

    static void placementMode(ServerPlayer player, String mode) {
        ((AttachmentTarget) player).setAttached(PLACEMENT_MODE, mode);
    }

    static int floorHeight(ServerPlayer player) {
        return ((AttachmentTarget) player).getAttachedOrCreate(FLOOR_HEIGHT);
    }

    static void floorHeight(ServerPlayer player, int height) {
        ((AttachmentTarget) player).setAttached(FLOOR_HEIGHT, height);
    }
}
