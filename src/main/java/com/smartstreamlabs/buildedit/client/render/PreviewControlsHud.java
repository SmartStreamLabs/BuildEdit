package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.preview.PreviewToolGate;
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

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewControlsHud {
    private static final int BACKGROUND = 0x9A02080C;
    private static final int GLOW = 0x3324E8FF;
    private static final int BORDER = 0x8824E8FF;
    private static final int TITLE = 0xFF7EFFFF;
    private static final int TEXT = 0xFFD7FBFF;
    private static final int MUTED = 0xFF94BFC8;
    private static final double BASE_SCALE = 0.72D;
    private static final int PANEL_MAX_WIDTH = 270;
    private static final NumberFormat INTEGER_FORMAT = NumberFormat.getIntegerInstance(Locale.US);
    private static final List<String> CONTROL_LINES = List.of(
            "Controls",
            "ALT = Focus",
            "Wheel = Height",
            "R = Rotate",
            "Enter = Confirm",
            "ESC = Cancel");
    private static boolean debugEnabled;

    private PreviewControlsHud() {
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (ClientPreviewState.snapshot() == null || !PreviewToolGate.isHoldingSelectionAxe()
                || event.getAction() != GLFW.GLFW_PRESS) {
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
        if (snapshot == null || !snapshot.complete() || !PreviewToolGate.isHoldingSelectionAxe()) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        PoseStack poseStack = graphics.pose();
        Window window = minecraft.getWindow();
        Font font = minecraft.font;
        double scale = hudScale(window);
        int logicalWidth = (int) Math.floor(window.getGuiScaledWidth() / scale);
        HudInfo info = hudInfo(snapshot, font);
        List<String> controlLines = CONTROL_LINES;
        int width = panelWidth(font, info);
        int informationHeight = 177 + info.extraLines().size() * 10 + (info.riverOperation() ? 30 : 0);
        int height = debugEnabled
                ? informationHeight + (snapshot.minecraftStructureNbt() ? 224 : 144)
                : informationHeight;
        int x = logicalWidth - width - 12;
        int y = 12;

        poseStack.pushPose();
        poseStack.scale((float) scale, (float) scale, 1.0F);
        graphics.fill(x, y, x + width, y + height, BACKGROUND);
        renderOutline(graphics, x - 1, y - 1, width + 2, height + 2, GLOW);
        renderOutline(graphics, x, y, width, height, BORDER);
        int line = y + 7;
        graphics.drawString(font, Component.literal("BuildEdit Preview"), x + 8, line, TITLE);
        line += 12;
        graphics.drawString(font, Component.literal(info.name()), x + 8, line, TEXT);
        line += 10;
        graphics.drawString(font, Component.literal(info.type()), x + 8, line, TITLE);
        line += 10;
        for (String extraLine : info.extraLines()) {
            graphics.drawString(font, Component.literal(extraLine), x + 8, line, MUTED);
            line += 10;
        }
        if (info.riverOperation()) {
            graphics.drawString(font, Component.literal("Length: " + info.routeLength() + " blocks"), x + 8, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("Avg. width: " + info.averageWidth() + " blocks"), x + 8, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("Max depth: " + info.maxDepth() + " blocks"), x + 8, line, MUTED);
            line += 10;
        }
        graphics.drawString(font, Component.literal("Size: " + info.dimensions()), x + 8, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("Blocks: " + info.blocks()), x + 8, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("Rotation: " + info.rotation()), x + 8, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("Mirror: " + info.mirror()), x + 8, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("Position: " + info.position()), x + 8, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("Status: " + info.status()), x + 8, line, TEXT);
        line += 14;
        graphics.drawString(font, Component.literal(controlLines.get(0)), x + 8, line, TITLE);
        line += 10;
        for (int i = 1; i < controlLines.size(); i++) {
            graphics.drawString(font, Component.literal(controlLines.get(i)), x + 8, line, MUTED);
            line += 10;
        }

        if (debugEnabled) {
            renderDebug(graphics, font, snapshot, x + 8, line + 14);
        }
        poseStack.popPose();
    }

    private static void renderDebug(GuiGraphics graphics, Font font, ClientPreviewState.Snapshot snapshot, int x, int y) {
        PreviewRenderer.DebugInfo debugInfo = PreviewRenderer.debugInfo();
        PreviewPlacementControls.DebugInfo controlDebug = PreviewPlacementControls.debugInfo();
        int line = y;
        graphics.drawString(font, Component.literal("cameraInsideBounds: " + debugInfo.cameraInsideBounds()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("fullAabbVisible: " + debugInfo.fullAabbVisible()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("visibleSections: " + debugInfo.visibleSections()
                + " / " + debugInfo.totalSections()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("cachedSections: " + debugInfo.cachedSections()
                + " / " + debugInfo.totalSections()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("culledSections: " + debugInfo.culledSections()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("previewBlocks: " + debugInfo.previewBlocks()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("geometryRebuilds: " + debugInfo.geometryRebuildCount()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("cacheBuildTime: " + debugInfo.cacheBuildMillis() + " ms"), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("renderedBlockEntities: " + debugInfo.renderedBlockEntities()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("selectedAxis: " + controlDebug.selectedAxisLabel()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("dragStartWorldPos: " + controlDebug.dragStartWorldPosLabel()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("currentOffset: " + controlDebug.currentOffsetLabel()), x, line, MUTED);
        line += 10;
        graphics.drawString(font, Component.literal("snappedOffset: " + controlDebug.snappedOffsetLabel()), x, line, MUTED);
        if (snapshot.minecraftStructureNbt()) {
            line += 13;
            graphics.drawString(font, Component.literal("nbtSize: " + snapshot.nbtSize().getX() + " x "
                    + snapshot.nbtSize().getY() + " x " + snapshot.nbtSize().getZ()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("paletteCount: " + snapshot.paletteCount()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("rawBlockCount: " + snapshot.rawBlockCount()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("nonAirBlockCount: " + snapshot.nonAirBlockCount()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("transformedPreviewBlockCount: " + snapshot.renderBlocks()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("duplicatePreviewBlocks: " + snapshot.duplicatePreviewBlocks()), x, line, MUTED);
            line += 10;
            graphics.drawString(font, Component.literal("skippedInvalidBlocks: " + snapshot.skippedInvalidBlocks()), x, line, MUTED);
        }
    }

    private static void renderOutline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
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

    private static HudInfo hudInfo(ClientPreviewState.Snapshot snapshot, Font font) {
        String sourceName = snapshot.schematicName() == null ? "BuildEdit Operation" : snapshot.schematicName();
        List<String> extraLines = new ArrayList<>();
        String type = sourceType(snapshot, sourceName);
        String name = sourceName;
        boolean riverOperation = snapshot.operationType() == com.smartstreamlabs.buildedit.preview.PreviewOperationType.RIVER;
        if (riverOperation) {
            name = "Terrain-Aware River";
            extraLines.add("Movable placement plan");
        } else if (sourceName.startsWith("forest/")) {
            String[] parts = sourceName.split("/");
            name = "Forest Generator";
            if (parts.length >= 4) {
                extraLines.add("Biome: " + parts[1] + ":" + parts[2]);
                extraLines.add("Seed: " + parts[3]);
            }
        } else if (sourceName.startsWith("terrain/")) {
            name = "Procedural Terrain";
        } else {
            int separator = Math.max(sourceName.lastIndexOf('/'), sourceName.lastIndexOf('\\'));
            if (separator >= 0 && separator + 1 < sourceName.length()) {
                name = sourceName.substring(separator + 1);
            }
        }

        return new HudInfo(
                ellipsize(font, name, PANEL_MAX_WIDTH - 16),
                type,
                snapshot.size().getX() + " x " + snapshot.size().getY() + " x " + snapshot.size().getZ(),
                INTEGER_FORMAT.format(snapshot.expectedBlocks()),
                snapshot.rotation() + " degrees",
                mirrorLabel(snapshot),
                snapshot.anchor().getX() + ", " + snapshot.anchor().getY() + ", " + snapshot.anchor().getZ(),
                snapshot.complete() ? "Ready" : "Preparing...",
                List.copyOf(extraLines), riverOperation, snapshot.routeLength(),
                snapshot.averageWidth(), snapshot.maxDepth());
    }

    private static String sourceType(ClientPreviewState.Snapshot snapshot, String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (snapshot.operationType() == com.smartstreamlabs.buildedit.preview.PreviewOperationType.RIVER) {
            return "RIVER";
        }
        if (name.startsWith("forest/")) {
            return "FOREST";
        }
        if (name.startsWith("terrain/")) {
            return "PROCEDURAL";
        }
        if (snapshot.minecraftStructureNbt()) {
            return "STRUCTURE";
        }
        if (lower.endsWith(".litematic")) {
            return "LITEMATIC";
        }
        if (lower.endsWith(".nbt")) {
            return "NBT";
        }
        return "SCHEMATIC";
    }

    private static String mirrorLabel(ClientPreviewState.Snapshot snapshot) {
        if (snapshot.mirrorX() && snapshot.mirrorZ()) {
            return "X + Z";
        }
        if (snapshot.mirrorX()) {
            return "X";
        }
        return snapshot.mirrorZ() ? "Z" : "None";
    }

    private static int panelWidth(Font font, HudInfo info) {
        int widest = font.width("BuildEdit Preview");
        for (String value : info.lines()) {
            widest = Math.max(widest, font.width(value));
        }
        return Math.min(PANEL_MAX_WIDTH, Math.max(180, widest + 16));
    }

    private static String ellipsize(Font font, String value, int maximumWidth) {
        if (font.width(value) <= maximumWidth) {
            return value;
        }
        return font.plainSubstrByWidth(value, Math.max(0, maximumWidth - font.width("..."))) + "...";
    }

    private record HudInfo(String name, String type, String dimensions, String blocks, String rotation, String mirror,
                           String position, String status, List<String> extraLines, boolean riverOperation,
                           int routeLength, int averageWidth, int maxDepth) {
        private List<String> lines() {
            List<String> lines = new ArrayList<>();
            lines.add(name);
            lines.add(type);
            lines.addAll(extraLines);
            if (riverOperation) {
                lines.add("Length: " + routeLength + " blocks");
                lines.add("Avg. width: " + averageWidth + " blocks");
                lines.add("Max depth: " + maxDepth + " blocks");
            }
            lines.add("Size: " + dimensions);
            lines.add("Blocks: " + blocks);
            lines.add("Rotation: " + rotation);
            lines.add("Mirror: " + mirror);
            lines.add("Position: " + position);
            lines.add("Status: " + status);
            lines.addAll(CONTROL_LINES);
            return lines;
        }
    }
}

