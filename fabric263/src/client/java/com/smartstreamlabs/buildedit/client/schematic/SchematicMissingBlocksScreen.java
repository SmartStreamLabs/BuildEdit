package com.smartstreamlabs.buildedit.client.schematic;

import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.SchematicMissingBlocksPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.text.NumberFormat;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Explicit, fail-closed decision screen shown before any preview is created. */
public final class SchematicMissingBlocksScreen extends Screen {
    private static final NumberFormat NUMBERS = NumberFormat.getIntegerInstance(Locale.US);
    private static final int PANEL = 0xF5111A20;
    private static final int BORDER = 0xFF31C9D6;
    private static final int ROW = 0xC419282F;
    private static final int TEXT = 0xFFE7F0F2;
    private static final int MUTED = 0xFFAAB8BC;
    private static final int WARNING = 0xFFFFB64C;
    private final SchematicMissingBlocksPayload payload;
    private final List<SchematicMissingBlocksPayload.Entry> entries;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private int listTop;
    private int listHeight;
    private int scroll;
    private boolean decided;

    private SchematicMissingBlocksScreen(SchematicMissingBlocksPayload payload) {
        super(Component.literal("Missing schematic blocks"));
        this.payload = payload;
        this.entries = payload.entries().stream()
                .sorted(Comparator.comparingLong(SchematicMissingBlocksPayload.Entry::positions).reversed()
                        .thenComparing(SchematicMissingBlocksPayload.Entry::blockId))
                .toList();
    }

    public static void open(SchematicMissingBlocksPayload payload) {
        Minecraft.getInstance().gui.setScreen(new SchematicMissingBlocksScreen(payload));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 24, 500);
        panelHeight = Math.min(height - 24, 330);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        listTop = top + 83;
        listHeight = panelHeight - 130;
        int buttonWidth = Math.min(150, (panelWidth - 42) / 2);
        int buttonsY = top + panelHeight - 31;
        addRenderableWidget(Button.builder(Component.literal("Delete blocks — Yes"), ignored -> decide(true))
                .bounds(left + 14, buttonsY, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.literal("No — Keep blocks"), ignored -> decide(false))
                .bounds(left + panelWidth - 14 - buttonWidth, buttonsY, buttonWidth, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        
        graphics.fill(left, top, left + panelWidth, top + panelHeight, PANEL);
        outline(graphics, left, top, panelWidth, panelHeight, BORDER);
        graphics.fill(left, top, left + 3, top + panelHeight, BORDER);
        graphics.text(font, "BuildEdit — Missing blocks", left + 14, top + 11, WARNING, false);
        graphics.text(font, compact(payload.schematicName(), 58), left + 14, top + 25, TEXT, false);
        long positions = entries.stream().mapToLong(SchematicMissingBlocksPayload.Entry::positions).sum();
        graphics.text(font, entries.size() + " unavailable block IDs across " + NUMBERS.format(positions)
                + " positions", left + 14, top + 39, MUTED, false);
        graphics.text(font, "Yes skips only these schematic positions; it never places air there.",
                left + 14, top + 53, TEXT, false);
        graphics.text(font, "No, Escape, closing, or disconnecting cancels the load.",
                left + 14, top + 65, MUTED, false);

        int visible = Math.max(1, listHeight / 22);
        int end = Math.min(entries.size(), scroll + visible);
        for (int index = scroll; index < end; index++) {
            int y = listTop + (index - scroll) * 22;
            graphics.fill(left + 14, y, left + panelWidth - 20, y + 20, ROW);
            SchematicMissingBlocksPayload.Entry entry = entries.get(index);
            graphics.text(font, compact(entry.blockId(), 55), left + 20, y + 6, TEXT, false);
            String count = NUMBERS.format(entry.positions());
            graphics.text(font, count, left + panelWidth - 28 - font.width(count), y + 6, WARNING, false);
        }
        renderScrollbar(graphics, visible);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double amount) {
        int visible = Math.max(1, listHeight / 22);
        scroll = Mth.clamp(scroll - (int) Math.signum(amount) * 2, 0, Math.max(0, entries.size() - visible));
        return true;
    }

    @Override
    public void onClose() {
        decide(false);
    }

    private void decide(boolean deleteBlocks) {
        if (decided) return;
        decided = true;
        BuildEditNetworking.sendMissingBlockChoice(payload.requestId(), deleteBlocks);
        Minecraft.getInstance().gui.setScreen(null);
    }

    private void renderScrollbar(GuiGraphicsExtractor graphics, int visible) {
        int x = left + panelWidth - 18;
        graphics.fill(x, listTop, x + 4, listTop + listHeight, 0xFF080D10);
        int max = Math.max(0, entries.size() - visible);
        int thumb = max == 0 ? listHeight : Math.max(16, listHeight * visible / entries.size());
        int y = listTop + (max == 0 ? 0 : (listHeight - thumb) * scroll / max);
        graphics.fill(x, y, x + 4, y + thumb, BORDER);
    }

    private static String compact(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 3) + "...";
    }

    private static void outline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }
}
