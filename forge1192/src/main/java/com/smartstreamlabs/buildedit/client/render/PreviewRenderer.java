package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewBlock;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewRenderer {
    private static DebugInfo debugInfo = DebugInfo.EMPTY;

    private PreviewRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || event.getPoseStack() == null) {
            return;
        }
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            debugInfo = DebugInfo.EMPTY;
            return;
        }

        try {
            render(event, snapshot);
        } catch (RuntimeException | LinkageError exception) {
            ClientPreviewState.clear();
            debugInfo = DebugInfo.EMPTY;
            BuildEdit.LOGGER.error("BuildEdit Forge 1.20.1 preview failed; preview disabled.", exception);
        }
    }

    private static void render(RenderLevelStageEvent event, ClientPreviewState.Snapshot snapshot) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPosition = camera.getPosition();
        AABB bounds = bounds(snapshot).inflate(2.0D);
        boolean cameraInside = bounds.contains(cameraPosition);
        boolean visible = event.getFrustum() == null || event.getFrustum().isVisible(bounds) || cameraInside;
        debugInfo = new DebugInfo(cameraInside, visible, visible ? 1 : 0, 1);
        if (!visible && !BuildEditConfig.alwaysShowBounds()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = minecraft.renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);

        if (snapshot.complete() && visible && !snapshot.blocks().isEmpty()) {
            renderGhostBlocks(minecraft, snapshot, poseStack, buffer);
        }

        renderBounds(snapshot, poseStack, buffer);
        buffer.endBatch();
        poseStack.popPose();
    }

    private static void renderGhostBlocks(Minecraft minecraft, ClientPreviewState.Snapshot snapshot,
                                          PoseStack poseStack, MultiBufferSource buffer) {
        BlockRenderDispatcher dispatcher = minecraft.getBlockRenderer();
        int limit = Math.min(snapshot.blocks().size(), BuildEditConfig.previewMaxRenderedBlocks());
        BlockPos anchor = snapshot.anchor();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(0.28F, 0.95F, 1.0F, Math.max(0.35F, BuildEditConfig.previewOpacity()));
        for (int index = 0; index < limit; index++) {
            PreviewBlock block = snapshot.blocks().get(index);
            BlockState state = block.state();
            if (state.isAir()) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(anchor.getX() + block.getX(), anchor.getY() + block.getY(), anchor.getZ() + block.getZ());
            dispatcher.renderSingleBlock(state, poseStack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void renderBounds(ClientPreviewState.Snapshot snapshot, PoseStack poseStack, MultiBufferSource buffer) {
        if (BuildEditConfig.previewOutlineThroughWalls()) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
        }
        try {
            RenderSystem.lineWidth(BuildEditConfig.previewLineWidth());
            VertexConsumer lines = buffer.getBuffer(RenderType.lines());
            LevelRenderer.renderLineBox(poseStack, lines, bounds(snapshot), 0.1F, 0.85F, 1.0F, 1.0F);
        } finally {
            RenderSystem.lineWidth(1.0F);
            if (BuildEditConfig.previewOutlineThroughWalls()) {
                RenderSystem.depthMask(true);
                RenderSystem.enableDepthTest();
            }
        }
    }

    private static AABB bounds(ClientPreviewState.Snapshot snapshot) {
        BlockPos anchor = snapshot.anchor();
        return new AABB(
                anchor.getX(), anchor.getY(), anchor.getZ(),
                anchor.getX() + Math.max(0.01D, snapshot.size().getX()),
                anchor.getY() + Math.max(0.01D, snapshot.size().getY()),
                anchor.getZ() + Math.max(0.01D, snapshot.size().getZ())
        );
    }

    public static DebugInfo debugInfo() {
        return debugInfo;
    }

    public record DebugInfo(boolean cameraInsideBounds, boolean fullAabbVisible,
                            int visibleSections, int totalSections) {
        private static final DebugInfo EMPTY = new DebugInfo(false, false, 0, 0);
    }
}
