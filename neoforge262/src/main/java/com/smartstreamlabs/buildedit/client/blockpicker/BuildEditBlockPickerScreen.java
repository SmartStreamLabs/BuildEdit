package com.smartstreamlabs.buildedit.client.blockpicker;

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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A reusable, registry-backed material picker for BuildEdit settings screens.
 * Entries are cached once per open screen; searches operate only on that cache.
 */
public final class BuildEditBlockPickerScreen extends Screen {
    private static final int BACKGROUND = 0xEF081217;
    private static final int PANEL = 0xF20A171D;
    private static final int BORDER = 0xFF16D9E7;
    private static final int TITLE = 0xFF8CFBFF;
    private static final int TEXT = 0xFFE1FBFE;
    private static final int MUTED = 0xFF8CBFC5;
    private static final int CELL_SIZE = 22;

    private final Screen parent;
    private final BlockPickerContext context;
    private final Consumer<Identifier> onSelected;
    private final Identifier currentId;
    private final List<BlockEntry> entries = new ArrayList<>();
    private final List<BlockEntry> filteredEntries = new ArrayList<>();

    private EditBox searchBox;
    private Button selectButton;
    private Identifier selectedId;
    private String lastSearch = "";
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int gridLeft;
    private int gridTop;
    private int gridWidth;
    private int gridHeight;
    private int columns;
    private int visibleRows;
    private int scrollRow;
    private boolean draggingScrollbar;

    public BuildEditBlockPickerScreen(Screen parent, BlockPickerContext context, Identifier currentId,
                                      Consumer<Identifier> onSelected) {
        super(Component.literal("BuildEdit - Select Block"));
        this.parent = parent;
        this.context = context;
        this.currentId = currentId;
        this.selectedId = currentId;
        this.onSelected = onSelected;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 12, 302);
        panelHeight = Math.min(height - 12, 260);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        gridLeft = panelLeft + 12;
        gridTop = panelTop + 44;
        gridWidth = panelWidth - 34;
        gridHeight = Math.max(88, panelHeight - 105);
        columns = Mth.clamp(gridWidth / CELL_SIZE, 9, 12);
        visibleRows = Math.max(4, gridHeight / CELL_SIZE);

        if (entries.isEmpty()) {
            buildEntries();
            applyFilter("");
        }

        searchBox = new EditBox(font, panelLeft + 12, panelTop + 24, panelWidth - 24, 16,
                Component.literal("Search blocks..."));
        searchBox.setHint(Component.literal("Search blocks..."));
        searchBox.setMaxLength(128);
        addRenderableWidget(searchBox);
        setInitialScroll();

