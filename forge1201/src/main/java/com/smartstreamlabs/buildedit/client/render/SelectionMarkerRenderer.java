package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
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
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Lightweight endpoint outlines for the BuildEdit Selection Axe. */
@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class SelectionMarkerRenderer {
    private SelectionMarkerRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || event.getPoseStack() == null) {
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

        Camera camera = event.getCamera();
        Vec3 cameraPosition = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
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
