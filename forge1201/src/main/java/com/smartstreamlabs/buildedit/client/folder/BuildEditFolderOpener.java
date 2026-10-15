package com.smartstreamlabs.buildedit.client.folder;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;
import com.smartstreamlabs.buildedit.client.importer.ClientImportManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Opens the BuildEdit library belonging to the local Minecraft instance. */
@OnlyIn(Dist.CLIENT)
public final class BuildEditFolderOpener {
    private BuildEditFolderOpener() {
    }

    public static void open() {
        Path folder = ClientImportManager.importRoot();
        try {
            ClientImportManager.ensureDirectories();
            Util.getPlatform().openUri(folder.toUri());
            sendMessage(Component.translatable("buildedit.folder.opened").withStyle(ChatFormatting.GREEN));
        } catch (RuntimeException exception) {
            BuildEdit.LOGGER.error("BuildEdit could not open local folder {}", folder, exception);
            sendMessage(Component.translatable("buildedit.folder.failed").withStyle(ChatFormatting.RED));
        }
    }

    private static void sendMessage(Component message) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(message, false);
        }
    }
}
