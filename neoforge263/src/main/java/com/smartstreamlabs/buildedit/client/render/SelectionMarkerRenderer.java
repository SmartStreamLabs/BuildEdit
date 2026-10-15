package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.selection.ClientSelectionMarkers;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;

/** Lightweight endpoint outlines for the BuildEdit Selection Axe. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class SelectionMarkerRenderer {
    /*
     * Selection endpoints must remain discoverable after the player moves away or
     * when the selected block itself hides the outline. 26.3's normal line type
     * depth-tests against the already completed world target in AfterLevel, which
     * made both endpoint boxes disappear inside terrain. Keep depth writes off and
     * use ALWAYS_PASS for this tiny, explicit selection aid only.
     */
    private static final RenderPipeline ENDPOINT_LINES_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation("buildedit/pipeline/selection_endpoint_lines")
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build();
    private static final RenderType ENDPOINT_LINES = RenderType.create("buildedit_selection_endpoint_lines",
            RenderSetup.builder(ENDPOINT_LINES_PIPELINE)
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .createRenderSetup());
    private static final RenderPipeline ENDPOINT_FILL_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation("buildedit/pipeline/selection_endpoint_fill")
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .withCull(false)
            .build();
    private static final RenderType ENDPOINT_FILL = RenderType.create("buildedit_selection_endpoint_fill",
            RenderSetup.builder(ENDPOINT_FILL_PIPELINE).createRenderSetup());

    private SelectionMarkerRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevel(RenderLevelStageEvent.AfterLevel event) {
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

        Camera camera = minecraft.gameRenderer.mainCamera();
        Vec3 cameraPosition = camera.position();
        PoseStack poseStack = event.getPoseStack();
        ClientImmediateBuffer buffers = new ClientImmediateBuffer(event.getModelViewMatrix());

        // DEBUG_FILLED_SNIPPET consumes projection matrices only, so bake the
        // AfterLevel view matrix into these few vertices. This makes the endpoint
        // overlay independent from the line shader and reliably visible on 26.3.
        PoseStack fillPose = new PoseStack();
        fillPose.mulPose(event.getModelViewMatrix());
        fillPose.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        ClientImmediateBuffer fillBuffers = new ClientImmediateBuffer();

        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        try {
            VertexConsumer fill = fillBuffers.getBuffer(ENDPOINT_FILL);
            renderFill(fillPose, fill, markers.pos1(), 1.0F, 0.30F, 0.05F);
            renderFill(fillPose, fill, markers.pos2(), 0.05F, 0.85F, 1.0F);
            fillBuffers.endBatch(ENDPOINT_FILL);

            VertexConsumer lines = buffers.getBuffer(ENDPOINT_LINES);
            renderMarker(poseStack, lines, markers.pos1(), 1.0F, 0.48F, 0.12F);
            renderMarker(poseStack, lines, markers.pos2(), 0.15F, 0.92F, 1.0F);
            buffers.endBatch(ENDPOINT_LINES);
        } finally {
            poseStack.popPose();
        }
    }

    private static void renderFill(PoseStack poseStack, VertexConsumer fill, BlockPos position,
                                   float red, float green, float blue) {
        if (position == null) {
            return;
        }
        double minX = position.getX() - 0.004D;
        double minY = position.getY() - 0.004D;
        double minZ = position.getZ() - 0.004D;
        double maxX = position.getX() + 1.004D;
        double maxY = position.getY() + 1.004D;
        double maxZ = position.getZ() + 1.004D;
        Matrix4f matrix = poseStack.last().pose();
        quad(fill, matrix, minX, minY, minZ, maxX, minY, minZ, maxX, maxY, minZ, minX, maxY, minZ, red, green, blue);
        quad(fill, matrix, minX, minY, maxZ, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, minY, maxZ, red, green, blue);
        quad(fill, matrix, minX, minY, minZ, minX, maxY, minZ, minX, maxY, maxZ, minX, minY, maxZ, red, green, blue);
        quad(fill, matrix, maxX, minY, minZ, maxX, minY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, red, green, blue);
        quad(fill, matrix, minX, minY, minZ, minX, minY, maxZ, maxX, minY, maxZ, maxX, minY, minZ, red, green, blue);
        quad(fill, matrix, minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ, red, green, blue);
    }

    private static void quad(VertexConsumer out, Matrix4f matrix,
                             double x1, double y1, double z1, double x2, double y2, double z2,
                             double x3, double y3, double z3, double x4, double y4, double z4,
                             float red, float green, float blue) {
        out.addVertex(matrix, (float) x1, (float) y1, (float) z1).setColor(red, green, blue, 0.28F);
        out.addVertex(matrix, (float) x2, (float) y2, (float) z2).setColor(red, green, blue, 0.28F);
        out.addVertex(matrix, (float) x3, (float) y3, (float) z3).setColor(red, green, blue, 0.28F);
        out.addVertex(matrix, (float) x4, (float) y4, (float) z4).setColor(red, green, blue, 0.28F);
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
