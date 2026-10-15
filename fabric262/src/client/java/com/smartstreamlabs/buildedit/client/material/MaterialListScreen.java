package com.smartstreamlabs.buildedit.client.material;

import com.smartstreamlabs.buildedit.network.MaterialListPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Standalone, virtualized material overview opened only by //buildedit materials. */
public final class MaterialListScreen extends Screen {
    private static final int BACKGROUND = 0xF2070D11;
    private static final int PANEL = 0xF5111A20;
    private static final int ROW = 0xB51A272E;
    private static final int ROW_ALT = 0xB5152228;
    private static final int BORDER = 0xFF31C9D6;
    private static final int TITLE = 0xFF82F5FB;
    private static final int TEXT = 0xFFE7F0F2;
    private static final int MUTED = 0xFF9BAEB4;
    private static final int COUNT = 0xFFFFC466;
    private static final int ROW_HEIGHT = 24;
    private static final NumberFormat NUMBERS = NumberFormat.getIntegerInstance(Locale.US);

    private final MaterialListPayload payload;
    private final List<Entry> allEntries = new ArrayList<>();
    private final List<Entry> filtered = new ArrayList<>();
    private EditBox search;
    private String lastQuery = "";
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int listTop;
    private int listHeight;
    private int visibleRows;
    private int scrollRow;
    private boolean draggingScrollbar;
    private boolean suppressSuperBackground;

    public MaterialListScreen(MaterialListPayload payload) {
        super(Component.literal("BuildEdit Materials"));
        this.payload = payload;
        for (MaterialListPayload.Entry wireEntry : payload.entries()) {
            Block block = BuiltInRegistries.BLOCK.getValue(wireEntry.blockId());
            ItemStack stack = new ItemStack(block);
            String displayName = stack.isEmpty() ? block.getName().getString() : stack.getHoverName().getString();
            allEntries.add(new Entry(wireEntry.blockId(), stack, displayName, wireEntry.count()));
        }
        allEntries.sort(Comparator.comparingLong(Entry::count).reversed()
                .thenComparing(Entry::displayName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.id().toString()));
        filtered.addAll(allEntries);
    }

