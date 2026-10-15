package com.smartstreamlabs.buildedit.client.importer;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Drives connection state and bounded client upload work; it never scans folders per tick. */
@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientImportEvents {
    private ClientImportEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            ClientImportManager.tick();
        }
    }
}
