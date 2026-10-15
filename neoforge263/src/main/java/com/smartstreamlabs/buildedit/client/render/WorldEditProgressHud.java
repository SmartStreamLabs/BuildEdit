package com.smartstreamlabs.buildedit.client.render;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.network.WorldEditProgressPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Finished BuildEdit status cards for real preview-transfer and placement progress. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class WorldEditProgressHud {
    private static final long STALE_AFTER_NANOS = 3_000_000_000L;
    private static final long TERMINAL_AFTER_NANOS = 1_650_000_000L;
    private static final int CARD_HEIGHT = 78;
    private static final int CARD_GAP = 6;
    private static final int MAX_VISIBLE = 3;
    private static final int BACKGROUND = 0xF0181D21;
    private static final int INNER_BACKGROUND = 0xFF20262B;
    private static final int BORDER_DARK = 0xFF080A0C;
    private static final int BORDER_METAL = 0xFF53616A;
    private static final int CYAN = 0xFF58C7D4;
    private static final int PREVIEW = 0xFF4FB9C8;
    private static final int PREVIEW_LIGHT = 0xFF75D5DE;
    private static final int BUILD = 0xFFBE792E;
    private static final int BUILD_LIGHT = 0xFFD89B4E;
    private static final int COMPLETE = 0xFF4FA66A;
    private static final int COMPLETE_LIGHT = 0xFF71C58A;
    private static final int FAILED = 0xFFC84E4E;
    private static final int FAILED_LIGHT = 0xFFE16C67;
    private static final int TRACK = 0xFF0B0E10;
    private static final int TRACK_INNER = 0xFF2A3034;
    private static final int TEXT = 0xFFF0F3F4;
    private static final int MUTED = 0xFFADB7BC;
    private static final NumberFormat COUNTS = NumberFormat.getIntegerInstance(Locale.US);
    private static final Map<UUID, Progress> ACTIVE = new LinkedHashMap<>();
    private static UUID previewId;
    private static long previewCompletedAt;
    private static double previewDisplayed;
    private static long lastFrameNanos;

    private WorldEditProgressHud() {
    }

    public static synchronized void update(WorldEditProgressPayload payload) {
        long now = System.nanoTime();
        if (payload.clearsAll()) {
            ACTIVE.clear();
            return;
        }
        Progress current = ACTIVE.get(payload.operationId());
        if (payload.outcome() == WorldEditProgressPayload.CLEAR) {
            ACTIVE.remove(payload.operationId());
            return;
        }
        if (payload.outcome() == WorldEditProgressPayload.COMPLETED
                || payload.outcome() == WorldEditProgressPayload.FAILED) {
            if (current != null) {
                current.status = payload.outcome() == WorldEditProgressPayload.FAILED
                        ? Status.FAILED : Status.COMPLETE;
                if (current.status == Status.COMPLETE) current.applied = current.total;
                current.updatedAt = now;
                current.terminalAt = now;
            }
            return;
        }

        Phase phase = phase(payload.command());
        String name = operationName(payload.command(), phase);
        if (current == null) {
            current = new Progress(payload.operationId(), phase, name, payload.applied(), payload.total(),
                    payload.paused() ? Status.PAUSED : Status.ACTIVE, now);
            current.displayed = fraction(payload.applied(), payload.total());
            ACTIVE.put(payload.operationId(), current);
        } else {
            current.phase = phase;
            current.name = name;
            current.applied = payload.applied();
            current.total = payload.total();
            current.status = payload.paused() ? Status.PAUSED : Status.ACTIVE;
            current.updatedAt = now;
            current.terminalAt = 0L;
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.hud.isHidden() || minecraft.gui.screen() != null) return;

        long now = System.nanoTime();
        double elapsedSeconds = lastFrameNanos == 0L ? 0.05D
                : Math.min(0.10D, (now - lastFrameNanos) / 1_000_000_000.0D);
        lastFrameNanos = now;
        List<Progress> cards = cards(now, elapsedSeconds);
        if (cards.isEmpty()) return;

        GuiGraphicsExtractor graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        // Keep the card at roughly the same physical size at GUI scales 2, 3 and 4. Rendering
        // directly in GUI units made the old 252-wide card almost 1,000 screen pixels wide.
        double cardScale = Math.min(1.0D, 1.75D / minecraft.getWindow().getGuiScale());
        int screenWidth = (int) Math.floor(minecraft.getWindow().getGuiScaledWidth() / cardScale);
        int screenHeight = (int) Math.floor(minecraft.getWindow().getGuiScaledHeight() / cardScale);
        int width = Math.max(196, Math.min(232, screenWidth - 20));
        boolean sidebar = minecraft.level != null && minecraft.level.getScoreboard()
                .getDisplayObjective(DisplaySlot.SIDEBAR) != null;
        int x = Math.max(8, screenWidth - width - 10);
        int firstY = sidebar ? 8 : Math.max(8, screenHeight - 46 - CARD_HEIGHT);

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale((float) cardScale, (float) cardScale);
        try {
            int visible = Math.min(MAX_VISIBLE, cards.size());
            for (int index = 0; index < visible; index++) {
                int y = sidebar ? firstY + index * (CARD_HEIGHT + CARD_GAP)
                        : firstY - index * (CARD_HEIGHT + CARD_GAP);
                if (y < 4 || y + CARD_HEIGHT > screenHeight - 4) break;
                renderCard(graphics, font, cards.get(index), x, y, width);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static synchronized List<Progress> cards(long now, double elapsedSeconds) {
        ACTIVE.values().removeIf(progress -> progress.terminalAt > 0L
                ? now - progress.terminalAt > TERMINAL_AFTER_NANOS
                : now - progress.updatedAt > STALE_AFTER_NANOS);
        double smoothing = 1.0D - Math.exp(-elapsedSeconds * 12.0D);
        for (Progress progress : ACTIVE.values()) {
            double target = progress.status == Status.COMPLETE ? 1.0D : fraction(progress.applied, progress.total);
            progress.displayed += (target - progress.displayed) * smoothing;
            if (Math.abs(target - progress.displayed) < 0.001D) progress.displayed = target;
        }

        List<Progress> result = new ArrayList<>(ACTIVE.values());
        Progress preview = previewProgress(now, smoothing);
        if (preview != null) result.add(preview);
        result.sort(Comparator.comparingLong((Progress value) -> value.updatedAt).reversed());
        return result;
    }

    private static Progress previewProgress(long now, double smoothing) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            previewId = null;
            previewCompletedAt = 0L;
            previewDisplayed = 0.0D;
            return null;
        }
        int total = Math.max(0, snapshot.renderBlocks());
        int received = Math.min(total, snapshot.blocks().size());
        if (!snapshot.previewId().equals(previewId)) {
            previewId = snapshot.previewId();
            previewCompletedAt = 0L;
            previewDisplayed = snapshot.complete() ? 1.0D : 0.0D;
        }
        Status status = Status.ACTIVE;
        if (snapshot.complete()) {
            if (previewCompletedAt == 0L) previewCompletedAt = now;
            if (now - previewCompletedAt > TERMINAL_AFTER_NANOS) return null;
            status = Status.COMPLETE;
            received = total;
        }
        double target = fraction(received, total);
        previewDisplayed += (target - previewDisplayed) * smoothing;
        if (status == Status.COMPLETE && Math.abs(1.0D - previewDisplayed) < 0.001D) previewDisplayed = 1.0D;
        Progress progress = new Progress(snapshot.previewId(), Phase.PREVIEW, cleanName(snapshot.schematicName()),
                received, total, status, now);
        progress.displayed = previewDisplayed;
        progress.terminalAt = previewCompletedAt;
        return progress;
    }

    private static void renderCard(GuiGraphicsExtractor graphics, Font font, Progress progress, int x, int y, int width) {
        panel(graphics, x, y, width, CARD_HEIGHT);
        graphics.fill(x + 2, y + 2, x + 5, y + CARD_HEIGHT - 2, CYAN);

        graphics.text(font, Component.literal("BuildEdit"), x + 11, y + 7, TEXT, false);
        Component action = action(progress);
        int actionColor = progress.status == Status.FAILED ? FAILED
                : progress.status == Status.COMPLETE ? COMPLETE_LIGHT : MUTED;
        graphics.text(font, action, x + 11, y + 19, actionColor, false);

        String name = abbreviate(font, progress.name, width - 22);
        graphics.text(font, Component.literal(name), x + 11, y + 31, TEXT, false);

        String percent = Math.round(fraction(progress.applied, progress.total) * 100.0D) + "%";
        int percentWidth = font.width(percent);
        int barX = x + 11;
        int barY = y + 47;
        int barWidth = Math.max(40, width - 30 - percentWidth);
        renderBar(graphics, progress, barX, barY, barWidth, 9);
        graphics.text(font, Component.literal(percent), x + width - 10 - percentWidth, barY, TEXT, false);

        String counts = COUNTS.format(progress.applied) + " / " + COUNTS.format(progress.total);
        graphics.text(font, Component.literal(counts), x + 11, y + 63, MUTED, false);
        if (progress.status == Status.PAUSED) {
            Component paused = Component.translatable("buildedit.progress.status.paused");
            graphics.text(font, paused, x + width - 10 - font.width(paused), y + 63,
                    BUILD_LIGHT, false);
        }
    }

    private static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        graphics.fill(x + 2, y, x + width - 2, y + height, BACKGROUND);
        graphics.fill(x, y + 2, x + width, y + height - 2, BACKGROUND);
        graphics.fill(x + 2, y, x + width - 2, y + 1, BORDER_METAL);
        graphics.fill(x + 2, y + height - 1, x + width - 2, y + height, BORDER_DARK);
        graphics.fill(x, y + 2, x + 1, y + height - 2, BORDER_METAL);
        graphics.fill(x + width - 1, y + 2, x + width, y + height - 2, BORDER_DARK);
        graphics.fill(x + 6, y + 3, x + width - 3, y + 4, INNER_BACKGROUND);
    }

    private static void renderBar(GuiGraphicsExtractor graphics, Progress progress, int x, int y, int width, int height) {
        graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, BORDER_DARK);
        graphics.fill(x, y, x + width, y + height, BORDER_METAL);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, TRACK);
        graphics.fill(x + 2, y + 3, x + width - 2, y + height - 2, TRACK_INNER);
        int innerWidth = Math.max(0, width - 4);
        int fill = (int) Math.round(innerWidth * Math.max(0.0D, Math.min(1.0D, progress.displayed)));
        if (fill <= 0) return;
        int dark = darkColor(progress);
        int light = lightColor(progress);
        graphics.fill(x + 2, y + 2, x + 2 + fill, y + height - 2, dark);
        graphics.fill(x + 2, y + 2, x + 2 + fill, y + 4, light);
        graphics.fill(x + 2, y + height - 3, x + 2 + fill, y + height - 2, shade(dark, 0.68D));
    }

    private static Component action(Progress progress) {
        if (progress.status == Status.FAILED) return Component.translatable("buildedit.progress.status.failed");
        if (progress.status == Status.COMPLETE) return Component.translatable("buildedit.progress.status.complete");
        return Component.translatable(progress.phase == Phase.PREVIEW ? "buildedit.progress.action.preview"
                : progress.phase == Phase.PLACEMENT ? "buildedit.progress.action.placement"
                : "buildedit.progress.action.world_edit");
    }

    private static int darkColor(Progress progress) {
        if (progress.status == Status.FAILED) return FAILED;
        if (progress.status == Status.COMPLETE) return COMPLETE;
        return progress.phase == Phase.PREVIEW ? PREVIEW : BUILD;
    }

    private static int lightColor(Progress progress) {
        if (progress.status == Status.FAILED) return FAILED_LIGHT;
        if (progress.status == Status.COMPLETE) return COMPLETE_LIGHT;
        return progress.phase == Phase.PREVIEW ? PREVIEW_LIGHT : BUILD_LIGHT;
    }

    private static Phase phase(String command) {
        String lower = command.toLowerCase(Locale.ROOT);
        if (lower.startsWith("placing ") || lower.startsWith("paused ")) return Phase.PLACEMENT;
        return Phase.WORLD_EDIT;
    }

    private static String operationName(String command, Phase phase) {
        if (phase == Phase.PLACEMENT) {
            int separator = command.indexOf(' ');
            return cleanName(separator >= 0 ? command.substring(separator + 1) : command);
        }
        return cleanName(command);
    }

    private static String cleanName(String name) {
        if (name == null || name.isBlank()) return Component.translatable("buildedit.progress.operation.default").getString();
        int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return separator >= 0 && separator + 1 < name.length() ? name.substring(separator + 1) : name;
    }

    private static String abbreviate(Font font, String text, int maximumWidth) {
        if (font.width(text) <= maximumWidth) return text;
        String ellipsis = "...";
        return font.plainSubstrByWidth(text, Math.max(0, maximumWidth - font.width(ellipsis))) + ellipsis;
    }

    private static double fraction(int applied, int total) {
        return total <= 0 ? 1.0D : Math.max(0.0D, Math.min(1.0D, applied / (double) total));
    }

    private static int shade(int color, double factor) {
        int red = (int) (((color >>> 16) & 0xFF) * factor);
        int green = (int) (((color >>> 8) & 0xFF) * factor);
        int blue = (int) ((color & 0xFF) * factor);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    private enum Phase { PREVIEW, PLACEMENT, WORLD_EDIT }
    private enum Status { ACTIVE, PAUSED, COMPLETE, FAILED }

    private static final class Progress {
        private final UUID id;
        private Phase phase;
        private String name;
        private int applied;
        private int total;
        private Status status;
        private long updatedAt;
        private long terminalAt;
        private double displayed;

        private Progress(UUID id, Phase phase, String name, int applied, int total, Status status, long updatedAt) {
            this.id = id;
            this.phase = phase;
            this.name = name;
            this.applied = applied;
            this.total = total;
            this.status = status;
            this.updatedAt = updatedAt;
        }
    }
}
