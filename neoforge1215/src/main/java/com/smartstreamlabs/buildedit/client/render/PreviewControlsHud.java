package com.smartstreamlabs.buildedit.client.render;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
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

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        double scale = hudScale(graphics);
        int logicalWidth = (int) Math.floor(graphics.guiWidth() / scale);
        int width = debugEnabled ? 278 : 154;
        int height = debugEnabled ? 276 : 112;
        int x = logicalWidth - width - 12;
        int y = 12;

        graphics.pose().pushPose();
        graphics.pose().scale((float) scale, (float) scale, 1.0F);
        graphics.fill(x, y, x + width, y + height, BACKGROUND);
        graphics.renderOutline(x - 1, y - 1, width + 2, height + 2, GLOW);
        graphics.renderOutline(x, y, width, height, BORDER);
        int line = y + 7;
        graphics.drawString(font, Component.literal("BuildEdit Preview"), x + 8, line, TITLE, false);
        line += 12;
        graphics.drawString(font, Component.literal(snapshot.size().x() + " x "
                        + snapshot.size().y() + " x " + snapshot.size().z()),
                x + 8, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal(snapshot.renderBlocks() + " / " + snapshot.expectedBlocks() + " blocks"),
                x + 8, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal(previewModeLabel(snapshot)), x + 8, line, MUTED, false);

        line += 15;
        graphics.drawString(font, Component.literal("ALT = Focus"), x + 8, line, TEXT, false);
        line += 10;
        graphics.drawString(font, Component.literal("Wheel = Height"), x + 8, line, TEXT, false);
        line += 10;
        graphics.drawString(font, Component.literal("R = Rotate"), x + 8, line, TEXT, false);
        line += 10;
        graphics.drawString(font, Component.literal("Enter = Confirm"), x + 8, line, TEXT, false);
        line += 10;
        graphics.drawString(font, Component.literal("ESC = Cancel"), x + 8, line, TEXT, false);

        if (debugEnabled) {
            renderDebug(graphics, font, snapshot, x + 8, line + 14);
        }
        graphics.pose().popPose();
    }

    private static void renderDebug(GuiGraphics graphics, Font font, ClientPreviewState.Snapshot snapshot, int x, int y) {
        PreviewRenderer.DebugInfo debugInfo = PreviewRenderer.debugInfo();
        PreviewPlacementControls.DebugInfo controlDebug = PreviewPlacementControls.debugInfo();
        int line = y;
        graphics.drawString(font, Component.literal("cameraInsideBounds: " + debugInfo.cameraInsideBounds()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("fullAabbVisible: " + debugInfo.fullAabbVisible()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("visibleSections: " + debugInfo.visibleSections()
                + " / " + debugInfo.totalSections()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("selectedAxis: " + controlDebug.selectedAxisLabel()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("dragStartWorldPos: " + controlDebug.dragStartWorldPosLabel()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("currentOffset: " + controlDebug.currentOffsetLabel()), x, line, MUTED, false);
        line += 10;
        graphics.drawString(font, Component.literal("snappedOffset: " + controlDebug.snappedOffsetLabel()), x, line, MUTED, false);
        if (snapshot.minecraftStructureNbt()) {
            line += 13;
            graphics.drawString(font, Component.literal("nbtSize: " + snapshot.nbtSize().x() + " x "
                    + snapshot.nbtSize().y() + " x " + snapshot.nbtSize().z()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("paletteCount: " + snapshot.paletteCount()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("rawBlockCount: " + snapshot.rawBlockCount()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("nonAirBlockCount: " + snapshot.nonAirBlockCount()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("transformedPreviewBlockCount: " + snapshot.renderBlocks()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("duplicatePreviewBlocks: " + snapshot.duplicatePreviewBlocks()), x, line, MUTED, false);
            line += 10;
            graphics.drawString(font, Component.literal("skippedInvalidBlocks: " + snapshot.skippedInvalidBlocks()), x, line, MUTED, false);
        }
    }

    private static double hudScale(GuiGraphics graphics) {
        int minSide = Math.min(graphics.guiWidth(), graphics.guiHeight());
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
