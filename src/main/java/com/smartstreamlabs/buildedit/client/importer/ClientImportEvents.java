package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Drives connection state and bounded client upload work; it never scans folders per tick. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class ClientImportEvents {
    private ClientImportEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ClientImportManager.tick();
    }
}
