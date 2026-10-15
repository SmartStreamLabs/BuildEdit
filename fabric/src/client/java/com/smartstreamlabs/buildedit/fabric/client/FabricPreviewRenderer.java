package com.smartstreamlabs.buildedit.fabric.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewBlock;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class FabricPreviewRenderer {
    private static final int RED = 36;
    private static final int GREEN = 232;
    private static final int BLUE = 255;
    private static DebugInfo debugInfo = DebugInfo.EMPTY;

    private FabricPreviewRenderer() {
    }

    public static void render(WorldRenderContext context) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null || context.matrixStack() == null || context.consumers() == null) {
            debugInfo = DebugInfo.EMPTY;
            return;
        }

        try {
            PoseStack poseStack = context.matrixStack();
            Vec3 camera = context.camera().getPosition();
            AABB bounds = bounds(snapshot).inflate(2.0D);
            boolean cameraInside = bounds.contains(camera);
            boolean visible = context.frustum() == null || context.frustum().isVisible(bounds) || cameraInside;
            debugInfo = new DebugInfo(cameraInside, visible, visible ? 1 : 0, 1);

            if (!visible && !BuildEditConfig.alwaysShowBounds()) {
                return;
            }

            poseStack.pushPose();
            poseStack.translate(-camera.x, -camera.y, -camera.z);

            if (snapshot.complete() && !snapshot.blocks().isEmpty() && visible) {
                VertexConsumer translucent = context.consumers().getBuffer(RenderType.translucent());
                int alpha = Math.max(32, Math.min(150, Math.round(BuildEditConfig.previewOpacity() * 255.0F)));
                int limit = Math.min(snapshot.blocks().size(), BuildEditConfig.previewMaxRenderedBlocks());
                for (int index = 0; index < limit; index++) {
                    PreviewBlock block = snapshot.blocks().get(index);
                    renderBlockCube(translucent, poseStack.last(),
                            snapshot.anchor().getX() + block.x(),
                            snapshot.anchor().getY() + block.y(),
                            snapshot.anchor().getZ() + block.z(),
                            alpha);
                }
            }

            renderBounds(snapshot, poseStack, context);
            poseStack.popPose();
        } catch (RuntimeException | LinkageError ignored) {
            ClientPreviewState.clear();
            debugInfo = DebugInfo.EMPTY;
        }
    }

    private static void renderBounds(ClientPreviewState.Snapshot snapshot, PoseStack poseStack, WorldRenderContext context) {
        if (BuildEditConfig.previewOutlineThroughWalls()) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
        }
        try {
            RenderSystem.lineWidth(BuildEditConfig.previewLineWidth());
            VertexConsumer lines = context.consumers().getBuffer(RenderType.lines());
            AABB box = bounds(snapshot);
            LevelRenderer.renderLineBox(poseStack, lines, box, 0.1F, 0.85F, 1.0F, 1.0F);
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
                anchor.getX() + Math.max(0.01D, snapshot.size().x()),
                anchor.getY() + Math.max(0.01D, snapshot.size().y()),
                anchor.getZ() + Math.max(0.01D, snapshot.size().z())
        );
    }

    private static void renderBlockCube(VertexConsumer consumer, PoseStack.Pose pose,
                                        float x, float y, float z, int alpha) {
        float x1 = x + 1.0F;
        float y1 = y + 1.0F;
        float z1 = z + 1.0F;
        quad(consumer, pose, x, y, z, x1, y, z, x1, y1, z, x, y1, z, alpha, 0.0F, 0.0F, -1.0F);
        quad(consumer, pose, x1, y, z1, x, y, z1, x, y1, z1, x1, y1, z1, alpha, 0.0F, 0.0F, 1.0F);
        quad(consumer, pose, x, y, z1, x, y, z, x, y1, z, x, y1, z1, alpha, -1.0F, 0.0F, 0.0F);
        quad(consumer, pose, x1, y, z, x1, y, z1, x1, y1, z1, x1, y1, z, alpha, 1.0F, 0.0F, 0.0F);
        quad(consumer, pose, x, y1, z, x1, y1, z, x1, y1, z1, x, y1, z1, alpha, 0.0F, 1.0F, 0.0F);
        quad(consumer, pose, x, y, z1, x1, y, z1, x1, y, z, x, y, z, alpha, 0.0F, -1.0F, 0.0F);
    }

    private static void quad(VertexConsumer consumer, PoseStack.Pose pose,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             int alpha, float normalX, float normalY, float normalZ) {
        vertex(consumer, pose, x0, y0, z0, alpha, normalX, normalY, normalZ);
        vertex(consumer, pose, x1, y1, z1, alpha, normalX, normalY, normalZ);
        vertex(consumer, pose, x2, y2, z2, alpha, normalX, normalY, normalZ);
        vertex(consumer, pose, x3, y3, z3, alpha, normalX, normalY, normalZ);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose,
                               float x, float y, float z,
                               int alpha, float normalX, float normalY, float normalZ) {
        consumer.addVertex(pose, x, y, z)
                .setColor(RED, GREEN, BLUE, alpha)
                .setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, normalX, normalY, normalZ);
    }

    public static DebugInfo debugInfo() {
        return debugInfo;
    }

    public record DebugInfo(boolean cameraInsideBounds, boolean fullAabbVisible,
                            int visibleSections, int totalSections) {
        private static final DebugInfo EMPTY = new DebugInfo(false, false, 0, 0);
    }
}
