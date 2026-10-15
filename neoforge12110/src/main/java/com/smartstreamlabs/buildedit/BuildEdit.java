package com.smartstreamlabs.buildedit;

import com.mojang.logging.LogUtils;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.command.BuildEditCommands;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(BuildEdit.MOD_ID)
public final class BuildEdit {
    public static final String MOD_ID = "buildedit";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final BuildPreviewManager PREVIEWS = new BuildPreviewManager();
    public static final BuildScheduler SCHEDULER = new BuildScheduler();

    public BuildEdit(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, BuildEditConfig.SPEC, "buildedit-common.toml");
        modEventBus.addListener(BuildEditNetworking::registerPayloads);

        NeoForge.EVENT_BUS.register(new BuildEditCommands(PREVIEWS, SCHEDULER));
        NeoForge.EVENT_BUS.register(SCHEDULER);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
