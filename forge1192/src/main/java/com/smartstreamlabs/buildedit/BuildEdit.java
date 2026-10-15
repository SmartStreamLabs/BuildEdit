package com.smartstreamlabs.buildedit;

import com.mojang.logging.LogUtils;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.command.BuildEditCommands;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(BuildEdit.MOD_ID)
public final class BuildEdit {
    public static final String MOD_ID = "buildedit";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final BuildPreviewManager PREVIEWS = new BuildPreviewManager();
    public static final BuildScheduler SCHEDULER = new BuildScheduler();

    public BuildEdit() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, BuildEditConfig.SPEC, "buildedit-common.toml");
        BuildEditNetworking.registerPayloads();

        MinecraftForge.EVENT_BUS.register(new BuildEditCommands(PREVIEWS, SCHEDULER));
        MinecraftForge.EVENT_BUS.register(SCHEDULER);
    }

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }
}

