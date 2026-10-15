package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.selection.ClientSelectionMarkers;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Lightweight endpoint outlines for the BuildEdit Selection Axe. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class SelectionMarkerRenderer {
    private SelectionMarkerRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevel(RenderLevelStageEvent.AfterTranslucentParticles event) {
        if (event.getPoseStack() == null) {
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

        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 cameraPosition = camera.position();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        try {
            VertexConsumer lines = buffers.getBuffer(RenderTypes.lines());
            renderMarker(poseStack, lines, markers.pos1(), 1.0F, 0.48F, 0.12F);
            renderMarker(poseStack, lines, markers.pos2(), 0.15F, 0.92F, 1.0F);
            buffers.endBatch(RenderTypes.lines());
        } finally {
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
        renderLineBox(poseStack, lines, bounds, red, green, blue);
    }

    private static void renderLineBox(PoseStack poseStack, VertexConsumer lines, AABB box,
                                      float red, float green, float blue) {
        PoseStack.Pose pose = poseStack.last();
        line(lines, pose, box.minX, box.minY, box.minZ, box.maxX, box.minY, box.minZ, red, green, blue);
        line(lines, pose, box.maxX, box.minY, box.minZ, box.maxX, box.minY, box.maxZ, red, green, blue);
        line(lines, pose, box.maxX, box.minY, box.maxZ, box.minX, box.minY, box.maxZ, red, green, blue);
        line(lines, pose, box.minX, box.minY, box.maxZ, box.minX, box.minY, box.minZ, red, green, blue);
        line(lines, pose, box.minX, box.maxY, box.minZ, box.maxX, box.maxY, box.minZ, red, green, blue);
        line(lines, pose, box.maxX, box.maxY, box.minZ, box.maxX, box.maxY, box.maxZ, red, green, blue);
        line(lines, pose, box.maxX, box.maxY, box.maxZ, box.minX, box.maxY, box.maxZ, red, green, blue);
        line(lines, pose, box.minX, box.maxY, box.maxZ, box.minX, box.maxY, box.minZ, red, green, blue);
        line(lines, pose, box.minX, box.minY, box.minZ, box.minX, box.maxY, box.minZ, red, green, blue);
        line(lines, pose, box.maxX, box.minY, box.minZ, box.maxX, box.maxY, box.minZ, red, green, blue);
        line(lines, pose, box.maxX, box.minY, box.maxZ, box.maxX, box.maxY, box.maxZ, red, green, blue);
        line(lines, pose, box.minX, box.minY, box.maxZ, box.minX, box.maxY, box.maxZ, red, green, blue);
    }

    private static void line(VertexConsumer out, PoseStack.Pose pose, double x1, double y1, double z1,
                             double x2, double y2, double z2, float red, float green, float blue) {
        float nx = (float) (x2 - x1), ny = (float) (y2 - y1), nz = (float) (z2 - z1);
        float length = Math.max(0.001F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
        nx /= length; ny /= length; nz /= length;
        out.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(red, green, blue, 1.0F)
                .setLineWidth(3.0F).setNormal(pose, nx, ny, nz);
        out.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(red, green, blue, 1.0F)
                .setLineWidth(3.0F).setNormal(pose, nx, ny, nz);
    }
}