    public static void open(MaterialListPayload payload) {
        Minecraft.getInstance().gui.setScreen(new MaterialListScreen(payload));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 20, 460);
        panelHeight = Math.min(height - 20, 330);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        listTop = panelTop + 68;
        listHeight = panelHeight - 104;
        visibleRows = Math.max(3, listHeight / ROW_HEIGHT);
        search = new EditBox(font, panelLeft + 14, panelTop + 42, panelWidth - 28, 18,
                Component.literal("Search materials"));
        search.setHint(Component.literal("Search by block name or ID..."));
        search.setMaxLength(128);
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.literal("Close"), ignored -> onClose())
                .bounds(panelLeft + panelWidth - 86, panelTop + panelHeight - 27, 72, 18).build());
    }

    @Override
    public void tick() {
        super.tick();
        String query = search.getValue();
        if (!query.equals(lastQuery)) {
            applyFilter(query);
            scrollRow = 0;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, PANEL);
        outline(graphics, panelLeft, panelTop, panelWidth, panelHeight, BORDER);
        graphics.fill(panelLeft, panelTop, panelLeft + 3, panelTop + panelHeight, BORDER);
        graphics.text(font, "BuildEdit Materials", panelLeft + 14, panelTop + 10, TITLE, false);
        graphics.text(font, compactName(payload.schematicName(), 48), panelLeft + 14, panelTop + 23, TEXT, false);
        String summary = NUMBERS.format(payload.totalNonAir()) + " non-air blocks  |  "
                + NUMBERS.format(allEntries.size()) + " material types";
        graphics.text(font, summary, panelLeft + 14, panelTop + 32, MUTED, false);
        suppressSuperBackground = true;
        try {
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        } finally {
            suppressSuperBackground = false;
        }
        renderRows(graphics, mouseX, mouseY);
        graphics.text(font, NUMBERS.format(filtered.size()) + " shown", panelLeft + 14,
                panelTop + panelHeight - 22, MUTED, false);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (!suppressSuperBackground) {
            
        }
    }

    private void renderRows(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int first = scrollRow;
        int end = Math.min(filtered.size(), first + visibleRows);
        for (int index = first; index < end; index++) {
            Entry entry = filtered.get(index);
            int row = index - first;
            int y = listTop + row * ROW_HEIGHT;
            graphics.fill(panelLeft + 14, y, panelLeft + panelWidth - 24, y + ROW_HEIGHT - 2,
                    (row & 1) == 0 ? ROW : ROW_ALT);
            graphics.item(entry.stack(), panelLeft + 18, y + 3);
            graphics.text(font, compactName(entry.displayName(), 38), panelLeft + 40, y + 4, TEXT, false);
            graphics.text(font, entry.id().toString(), panelLeft + 40, y + 13, MUTED, false);
            String count = NUMBERS.format(entry.count());
            graphics.text(font, count, panelLeft + panelWidth - 32 - font.width(count), y + 7, COUNT, false);
        }
        renderScrollbar(graphics);
        if (filtered.isEmpty()) {
            graphics.centeredText(font, "No matching materials", panelLeft + panelWidth / 2,
                    listTop + listHeight / 2, MUTED);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double amount) {
        if (mouseY >= listTop && mouseY < listTop + listHeight) {
            scrollRow = Mth.clamp(scrollRow - (int) Math.signum(amount) * 2, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, amount);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(); double mouseY = event.y(); int button = event.button();
        if (button == 0 && inScrollbar(mouseX, mouseY)) {
            draggingScrollbar = true;
            setScroll(mouseY);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x(); double mouseY = event.y(); int button = event.button();
        if (draggingScrollbar && button == 0) {
            setScroll(mouseY);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        double mouseX = event.x(); double mouseY = event.y(); int button = event.button();
        if (button == 0 && draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if (event.hasControlDown() && keyCode == 70) {
            search.setFocused(true);
            setFocused(search);
            return true;
        }
        return super.keyPressed(event);
    }

    private void applyFilter(String raw) {
        lastQuery = raw;
        String query = raw.trim().toLowerCase(Locale.ROOT);
        filtered.clear();
        for (Entry entry : allEntries) {
            if (query.isEmpty() || entry.displayName().toLowerCase(Locale.ROOT).contains(query)
                    || entry.id().toString().contains(query)) filtered.add(entry);
        }
    }

    private void renderScrollbar(GuiGraphicsExtractor graphics) {
        int x = panelLeft + panelWidth - 20;
        graphics.fill(x, listTop, x + 5, listTop + listHeight, 0xFF0A1115);
        int max = maxScroll();
        int thumb = max == 0 ? listHeight : Math.max(18, listHeight * visibleRows / Math.max(1, filtered.size()));
        int travel = listHeight - thumb;
        int y = listTop + (max == 0 ? 0 : travel * scrollRow / max);
        graphics.fill(x, y, x + 5, y + thumb, BORDER);
    }

    private boolean inScrollbar(double mouseX, double mouseY) {
        int x = panelLeft + panelWidth - 22;
        return mouseX >= x && mouseX <= x + 9 && mouseY >= listTop && mouseY <= listTop + listHeight;
    }

    private void setScroll(double mouseY) {
        double fraction = Mth.clamp((mouseY - listTop) / Math.max(1.0D, listHeight), 0.0D, 1.0D);
        scrollRow = (int) Math.round(fraction * maxScroll());
    }

    private int maxScroll() {
        return Math.max(0, filtered.size() - visibleRows);
    }

    private static String compactName(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, Math.max(1, max - 3)) + "...";
    }

    private static void outline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private record Entry(Identifier id, ItemStack stack, String displayName, long count) {
    }
}
