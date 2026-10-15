package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.client.selection.ClientSelectionMarkers;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lightweight endpoint outlines for the BuildEdit Selection Axe. */
public final class SelectionMarkerRenderer {
    private SelectionMarkerRenderer() {
    }

    public static void render(PoseStack poseStack, Camera camera) {
        if (poseStack == null) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || !BuildEditItems.isSelectionAxe(minecraft.player.getMainHandItem())
                && !BuildEditItems.isSelectionAxe(minecraft.player.getOffhandItem())) {
            return;
        }

        ClientSelectionMarkers.Snapshot markers = ClientSelectionMarkers.snapshot();
        if (markers.isEmpty()) {
            return;
        }

        Vec3 cameraPosition = camera.getPosition();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.lineWidth(3.0F);
        try {
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            renderMarker(poseStack, lines, markers.pos1(), 1.0F, 0.48F, 0.12F);
            renderMarker(poseStack, lines, markers.pos2(), 0.15F, 0.92F, 1.0F);
            buffers.endBatch(RenderType.lines());
        } finally {
            RenderSystem.lineWidth(1.0F);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            poseStack.popPose();
        }
    }

    private static void renderMarker(PoseStack poseStack, VertexConsumer lines, BlockPos position,
                                     float red, float green, float blue) {
        if (position == null) {
            return;
        }
        AABB bounds = new AABB(position.getX() - 0.002D, position.getY() - 0.002D, position.getZ() - 0.002D,
                position.getX() + 1.002D, position.getY() + 1.002D, position.getZ() + 1.002D);
        LevelRenderer.renderLineBox(poseStack, lines, bounds, red, green, blue, 1.0F);
    }
}
