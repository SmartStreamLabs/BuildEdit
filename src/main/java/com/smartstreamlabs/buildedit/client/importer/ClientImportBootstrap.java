package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Starts the local import watcher exactly once for this Minecraft client. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientImportBootstrap {
    private ClientImportBootstrap() { }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(ClientImportManager::start);
    }

}