        selectButton = addRenderableWidget(Button.builder(Component.literal("Select"), ignored -> chooseSelected())
                .bounds(panelLeft + 12, panelTop + panelHeight - 25, 116, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), ignored -> onClose())
                .bounds(panelLeft + panelWidth - 128, panelTop + panelHeight - 25, 116, 18).build());
        updateSelectionButton();
    }

    @Override
    public void tick() {
        super.tick();
        String search = searchBox.getValue();
        if (!search.equals(lastSearch)) {
            applyFilter(search);
            scrollRow = 0;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, PANEL);
        outline(graphics, panelLeft, panelTop, panelWidth, panelHeight, BORDER);
        graphics.text(font, "BuildEdit - " + context.title(), panelLeft + 12, panelTop + 9, TITLE, false);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        renderGrid(graphics, mouseX, mouseY);
        renderSelected(graphics);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(); double mouseY = event.y(); int button = event.button();
        if (button == 0 && inScrollbar(mouseX, mouseY)) {
            draggingScrollbar = true;
            setScrollFromMouse(mouseY);
            return true;
        }

        if (button == 0 && mouseX >= gridLeft && mouseX < gridLeft + gridWidth
                && mouseY >= gridTop && mouseY < gridTop + gridHeight) {
            int column = (int) (mouseX - gridLeft) / CELL_SIZE;
            int row = (int) (mouseY - gridTop) / CELL_SIZE;
            int index = (scrollRow + row) * columns + column;
            if (index >= 0 && index < filteredEntries.size()) {
                selectedId = filteredEntries.get(index).id();
                updateSelectionButton();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x(); double mouseY = event.y(); int button = event.button();
        if (draggingScrollbar && button == 0) {
            setScrollFromMouse(mouseY);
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
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double scrollAmount) {
        if (mouseX >= gridLeft && mouseX < gridLeft + gridWidth + 12
                && mouseY >= gridTop && mouseY < gridTop + gridHeight) {
            scrollRow = Mth.clamp(scrollRow - (int) Math.signum(scrollAmount), 0, maxScrollRow());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, scrollAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if (event.hasControlDown() && keyCode == 70) {
            searchBox.setFocused(true);
            setFocused(searchBox);
            return true;
        }
        if (keyCode == 256) {
            onClose();
            return true;
        }
        if ((keyCode == 257 || keyCode == 335) && selectedId != null) {
            chooseSelected();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    private void buildEntries() {
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            Block block = BuiltInRegistries.BLOCK.getValue(id);
            if (!context.allows(block)) {
                continue;
            }
            ItemStack stack = new ItemStack(block);
            String name = stack.getHoverName().getString();
            entries.add(new BlockEntry(id, stack, name, name.toLowerCase(Locale.ROOT)));
        }
        entries.sort(Comparator.comparing(BlockEntry::displayName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.id().toString()));
    }

    private void applyFilter(String search) {
        lastSearch = search;
        String query = search.trim().toLowerCase(Locale.ROOT);
        filteredEntries.clear();
        for (BlockEntry entry : entries) {
            String id = entry.id().toString();
            if (query.isEmpty() || entry.lowercaseDisplayName().contains(query)
                    || id.contains(query)
                    || entry.id().getNamespace().contains(query)
                    || entry.id().getPath().contains(query)) {
                filteredEntries.add(entry);
            }
        }
    }

    private void renderGrid(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        graphics.fill(gridLeft - 1, gridTop - 1, gridLeft + gridWidth + 1, gridTop + gridHeight + 1, 0xFF23464B);
        graphics.fill(gridLeft, gridTop, gridLeft + gridWidth, gridTop + gridHeight, BACKGROUND);

        int firstIndex = scrollRow * columns;
        int visibleCount = Math.min(filteredEntries.size() - firstIndex, visibleRows * columns);
        BlockEntry hovered = null;
        for (int visibleIndex = 0; visibleIndex < visibleCount; visibleIndex++) {
            int index = firstIndex + visibleIndex;
            int column = visibleIndex % columns;
            int row = visibleIndex / columns;
            int x = gridLeft + column * CELL_SIZE;
            int y = gridTop + row * CELL_SIZE;
            BlockEntry entry = filteredEntries.get(index);
            boolean selected = entry.id().equals(selectedId);
            boolean isHovered = mouseX >= x && mouseX < x + CELL_SIZE && mouseY >= y && mouseY < y + CELL_SIZE;
            if (selected) {
                outline(graphics, x, y, CELL_SIZE, CELL_SIZE, BORDER);
            } else if (isHovered) {
                outline(graphics, x, y, CELL_SIZE, CELL_SIZE, 0xFF93EEF4);
            }
            graphics.item(entry.stack(), x + 3, y + 3);
            if (isHovered) {
                hovered = entry;
            }
        }

        renderScrollbar(graphics);
        if (filteredEntries.isEmpty()) {
            graphics.centeredText(font, "No matching blocks", gridLeft + gridWidth / 2,
                    gridTop + gridHeight / 2 - 4, MUTED);
        }
        if (hovered != null) {
            graphics.setTooltipForNextFrame(font, List.of(Component.literal(hovered.displayName()).getVisualOrderText(),
                    Component.literal(hovered.id().toString()).withStyle(net.minecraft.ChatFormatting.GRAY)
                            .getVisualOrderText(),
                    Component.literal(hovered.id().getNamespace()).withStyle(net.minecraft.ChatFormatting.DARK_GRAY)
                            .getVisualOrderText()), mouseX, mouseY);
        }
    }

    private void renderScrollbar(GuiGraphicsExtractor graphics) {
        int x = gridLeft + gridWidth + 5;
        graphics.fill(x, gridTop, x + 5, gridTop + gridHeight, 0xFF18343A);
        int totalRows = totalRows();
        if (totalRows <= visibleRows) {
            graphics.fill(x, gridTop, x + 5, gridTop + gridHeight, 0xFF347981);
            return;
        }
        int thumbHeight = Math.max(14, gridHeight * visibleRows / totalRows);
        int travel = gridHeight - thumbHeight;
        int thumbY = gridTop + Math.round((float) travel * scrollRow / maxScrollRow());
        graphics.fill(x, thumbY, x + 5, thumbY + thumbHeight, BORDER);
    }

    private void renderSelected(GuiGraphicsExtractor graphics) {
        BlockEntry selected = entryById(selectedId);
        String label = selected == null ? "Select a block" : selected.displayName();
        int y = panelTop + panelHeight - 42;
        graphics.text(font, "Selected:", panelLeft + 12, y, MUTED, false);
        if (selected != null) {
            graphics.item(selected.stack(), panelLeft + 66, y - 3);
        }
        graphics.text(font, ellipsize(label, panelWidth - 96), panelLeft + 86, y + 2, TEXT, false);
    }

    private void setInitialScroll() {
        int index = indexOf(selectedId);
        if (index >= 0) {
            scrollRow = Mth.clamp(index / columns - visibleRows / 2, 0, maxScrollRow());
        }
    }

    private void setScrollFromMouse(double mouseY) {
        int totalRows = totalRows();
        if (totalRows <= visibleRows) {
            scrollRow = 0;
            return;
        }
        int thumbHeight = Math.max(14, gridHeight * visibleRows / totalRows);
        int travel = gridHeight - thumbHeight;
        float position = Mth.clamp(((float) mouseY - gridTop - thumbHeight / 2.0F) / travel, 0.0F, 1.0F);
        scrollRow = Math.round(position * maxScrollRow());
    }

    private boolean inScrollbar(double mouseX, double mouseY) {
        return mouseX >= gridLeft + gridWidth + 3 && mouseX < gridLeft + gridWidth + 13
                && mouseY >= gridTop && mouseY < gridTop + gridHeight;
    }

    private int totalRows() {
        return (filteredEntries.size() + columns - 1) / columns;
    }

    private int maxScrollRow() {
        return Math.max(0, totalRows() - visibleRows);
    }

    private int indexOf(Identifier id) {
        if (id == null) {
            return -1;
        }
        for (int index = 0; index < filteredEntries.size(); index++) {
            if (filteredEntries.get(index).id().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    private BlockEntry entryById(Identifier id) {
        int index = indexOf(id);
        return index < 0 ? null : filteredEntries.get(index);
    }

    private void updateSelectionButton() {
        if (selectButton != null) {
            selectButton.active = selectedId != null && entryById(selectedId) != null;
        }
    }

    private void chooseSelected() {
        if (selectedId != null && entryById(selectedId) != null) {
            onSelected.accept(selectedId);
            Minecraft.getInstance().gui.setScreen(parent);
        }
    }

    private String ellipsize(String value, int maximumWidth) {
        if (font.width(value) <= maximumWidth) {
            return value;
        }
        String ellipsis = "...";
        int length = value.length();
        while (length > 0 && font.width(value.substring(0, length) + ellipsis) > maximumWidth) {
            length--;
        }
        return value.substring(0, length) + ellipsis;
    }

    private static void outline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private record BlockEntry(Identifier id, ItemStack stack, String displayName, String lowercaseDisplayName) {
    }
}
