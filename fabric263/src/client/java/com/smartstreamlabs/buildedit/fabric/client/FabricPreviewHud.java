package com.smartstreamlabs.buildedit.fabric.client;

import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

public final class FabricPreviewHud {
    private static final int BACKGROUND = 0x9A02080C;
    private static final int BORDER = 0x8824E8FF;
    private static final int TITLE = 0xFF7EFFFF;
    private static final int TEXT = 0xFFD7FBFF;
    private static final int MUTED = 0xFF94BFC8;
    private static final double BASE_SCALE = 0.72D;
    private static boolean debugEnabled;

    private FabricPreviewHud() {
    }

    public static void toggleDebug() {
        debugEnabled = !debugEnabled;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.sendOverlayMessage(Component.literal("BuildEdit debug: "
                    + (debugEnabled ? "on" : "off")));
        }
    }

    public static void render(GuiGraphicsExtractor graphics) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        Minecraft minecraft = Minecraft.getInstance();
        if (snapshot == null || minecraft.gui.hud.isHidden() || minecraft.gui.screen() != null) {
            return;
        }

        Font font = minecraft.font;
        double scale = hudScale(graphics);
        int logicalWidth = (int) Math.floor(graphics.guiWidth() / scale);
        int width = debugEnabled ? 278 : 154;
        int height = debugEnabled ? 158 : 112;
        int x = logicalWidth - width - 12;
        int y = 12;

        graphics.pose().pushMatrix();
        graphics.pose().scale((float) scale, (float) scale);
        graphics.fill(x, y, x + width, y + height, BACKGROUND);
            outline(graphics, x, y, width, height, BORDER);
        int line = y + 7;
        graphics.text(font, Component.literal("BuildEdit Preview"), x + 8, line, TITLE, false);
        line += 12;
        graphics.text(font, Component.literal(snapshot.size().x() + " x "
                        + snapshot.size().y() + " x " + snapshot.size().z()),
                x + 8, line, MUTED, false);
        line += 10;
        graphics.text(font, Component.literal(snapshot.renderBlocks() + " / " + snapshot.expectedBlocks() + " blocks"),
                x + 8, line, MUTED, false);
        line += 10;
        graphics.text(font, Component.literal(snapshot.complete() ? snapshot.mode().name() : "loading"),
                x + 8, line, MUTED, false);

        line += 15;
        graphics.text(font, Component.literal("ALT = Focus"), x + 8, line, TEXT, false);
        line += 10;
        graphics.text(font, Component.literal("WASD = Move"), x + 8, line, TEXT, false);
        line += 10;
        graphics.text(font, Component.literal("R = Rotate"), x + 8, line, TEXT, false);
        line += 10;
        graphics.text(font, Component.literal("Enter = Confirm"), x + 8, line, TEXT, false);
        line += 10;
        graphics.text(font, Component.literal("ESC = Cancel"), x + 8, line, TEXT, false);

        if (debugEnabled) {
            FabricPreviewRenderer.DebugInfo debugInfo = FabricPreviewRenderer.debugInfo();
            line += 14;
            graphics.text(font, Component.literal("cameraInsideBounds: " + debugInfo.cameraInsideBounds()), x + 8, line, MUTED, false);
            line += 10;
            graphics.text(font, Component.literal("fullAabbVisible: " + debugInfo.fullAabbVisible()), x + 8, line, MUTED, false);
            line += 10;
            graphics.text(font, Component.literal("visibleSections: " + debugInfo.visibleSections()
                    + " / " + debugInfo.totalSections()), x + 8, line, MUTED, false);
            line += 10;
            graphics.text(font, Component.literal("previewMaxRenderedBlocks: "
                    + BuildEditConfig.previewMaxRenderedBlocks()), x + 8, line, MUTED, false);
        }
        graphics.pose().popMatrix();
    }

    private static void outline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private static double hudScale(GuiGraphicsExtractor graphics) {
        int minSide = Math.min(graphics.guiWidth(), graphics.guiHeight());
        if (minSide < 360) {
            return 0.62D;
        }
        if (minSide < 520) {
            return 0.68D;
        }
        return BASE_SCALE;
    }
}
