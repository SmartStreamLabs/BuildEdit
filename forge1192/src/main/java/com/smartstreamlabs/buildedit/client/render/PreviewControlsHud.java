package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewControlsHud {
    private static final int BACKGROUND = 0x9A02080C;
    private static final int GLOW = 0x3324E8FF;
    private static final int BORDER = 0x8824E8FF;
    private static final int TITLE = 0xFF7EFFFF;
    private static final int TEXT = 0xFFD7FBFF;
    private static final int MUTED = 0xFF94BFC8;
    private static final double BASE_SCALE = 0.72D;
    private static boolean debugEnabled;

    private PreviewControlsHud() {
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (ClientPreviewState.snapshot() == null || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        if (event.getKey() == GLFW.GLFW_KEY_B && isKeyDown(minecraft, GLFW.GLFW_KEY_F3)) {
            debugEnabled = !debugEnabled;
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.literal("BuildEdit debug: "
                        + (debugEnabled ? "on" : "off")), true);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Window window = event.getWindow();
        Font font = minecraft.font;
        double scale = hudScale(window);
        int logicalWidth = (int) Math.floor(window.getGuiScaledWidth() / scale);
        int width = debugEnabled ? 278 : 154;
        int height = debugEnabled ? 276 : 112;
        int x = logicalWidth - width - 12;
        int y = 12;

        poseStack.pushPose();
        poseStack.scale((float) scale, (float) scale, 1.0F);
        GuiComponent.fill(poseStack, x, y, x + width, y + height, BACKGROUND);
        renderOutline(poseStack, x - 1, y - 1, width + 2, height + 2, GLOW);
        renderOutline(poseStack, x, y, width, height, BORDER);
        int line = y + 7;
        GuiComponent.drawString(poseStack, font, Component.literal("BuildEdit Preview"), x + 8, line, TITLE);
        line += 12;
        GuiComponent.drawString(poseStack, font, Component.literal(snapshot.size().getX() + " x "
                        + snapshot.size().getY() + " x " + snapshot.size().getZ()),
                x + 8, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal(snapshot.renderBlocks() + " / " + snapshot.expectedBlocks() + " blocks"),
                x + 8, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal(previewModeLabel(snapshot)), x + 8, line, MUTED);

        line += 15;
        GuiComponent.drawString(poseStack, font, Component.literal("ALT = Focus"), x + 8, line, TEXT);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("Wheel = Height"), x + 8, line, TEXT);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("R = Rotate"), x + 8, line, TEXT);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("Enter = Confirm"), x + 8, line, TEXT);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("ESC = Cancel"), x + 8, line, TEXT);

        if (debugEnabled) {
            renderDebug(poseStack, font, snapshot, x + 8, line + 14);
        }
        poseStack.popPose();
    }

    private static void renderDebug(PoseStack poseStack, Font font, ClientPreviewState.Snapshot snapshot, int x, int y) {
        PreviewRenderer.DebugInfo debugInfo = PreviewRenderer.debugInfo();
        PreviewPlacementControls.DebugInfo controlDebug = PreviewPlacementControls.debugInfo();
        int line = y;
        GuiComponent.drawString(poseStack, font, Component.literal("cameraInsideBounds: " + debugInfo.cameraInsideBounds()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("fullAabbVisible: " + debugInfo.fullAabbVisible()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("visibleSections: " + debugInfo.visibleSections()
                + " / " + debugInfo.totalSections()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("selectedAxis: " + controlDebug.selectedAxisLabel()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("dragStartWorldPos: " + controlDebug.dragStartWorldPosLabel()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("currentOffset: " + controlDebug.currentOffsetLabel()), x, line, MUTED);
        line += 10;
        GuiComponent.drawString(poseStack, font, Component.literal("snappedOffset: " + controlDebug.snappedOffsetLabel()), x, line, MUTED);
        if (snapshot.minecraftStructureNbt()) {
            line += 13;
            GuiComponent.drawString(poseStack, font, Component.literal("nbtSize: " + snapshot.nbtSize().getX() + " x "
                    + snapshot.nbtSize().getY() + " x " + snapshot.nbtSize().getZ()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("paletteCount: " + snapshot.paletteCount()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("rawBlockCount: " + snapshot.rawBlockCount()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("nonAirBlockCount: " + snapshot.nonAirBlockCount()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("transformedPreviewBlockCount: " + snapshot.renderBlocks()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("duplicatePreviewBlocks: " + snapshot.duplicatePreviewBlocks()), x, line, MUTED);
            line += 10;
            GuiComponent.drawString(poseStack, font, Component.literal("skippedInvalidBlocks: " + snapshot.skippedInvalidBlocks()), x, line, MUTED);
        }
    }

    private static void renderOutline(PoseStack poseStack, int x, int y, int width, int height, int color) {
        GuiComponent.fill(poseStack, x, y, x + width, y + 1, color);
        GuiComponent.fill(poseStack, x, y + height - 1, x + width, y + height, color);
        GuiComponent.fill(poseStack, x, y, x + 1, y + height, color);
        GuiComponent.fill(poseStack, x + width - 1, y, x + width, y + height, color);
    }

    private static double hudScale(Window window) {
        int minSide = Math.min(window.getGuiScaledWidth(), window.getGuiScaledHeight());
        if (minSide < 360) {
            return 0.62D;
        }
        if (minSide < 520) {
            return 0.68D;
        }
        return BASE_SCALE;
    }

    private static boolean isKeyDown(Minecraft minecraft, int key) {
        return GLFW.glfwGetKey(minecraft.getWindow().getWindow(), key) == GLFW.GLFW_PRESS;
    }

    private static String previewModeLabel(ClientPreviewState.Snapshot snapshot) {
        if (!snapshot.complete()) {
            return "loading";
        }
        return switch (snapshot.mode()) {
            case FULL -> "FULL";
            case SHELL -> "SHELL";
            case SAMPLE -> "SAMPLE";
            case OUTLINE_ONLY -> "OUTLINE_ONLY";
            default -> snapshot.renderBlocks() > 0 && snapshot.expectedBlocks() <= BuildEditConfig.previewMaxRenderedBlocks()
                    ? "FULL"
                    : "OUTLINE_ONLY";
        };
    }
}

