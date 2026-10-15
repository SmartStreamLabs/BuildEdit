package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Starts the local import watcher exactly once for this Minecraft client. */
@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientImportBootstrap {
    private ClientImportBootstrap() { }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(ClientImportManager::start);
    }

}
