package com.smartstreamlabs.buildedit.util;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

public final class BuildEditMessages {
    private BuildEditMessages() {
    }

    public static void send(Player player, Component message, boolean overlay) {
        if (overlay) {
            player.sendOverlayMessage(message);
            return;
        }
        player.sendSystemMessage(message);
    }
}
