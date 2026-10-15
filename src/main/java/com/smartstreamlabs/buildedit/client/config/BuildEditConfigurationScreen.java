package com.smartstreamlabs.buildedit.client.config;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.config.BuildEditConfigCategory;
import com.smartstreamlabs.buildedit.config.BuildEditConfigEntry;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.ConfigSnapshotPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Unified editor for every value registered in BuildEdit's Forge common configuration. */
public final class BuildEditConfigurationScreen extends Screen {
    private static final int BACKGROUND = 0xE80A1319;
    private static final int PANEL = 0xF10B161C;
    private static final int BORDER = 0xFF16D9E7;
    private static final int TITLE = 0xFF8CFBFF;
    private static final int TEXT = 0xFFE1FBFE;
    private static final int MUTED = 0xFF8CBFC5;
    private static final int ERROR = 0xFFFF7777;
    private static final int ROW_HEIGHT = 37;
    private static final int CATEGORY_WIDTH = 92;

    private final Screen parent;
    private final Map<String, String> savedValues = new LinkedHashMap<>();
    private final Map<String, String> stagedValues = new LinkedHashMap<>();
    private final List<BuildEditConfigEntry<?>> filteredEntries = new ArrayList<>();
    private final EnumMap<BuildEditConfigCategory, Button> categoryButtons =
            new EnumMap<>(BuildEditConfigCategory.class);

    private BuildEditConfigCategory selectedCategory = BuildEditConfigCategory.BUILD;
    private PendingConfirmation pendingConfirmation = PendingConfirmation.NONE;
    private EditBox searchBox;
    private String searchQuery = "";
    private String lastSearchQuery = "\u0000";
    private String status = "";
    private boolean awaitingSnapshot = true;
    private boolean editable;
    private boolean requestedSnapshot;
    private boolean closeAfterApply;
    private boolean submittingChanges;
    private boolean draggingScrollbar;
    private boolean compactLayout;
    private boolean suppressAutomaticBackground;
    private int scrollRow;
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int settingsLeft;
    private int settingsTop;
    private int settingsWidth;
    private int settingsHeight;
    private int visibleRows;

