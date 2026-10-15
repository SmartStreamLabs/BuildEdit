package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewBlock;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewRenderer {
    private static DebugInfo debugInfo = DebugInfo.EMPTY;

    private PreviewRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent.AfterParticles event) {
        if (event.getPoseStack() == null) {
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
            BuildEdit.LOGGER.error("BuildEdit NeoForge 1.21.11 preview failed; preview disabled.", exception);
        }
    }

    private static void render(RenderLevelStageEvent event, ClientPreviewState.Snapshot snapshot) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 cameraPosition = camera.position();
        AABB bounds = bounds(snapshot).inflate(2.0D);
        boolean cameraInside = bounds.contains(cameraPosition);
        boolean visible = true;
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
        for (int index = 0; index < limit; index++) {
            PreviewBlock block = snapshot.blocks().get(index);
            BlockState state = block.state();
            if (state.isAir()) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(anchor.getX() + block.x(), anchor.getY() + block.y(), anchor.getZ() + block.z());
            dispatcher.renderSingleBlock(state, poseStack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
    }

    private static void renderBounds(ClientPreviewState.Snapshot snapshot, PoseStack poseStack, MultiBufferSource buffer) {
        VertexConsumer lines = buffer.getBuffer(RenderTypes.lines());
        renderLineBox(poseStack, lines, bounds(snapshot), 0.1F, 0.85F, 1.0F, 1.0F);
    }

    private static void renderLineBox(PoseStack poseStack, VertexConsumer lines, AABB box,
                                      float red, float green, float blue, float alpha) {
        PoseStack.Pose pose = poseStack.last();
        line(lines, pose, box.minX, box.minY, box.minZ, box.maxX, box.minY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.minY, box.minZ, box.maxX, box.minY, box.maxZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.minY, box.maxZ, box.minX, box.minY, box.maxZ, red, green, blue, alpha);
        line(lines, pose, box.minX, box.minY, box.maxZ, box.minX, box.minY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.minX, box.maxY, box.minZ, box.maxX, box.maxY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.maxY, box.minZ, box.maxX, box.maxY, box.maxZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.maxY, box.maxZ, box.minX, box.maxY, box.maxZ, red, green, blue, alpha);
        line(lines, pose, box.minX, box.maxY, box.maxZ, box.minX, box.maxY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.minX, box.minY, box.minZ, box.minX, box.maxY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.minY, box.minZ, box.maxX, box.maxY, box.minZ, red, green, blue, alpha);
        line(lines, pose, box.maxX, box.minY, box.maxZ, box.maxX, box.maxY, box.maxZ, red, green, blue, alpha);
        line(lines, pose, box.minX, box.minY, box.maxZ, box.minX, box.maxY, box.maxZ, red, green, blue, alpha);
    }

    private static void line(VertexConsumer consumer, PoseStack.Pose pose,
                             double x1, double y1, double z1, double x2, double y2, double z2,
                             float red, float green, float blue, float alpha) {
        float normalX = (float) (x2 - x1);
        float normalY = (float) (y2 - y1);
        float normalZ = (float) (z2 - z1);
        float length = Math.max(0.001F, (float) Math.sqrt(normalX * normalX + normalY * normalY + normalZ * normalZ));
        normalX /= length;
        normalY /= length;
        normalZ /= length;
        consumer.addVertex(pose, (float) x1, (float) y1, (float) z1)
                .setColor(red, green, blue, alpha)
                .setLineWidth(BuildEditConfig.previewLineWidth())
                .setNormal(pose, normalX, normalY, normalZ);
        consumer.addVertex(pose, (float) x2, (float) y2, (float) z2)
                .setColor(red, green, blue, alpha)
                .setLineWidth(BuildEditConfig.previewLineWidth())
                .setNormal(pose, normalX, normalY, normalZ);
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

    public static DebugInfo debugInfo() {
        return debugInfo;
    }

    public record DebugInfo(boolean cameraInsideBounds, boolean fullAabbVisible,
                            int visibleSections, int totalSections) {
        private static final DebugInfo EMPTY = new DebugInfo(false, false, 0, 0);
    }
}
