package com.smartstreamlabs.buildedit.fabric.client;

import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.LegacyPacketCodec;
import com.smartstreamlabs.buildedit.client.importer.ClientImportBootstrap;
import com.smartstreamlabs.buildedit.client.importer.ClientImportEvents;
import com.smartstreamlabs.buildedit.client.menu.BuildEditPauseMenu;
import com.smartstreamlabs.buildedit.client.render.ClientCollapseEffects;
import com.smartstreamlabs.buildedit.client.render.CollapseFragmentRenderer;
import com.smartstreamlabs.buildedit.client.render.PreviewControlsHud;
import com.smartstreamlabs.buildedit.client.render.PreviewPlacementControls;
import com.smartstreamlabs.buildedit.client.render.PreviewRenderer;
import com.smartstreamlabs.buildedit.client.render.SelectionMarkerRenderer;
import com.smartstreamlabs.buildedit.client.render.WorldEditProgressHud;
import com.smartstreamlabs.buildedit.entity.BuildEditEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class BuildEditFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BuildEditNetworking.installClientSender(message ->
                ClientPlayNetworking.send(new LegacyPacketCodec.Serverbound(message)));
        ClientPlayNetworking.registerGlobalReceiver(LegacyPacketCodec.Clientbound.TYPE,
                (payload, context) -> context.client().execute(() -> FabricClientPacketHandler.accept(payload.message())));
        EntityRendererRegistry.register(BuildEditEntities.COLLAPSE_FRAGMENT.get(), CollapseFragmentRenderer::new);
        ClientImportBootstrap.initialize();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientImportEvents.onClientTick();
            ClientCollapseEffects.tick();
            PreviewPlacementControls.tick();
            PreviewPlacementControls.suppressMovement();
        });
        // In 26.3 AFTER_TRANSLUCENT_FEATURES still runs inside Minecraft's active
        // main RenderPass. BuildEdit uploads dynamic line buffers and opens its own
        // cached preview passes, so those operations must run after that pass closes.
        LevelRenderEvents.END_MAIN.register(context -> {
            PreviewRenderer.render(context.poseStack());
            PreviewPlacementControls.renderWorld(context.poseStack(), Minecraft.getInstance().gameRenderer.mainCamera());
            SelectionMarkerRenderer.render(context.poseStack(), Minecraft.getInstance().gameRenderer.mainCamera());
            ClientCollapseEffects.render(context.poseStack(), Minecraft.getInstance().gameRenderer.mainCamera());
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("buildedit", "main_hud"), (graphics, tickCounter) -> {
            WorldEditProgressHud.render(graphics);
            PreviewControlsHud.render(graphics);
            PreviewPlacementControls.renderHud(graphics);
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> BuildEditPauseMenu.initialize(screen));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            PreviewRenderer.onClientLogout();
            ClientCollapseEffects.onLogout();
        });
    }
}
