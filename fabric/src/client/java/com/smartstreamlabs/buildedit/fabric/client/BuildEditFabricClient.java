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
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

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
        WorldRenderEvents.LAST.register(context ->
                PreviewRenderer.render(context.matrixStack(), context.camera(), context.frustum()));
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context -> {
            PreviewPlacementControls.renderWorld(context.matrixStack(), context.camera());
            SelectionMarkerRenderer.render(context.matrixStack(), context.camera());
            ClientCollapseEffects.render(context.matrixStack(), context.camera());
        });
        HudRenderCallback.EVENT.register((graphics, tickCounter) -> {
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