    public BuildEditConfigurationScreen(Screen parent) {
        super(Component.translatable("buildedit.config.title"));
        this.parent = parent;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new BuildEditConfigurationScreen(parent));
    }

    public static void acceptSnapshot(ConfigSnapshotPayload payload) {
        if (Minecraft.getInstance().screen instanceof BuildEditConfigurationScreen screen) {
            screen.applySnapshot(payload);
        }
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 12, 444);
        panelHeight = Math.min(height - 12, 288);
        compactLayout = panelHeight < 230 || panelWidth < 380;
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        settingsLeft = panelLeft + CATEGORY_WIDTH + 18;
        settingsTop = panelTop + 51;
        settingsWidth = panelWidth - CATEGORY_WIDTH - 32;
        settingsHeight = Math.max(ROW_HEIGHT, panelHeight - 96);
        visibleRows = Math.max(1, settingsHeight / ROW_HEIGHT);

        searchBox = new EditBox(font, settingsLeft, panelTop + 28, settingsWidth, 16,
                Component.translatable("buildedit.config.search"));
        searchBox.setHint(Component.translatable("buildedit.config.search"));
        searchBox.setMaxLength(128);
        searchBox.setValue(searchQuery);
        addRenderableWidget(searchBox);

        if (pendingConfirmation != PendingConfirmation.NONE) {
            addConfirmationButtons();
            return;
        }

        addCategoryButtons();
        rebuildFilteredEntries();
        addVisibleSettingControls();
        addFooterButtons();

        if (!requestedSnapshot) {
            requestedSnapshot = true;
            requestSnapshot();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (searchBox != null && !searchBox.getValue().equals(lastSearchQuery)) {
            searchQuery = searchBox.getValue();
            lastSearchQuery = searchQuery;
            scrollRow = 0;
            init(Minecraft.getInstance(), width, height);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, PANEL);
        outline(graphics, panelLeft, panelTop, panelWidth, panelHeight, BORDER);
        graphics.drawString(font, title, panelLeft + 12, panelTop + 9, TITLE, false);

        if (pendingConfirmation != PendingConfirmation.NONE) {
            renderConfirmation(graphics);
            renderWidgets(graphics, mouseX, mouseY, partialTick);
            return;
        }

        renderCategoryPanel(graphics);
        renderSettingsPanel(graphics, mouseX, mouseY);
        renderStatus(graphics);
        renderWidgets(graphics, mouseX, mouseY, partialTick);
        renderHoveredDescription(graphics, mouseX, mouseY);
    }

    private void renderWidgets(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        suppressAutomaticBackground = true;
        try {
            super.render(graphics, mouseX, mouseY, partialTick);
        } finally {
            suppressAutomaticBackground = false;
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!suppressAutomaticBackground) {
            super.renderBackground(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (pendingConfirmation != PendingConfirmation.NONE) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button == 0 && inScrollbar(mouseX, mouseY)) {
            draggingScrollbar = true;
            setScrollFromMouse(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScrollbar && button == 0) {
            setScrollFromMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double scrollAmount) {
        if (pendingConfirmation != PendingConfirmation.NONE) {
            return true;
        }
        if (mouseX >= settingsLeft && mouseX < settingsLeft + settingsWidth + 8
                && mouseY >= settingsTop && mouseY < settingsTop + settingsHeight) {
            int next = Mth.clamp(scrollRow - (int) Math.signum(scrollAmount), 0, maxScrollRow());
            if (next != scrollRow) {
                scrollRow = next;
                init(Minecraft.getInstance(), width, height);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, scrollAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (hasControlDown() && keyCode == 70 && pendingConfirmation == PendingConfirmation.NONE) {
            searchBox.setFocused(true);
            setFocused(searchBox);
            return true;
        }
        if (keyCode == 256) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (pendingConfirmation != PendingConfirmation.NONE) {
            pendingConfirmation = PendingConfirmation.NONE;
            init(Minecraft.getInstance(), width, height);
            return;
        }
        if (isDirty()) {
            pendingConfirmation = PendingConfirmation.UNSAVED_CHANGES;
            init(Minecraft.getInstance(), width, height);
            return;
        }
        closeToParent();
    }

    private void requestSnapshot() {
        if (Minecraft.getInstance().getConnection() == null) {
            applySnapshot(new ConfigSnapshotPayload(true, "", BuildEditConfig.serializedValues()));
            return;
        }
        status = Component.translatable("buildedit.config.status.loading").getString();
        BuildEditNetworking.requestConfigSnapshot();
    }

    private void applySnapshot(ConfigSnapshotPayload payload) {
        boolean rejectedUpdate = submittingChanges && !payload.status().isBlank()
                && !"Configuration saved.".equals(payload.status());
        savedValues.clear();
        savedValues.putAll(payload.values());
        if (!rejectedUpdate) {
            stagedValues.clear();
            stagedValues.putAll(payload.values());
        }
        awaitingSnapshot = false;
        editable = payload.editable();
        status = payload.status();
        submittingChanges = false;
        if (closeAfterApply && "Configuration saved.".equals(payload.status())) {
            closeToParent();
            return;
        }
        closeAfterApply = false;
        if (minecraft != null) {
            init(Minecraft.getInstance(), width, height);
        }
    }

    private void addCategoryButtons() {
        categoryButtons.clear();
        if (compactLayout) {
            Button category = Button.builder(Component.translatable(selectedCategory.translationKey()), ignored -> {
                        BuildEditConfigCategory[] categories = BuildEditConfigCategory.values();
                        selectedCategory = categories[(selectedCategory.ordinal() + 1) % categories.length];
                        searchQuery = "";
                        lastSearchQuery = "\u0000";
                        scrollRow = 0;
                        init(Minecraft.getInstance(), width, height);
                    })
                    .bounds(panelLeft + 10, panelTop + 28, CATEGORY_WIDTH - 18, 17)
                    .build();
            categoryButtons.put(selectedCategory, addRenderableWidget(category));
            return;
        }
        int y = panelTop + 28;
        for (BuildEditConfigCategory category : BuildEditConfigCategory.values()) {
            Button button = Button.builder(Component.translatable(category.translationKey()), ignored -> {
                        selectedCategory = category;
                        searchQuery = "";
                        lastSearchQuery = "\u0000";
                        scrollRow = 0;
                        init(Minecraft.getInstance(), width, height);
                    })
                    .bounds(panelLeft + 10, y, CATEGORY_WIDTH - 18, 17)
                    .build();
            categoryButtons.put(category, addRenderableWidget(button));
            y += 19;
        }
    }

    private void rebuildFilteredEntries() {
        filteredEntries.clear();
        String query = searchQuery.trim().toLowerCase(Locale.ROOT);
        for (BuildEditConfigEntry<?> entry : BuildEditConfig.entries()) {
            if (!query.isEmpty()) {
                String searchable = (entry.id() + " " + displayName(entry) + " " + entry.category().name() + " "
                        + description(entry)).toLowerCase(Locale.ROOT);
                if (!searchable.contains(query)) {
                    continue;
                }
            } else if (entry.category() != selectedCategory) {
                continue;
            }
            filteredEntries.add(entry);
        }
        scrollRow = Mth.clamp(scrollRow, 0, maxScrollRow());
    }

    private void addVisibleSettingControls() {
        int first = scrollRow;
        int last = Math.min(filteredEntries.size(), first + visibleRows);
        for (int index = first; index < last; index++) {
            BuildEditConfigEntry<?> entry = filteredEntries.get(index);
            int row = index - first;
            int y = settingsTop + row * ROW_HEIGHT;
            addValueControl(entry, y);
            Button reset = Button.builder(Component.translatable("buildedit.config.reset"), ignored -> {
                        stagedValues.put(entry.id(), entry.defaultValueAsString());
                        init(Minecraft.getInstance(), width, height);
                    })
                    .bounds(settingsLeft + settingsWidth - 42, y + 16, 42, 18)
                    .build();
            reset.active = canEdit();
            addRenderableWidget(reset);
        }
    }

    private void addValueControl(BuildEditConfigEntry<?> entry, int y) {
        int controlWidth = Math.max(76, settingsWidth - 174);
        int x = settingsLeft + 126;
        String staged = stagedValues.getOrDefault(entry.id(), entry.valueAsString());
        if (entry.type() == BuildEditConfigEntry.Type.BOOLEAN) {
            Button toggle = Button.builder(Component.literal(Boolean.parseBoolean(staged) ? "ON" : "OFF"), ignored -> {
                        stagedValues.put(entry.id(), Boolean.toString(!Boolean.parseBoolean(
                                stagedValues.getOrDefault(entry.id(), "false"))));
                        init(Minecraft.getInstance(), width, height);
                    })
                    .bounds(x, y + 16, controlWidth, 18)
                    .build();
            toggle.active = canEdit();
            addRenderableWidget(toggle);
            return;
        }
        if (entry.type() == BuildEditConfigEntry.Type.CHOICE) {
            Button choice = Button.builder(Component.literal(formatChoice(staged)), ignored -> {
                        List<String> choices = entry.allowedValues();
                        int current = Math.max(0, choices.indexOf(stagedValues.getOrDefault(entry.id(), choices.get(0))));
                        stagedValues.put(entry.id(), choices.get((current + 1) % choices.size()));
                        init(Minecraft.getInstance(), width, height);
                    })
                    .bounds(x, y + 16, controlWidth, 18)
                    .build();
            choice.active = canEdit();
            addRenderableWidget(choice);
            return;
        }

        EditBox input = new EditBox(font, x, y + 16, controlWidth, 18, Component.literal(displayName(entry)));
        input.setMaxLength(entry.type() == BuildEditConfigEntry.Type.TEXT ? 1_024 : 20);
        input.setValue(staged);
        input.setEditable(canEdit());
        input.setResponder(value -> stagedValues.put(entry.id(), value));
        addRenderableWidget(input);
    }

    private void addFooterButtons() {
        int y = panelTop + panelHeight - 27;
        int resetCategoryWidth = compactLayout ? 70 : 102;
        int resetAllWidth = compactLayout ? 42 : 82;
        Button resetCategory = Button.builder(Component.translatable(compactLayout
                        ? "buildedit.config.reset_category_compact" : "buildedit.config.reset_category"), ignored -> {
                    pendingConfirmation = PendingConfirmation.RESET_CATEGORY;
                    init(Minecraft.getInstance(), width, height);
                })
                .bounds(panelLeft + 10, y, resetCategoryWidth, 18)
                .build();
        resetCategory.active = canEdit();
        addRenderableWidget(resetCategory);

        Button resetAll = Button.builder(Component.translatable(compactLayout
                        ? "buildedit.config.reset_all_compact" : "buildedit.config.reset_all"), ignored -> {
                    pendingConfirmation = PendingConfirmation.RESET_ALL;
                    init(Minecraft.getInstance(), width, height);
                })
                .bounds(panelLeft + 14 + resetCategoryWidth, y, resetAllWidth, 18)
                .build();
        resetAll.active = canEdit();
        addRenderableWidget(resetAll);

        int applyWidth = compactLayout ? 50 : 64;
        int doneWidth = compactLayout ? 50 : 60;
        Button apply = Button.builder(Component.translatable("buildedit.config.apply"), ignored -> applyChanges(false))
                .bounds(panelLeft + panelWidth - applyWidth - doneWidth - 14, y, applyWidth, 18)
                .build();
        apply.active = canEdit() && isDirty();
        addRenderableWidget(apply);
        addRenderableWidget(Button.builder(Component.translatable("buildedit.config.done"), ignored -> onClose())
                .bounds(panelLeft + panelWidth - doneWidth - 10, y, doneWidth, 18).build());
    }

    private void addConfirmationButtons() {
        int y = panelTop + panelHeight / 2 + 18;
        addRenderableWidget(Button.builder(Component.translatable(confirmLabel()), ignored -> confirmPending())
                .bounds(panelLeft + panelWidth / 2 - 103, y, 98, 18).build());
        addRenderableWidget(Button.builder(Component.translatable(cancelLabel()), ignored -> cancelPending())
                .bounds(panelLeft + panelWidth / 2 + 5, y, 98, 18).build());
    }

    private void applyChanges(boolean closeWhenSaved) {
        if (!canEdit()) {
            status = Component.translatable("buildedit.config.status.locked").getString();
            return;
        }
        Map<String, String> changes = changedValues();
        if (changes.isEmpty()) {
            if (closeWhenSaved) {
                closeToParent();
            }
            return;
        }
        String error = firstValidationError(changes);
        if (error != null) {
            status = error;
            return;
        }
        closeAfterApply = closeWhenSaved;
        submittingChanges = true;
        status = Component.translatable("buildedit.config.status.applying").getString();
        if (Minecraft.getInstance().getConnection() == null) {
            try {
                BuildEditConfig.applySerializedChanges(changes);
                applySnapshot(new ConfigSnapshotPayload(true, "Configuration saved.", BuildEditConfig.serializedValues()));
            } catch (IllegalArgumentException exception) {
                submittingChanges = false;
                status = exception.getMessage();
            }
            return;
        }
        BuildEditNetworking.submitConfigChanges(changes);
    }

    private void confirmPending() {
        PendingConfirmation action = pendingConfirmation;
        pendingConfirmation = PendingConfirmation.NONE;
        switch (action) {
            case UNSAVED_CHANGES -> {
                applyChanges(true);
                if (Minecraft.getInstance().screen == this) {
                    init(Minecraft.getInstance(), width, height);
                }
            }
            case RESET_CATEGORY -> resetCategory();
            case RESET_ALL -> resetAll();
            case NONE -> {
            }
        }
        if (action != PendingConfirmation.UNSAVED_CHANGES) {
            init(Minecraft.getInstance(), width, height);
        }
    }

    private void cancelPending() {
        if (pendingConfirmation == PendingConfirmation.UNSAVED_CHANGES) {
            closeToParent();
            return;
        }
        pendingConfirmation = PendingConfirmation.NONE;
        init(Minecraft.getInstance(), width, height);
    }

    private void resetCategory() {
        for (BuildEditConfigEntry<?> entry : BuildEditConfig.entries()) {
            if (entry.category() == selectedCategory) {
                stagedValues.put(entry.id(), entry.defaultValueAsString());
            }
        }
    }

    private void resetAll() {
        for (BuildEditConfigEntry<?> entry : BuildEditConfig.entries()) {
            stagedValues.put(entry.id(), entry.defaultValueAsString());
        }
    }

    private void renderCategoryPanel(GuiGraphics graphics) {
        graphics.fill(panelLeft + 8, panelTop + 25, panelLeft + CATEGORY_WIDTH, panelTop + panelHeight - 34, BACKGROUND);
        for (Map.Entry<BuildEditConfigCategory, Button> entry : categoryButtons.entrySet()) {
            if (entry.getKey() == selectedCategory && searchQuery.isBlank()) {
                Button button = entry.getValue();
                outline(graphics, button.getX(), button.getY(), button.getWidth(), button.getHeight(), BORDER);
            }
        }
    }

    private void renderSettingsPanel(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(settingsLeft - 1, settingsTop - 1, settingsLeft + settingsWidth + 1, settingsTop + settingsHeight + 1,
                0xFF23464B);
        graphics.fill(settingsLeft, settingsTop, settingsLeft + settingsWidth, settingsTop + settingsHeight, BACKGROUND);
        if (awaitingSnapshot) {
            graphics.drawCenteredString(font, Component.translatable("buildedit.config.status.loading"),
                    settingsLeft + settingsWidth / 2, settingsTop + settingsHeight / 2 - 4, MUTED);
            return;
        }
        if (filteredEntries.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("buildedit.config.no_results"),
                    settingsLeft + settingsWidth / 2, settingsTop + settingsHeight / 2 - 4, MUTED);
            return;
        }

        int first = scrollRow;
        int last = Math.min(filteredEntries.size(), first + visibleRows);
        for (int index = first; index < last; index++) {
            BuildEditConfigEntry<?> entry = filteredEntries.get(index);
            int y = settingsTop + (index - first) * ROW_HEIGHT;
            boolean changed = !stagedValues.getOrDefault(entry.id(), "").equals(savedValues.getOrDefault(entry.id(), ""));
            int labelColor = changed ? TITLE : TEXT;
            graphics.drawString(font, ellipsize(displayName(entry), 117), settingsLeft + 5, y + 4, labelColor, false);
            graphics.drawString(font, Component.translatable("buildedit.config.scope.common"), settingsLeft + 5, y + 16,
                    editable ? MUTED : 0xFFD39D6A, false);

            String validationError = entry.validate(stagedValues.getOrDefault(entry.id(), entry.valueAsString()));
            if (validationError != null) {
                graphics.drawString(font, "!", settingsLeft + 116, y + 4, ERROR, false);
            } else if (changed) {
                graphics.drawString(font, "*", settingsLeft + 116, y + 4, TITLE, false);
            }
            graphics.fill(settingsLeft + 4, y + ROW_HEIGHT - 1, settingsLeft + settingsWidth - 4, y + ROW_HEIGHT,
                    0xFF193A40);
        }
        renderScrollbar(graphics);
    }

    private void renderStatus(GuiGraphics graphics) {
        String display = status;
        if (awaitingSnapshot && display.isBlank()) {
            display = Component.translatable("buildedit.config.status.loading").getString();
        } else if (!awaitingSnapshot && !editable && display.isBlank()) {
            display = Component.translatable("buildedit.config.status.locked").getString();
        }
        if (!display.isBlank()) {
            int color = display.contains("saved") || display.contains("Saved") ? 0xFF83E5A0 :
                    display.contains("Invalid") || display.contains("Expected") || display.contains("range") ? ERROR : MUTED;
            graphics.drawString(font, ellipsize(display, panelWidth - 220), panelLeft + 205,
                    panelTop + panelHeight - 22, color, false);
        }
    }

    private void renderHoveredDescription(GuiGraphics graphics, int mouseX, int mouseY) {
        if (pendingConfirmation != PendingConfirmation.NONE || mouseX < settingsLeft || mouseX >= settingsLeft + settingsWidth
                || mouseY < settingsTop || mouseY >= settingsTop + settingsHeight) {
            return;
        }
        int index = scrollRow + (mouseY - settingsTop) / ROW_HEIGHT;
        if (index < 0 || index >= filteredEntries.size()) {
            return;
        }
        BuildEditConfigEntry<?> entry = filteredEntries.get(index);
        List<FormattedCharSequence> lines = new ArrayList<>(font.split(Component.literal(description(entry)), 220));
        lines.add(Component.translatable("buildedit.config.default_value", entry.defaultValueAsString()).getVisualOrderText());
        if (entry.minimum() != null) {
            lines.add(Component.translatable("buildedit.config.range", entry.minimum(), entry.maximum()).getVisualOrderText());
        }
        if (!editable) {
            lines.add(Component.translatable("buildedit.config.controlled_by_server").withStyle(ChatFormatting.GOLD)
                    .getVisualOrderText());
        }
        graphics.renderTooltip(font, lines, mouseX, mouseY);
    }

    private void renderScrollbar(GuiGraphics graphics) {
        int x = settingsLeft + settingsWidth + 4;
        graphics.fill(x, settingsTop, x + 4, settingsTop + settingsHeight, 0xFF18343A);
        if (filteredEntries.size() <= visibleRows) {
            graphics.fill(x, settingsTop, x + 4, settingsTop + settingsHeight, 0xFF347981);
            return;
        }
        int thumbHeight = Math.max(12, settingsHeight * visibleRows / filteredEntries.size());
        int travel = settingsHeight - thumbHeight;
        int thumbY = settingsTop + Math.round((float) travel * scrollRow / maxScrollRow());
        graphics.fill(x, thumbY, x + 4, thumbY + thumbHeight, BORDER);
    }

    private void renderConfirmation(GuiGraphics graphics) {
        graphics.fill(panelLeft + 1, panelTop + 1, panelLeft + panelWidth - 1, panelTop + panelHeight - 1, 0xE9000000);
        graphics.drawCenteredString(font, Component.translatable(confirmTitle()), panelLeft + panelWidth / 2,
                panelTop + panelHeight / 2 - 24, TITLE);
        int y = panelTop + panelHeight / 2 - 7;
        for (FormattedCharSequence line : font.split(Component.translatable(confirmMessage()), panelWidth - 56)) {
            graphics.drawCenteredString(font, line, panelLeft + panelWidth / 2, y, TEXT);
            y += 10;
        }
    }

    private boolean inScrollbar(double mouseX, double mouseY) {
        return mouseX >= settingsLeft + settingsWidth + 2 && mouseX < settingsLeft + settingsWidth + 9
                && mouseY >= settingsTop && mouseY < settingsTop + settingsHeight;
    }

    private void setScrollFromMouse(double mouseY) {
        if (filteredEntries.size() <= visibleRows) {
            return;
        }
        int thumbHeight = Math.max(12, settingsHeight * visibleRows / filteredEntries.size());
        int travel = settingsHeight - thumbHeight;
        float percentage = Mth.clamp(((float) mouseY - settingsTop - thumbHeight / 2.0F) / travel, 0.0F, 1.0F);
        int next = Math.round(percentage * maxScrollRow());
        if (next != scrollRow) {
            scrollRow = next;
            init(Minecraft.getInstance(), width, height);
        }
    }

    private int maxScrollRow() {
        return Math.max(0, filteredEntries.size() - visibleRows);
    }

    private boolean canEdit() {
        return !awaitingSnapshot && editable;
    }

    private boolean isDirty() {
        return !changedValues().isEmpty();
    }

    private Map<String, String> changedValues() {
        Map<String, String> changes = new LinkedHashMap<>();
        for (Map.Entry<String, String> staged : stagedValues.entrySet()) {
            if (!staged.getValue().equals(savedValues.get(staged.getKey()))) {
                changes.put(staged.getKey(), staged.getValue());
            }
        }
        return changes;
    }

    private String firstValidationError(Map<String, String> changes) {
        for (Map.Entry<String, String> change : changes.entrySet()) {
            BuildEditConfigEntry<?> entry = BuildEditConfig.entry(change.getKey()).orElse(null);
            if (entry == null) {
                return "Unknown configuration setting.";
            }
            String error = entry.validate(change.getValue());
            if (error != null) {
                return displayName(entry) + ": " + error;
            }
        }
        return null;
    }

    private void closeToParent() {
        Minecraft.getInstance().setScreen(parent);
    }

    private String displayName(BuildEditConfigEntry<?> entry) {
        String key = entry.id().substring(entry.id().lastIndexOf('.') + 1);
        return key.replaceAll("([a-z])([A-Z])", "$1 $2")
                .replaceAll("([A-Z])([A-Z][a-z])", "$1 $2")
                .replace('_', ' ')
                .trim();
    }

    private static String description(BuildEditConfigEntry<?> entry) {
        String comment = BuildEditConfig.SPEC.getLevelComment(entry.path());
        return comment == null || comment.isBlank() ? entry.id() : comment;
    }

    private static String formatChoice(String value) {
        return value.isEmpty() ? value : Character.toUpperCase(value.charAt(0)) + value.substring(1);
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

    private String confirmTitle() {
        return switch (pendingConfirmation) {
            case UNSAVED_CHANGES -> "buildedit.config.confirm.unsaved.title";
            case RESET_CATEGORY -> "buildedit.config.confirm.category.title";
            case RESET_ALL -> "buildedit.config.confirm.all.title";
            case NONE -> "buildedit.config.title";
        };
    }

    private String confirmMessage() {
        return switch (pendingConfirmation) {
            case UNSAVED_CHANGES -> "buildedit.config.confirm.unsaved.message";
            case RESET_CATEGORY -> "buildedit.config.confirm.category.message";
            case RESET_ALL -> "buildedit.config.confirm.all.message";
            case NONE -> "buildedit.config.title";
        };
    }

    private String confirmLabel() {
        return switch (pendingConfirmation) {
            case UNSAVED_CHANGES -> "buildedit.config.apply";
            case RESET_CATEGORY, RESET_ALL -> "buildedit.config.confirm";
            case NONE -> "buildedit.config.done";
        };
    }

    private String cancelLabel() {
        return pendingConfirmation == PendingConfirmation.UNSAVED_CHANGES
                ? "buildedit.config.discard" : "buildedit.config.cancel";
    }

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private enum PendingConfirmation {
        NONE,
        UNSAVED_CHANGES,
        RESET_CATEGORY,
        RESET_ALL
    }
}
