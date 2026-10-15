package com.smartstreamlabs.buildedit.client.nature;

import com.smartstreamlabs.buildedit.nature.NaturePreset;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.NatureOpenPayload;
import com.smartstreamlabs.buildedit.network.NatureSubmitPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Lightweight configuration screen. Planning remains entirely server-side and uses the existing preview flow. */
public final class NatureTakeoverScreen extends Screen {
    private static final int BACKGROUND = 0xEB091319;
    private static final int BORDER = 0xFF17D6E5;
    private static final int TITLE = 0xFF8CFBFF;
    private static final int TEXT = 0xFFE0FAFC;
    private static final int MUTED = 0xFF8DB8BE;
    private final int selectionWidth;
    private final int selectionHeight;
    private final int selectionDepth;
    private long seed;
    private NaturePreset preset = NaturePreset.RECLAIMING;
    private int years = 50;
    private int vegetation = 2;
    private int moss = 2;
    private int vines = 2;
    private int trees = 1;
    private int damage = 1;
    private int rubble = 1;
    private boolean protectFunctional = true;
    private boolean interiorGrowth;
    private boolean suppressSuperBackground;

    private NatureTakeoverScreen(NatureOpenPayload payload) {
        super(Component.literal("BuildEdit - Nature Takeover"));
        selectionWidth = payload.width();
        selectionHeight = payload.height();
        selectionDepth = payload.depth();
        seed = payload.seed();
    }

    public static void open(NatureOpenPayload payload) {
        Minecraft.getInstance().setScreen(new NatureTakeoverScreen(payload));
    }

    @Override
    protected void init() {
        int left = panelLeft();
        int top = panelTop();
        int width = panelWidth();
        int rightColumn = left + 172;
        int row = top + 54;
        addRenderableWidget(Button.builder(Component.literal("Preset: " + display(preset)), button -> {
            preset = NaturePreset.values()[(preset.ordinal() + 1) % NaturePreset.values().length];
            applyPresetDefaults();
            button.setMessage(Component.literal("Preset: " + display(preset)));
            rebuild();
        }).bounds(left + 14, row, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Years: " + years), button -> {
            years = years >= 250 ? 5 : years == 5 ? 20 : years == 20 ? 50 : years == 50 ? 100 : 250;
            applyAgeProfile();
            button.setMessage(Component.literal("Years: " + years));
            rebuild();
        }).bounds(rightColumn, row, 150, 20).build());
        row += 25;
        addLevelButton(left + 14, row, "Growth", () -> vegetation, value -> vegetation = value);
        addLevelButton(rightColumn, row, "Moss", () -> moss, value -> moss = value);
        row += 23;
        addLevelButton(left + 14, row, "Vines", () -> vines, value -> vines = value);
        addLevelButton(rightColumn, row, "Trees", () -> trees, value -> trees = value);
        row += 23;
        addLevelButton(left + 14, row, "Damage", () -> damage, value -> damage = value);
        addLevelButton(rightColumn, row, "Rubble", () -> rubble, value -> rubble = value);
        row += 25;
        addRenderableWidget(Button.builder(Component.literal("Protect blocks: " + onOff(protectFunctional)), button -> {
            protectFunctional = !protectFunctional;
            button.setMessage(Component.literal("Protect blocks: " + onOff(protectFunctional)));
        }).bounds(left + 14, row, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Interior growth: " + onOff(interiorGrowth)), button -> {
            interiorGrowth = !interiorGrowth;
            button.setMessage(Component.literal("Interior growth: " + onOff(interiorGrowth)));
        }).bounds(rightColumn, row, 150, 20).build());
        row += 26;
        addRenderableWidget(Button.builder(Component.literal("Randomize"), ignored -> {
            seed = Minecraft.getInstance().level == null ? System.nanoTime() : Minecraft.getInstance().level.random.nextLong();
        }).bounds(left + 14, row, 105, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Generate Preview"), ignored -> generatePreview())
                .bounds(left + width - 234, row, 142, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), ignored -> onClose())
                .bounds(left + width - 84, row, 70, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = panelLeft();
        int top = panelTop();
        int panelWidth = panelWidth();
        int panelHeight = panelHeight();
        graphics.fill(left, top, left + panelWidth, top + panelHeight, BACKGROUND);
        outline(graphics, left, top, panelWidth, panelHeight, BORDER);
        graphics.drawString(font, "BuildEdit - Nature Takeover", left + 14, top + 12, TITLE, false);
        graphics.drawString(font, "Selection: " + selectionWidth + " x " + selectionHeight + " x " + selectionDepth,
                left + 14, top + 29, MUTED, false);
        graphics.drawString(font, "Seed: " + seed, left + panelWidth - Math.min(164, font.width("Seed: " + seed)), top + 29, MUTED, false);
        graphics.drawString(font, "Preview is generated from this exact server-side selection and settings.",
                left + 14, top + panelHeight - 18, MUTED, false);
        suppressSuperBackground = true;
        try {
            super.render(graphics, mouseX, mouseY, partialTick);
        } finally {
            suppressSuperBackground = false;
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!suppressSuperBackground) {
            super.renderBackground(graphics, mouseX, mouseY, partialTick);
        }
    }

    private void addLevelButton(int x, int y, String name, java.util.function.IntSupplier value,
                                java.util.function.IntConsumer setValue) {
        addRenderableWidget(Button.builder(Component.literal(name + ": " + level(value.getAsInt())), button -> {
            int next = (value.getAsInt() + 1) % 5;
            setValue.accept(next);
            button.setMessage(Component.literal(name + ": " + level(next)));
        }).bounds(x, y, 150, 18).build());
    }

    private void applyPresetDefaults() {
        years = switch (preset) {
            case LIGHT_GROWTH -> 20;
            case RECLAIMING, ABANDONED -> 50;
            case HEAVY_DECAY -> 100;
            case POST_APOCALYPTIC, ANCIENT_RUIN -> 250;
            case CUSTOM -> years;
        };
        applyAgeProfile();
    }

    /** Selecting a new age intentionally resets advanced values to the derived profile. */
    private void applyAgeProfile() {
        int ageStrength = years <= 5 ? 1 : years <= 20 ? 2 : years <= 50 ? 3 : 4;
        int styleOffset = switch (preset) {
            case LIGHT_GROWTH -> -1;
            case ABANDONED -> 1;
            case HEAVY_DECAY, ANCIENT_RUIN, POST_APOCALYPTIC -> 1;
            default -> 0;
        };
        int strength = Mth.clamp(ageStrength + styleOffset, 0, 4);
        vegetation = strength;
        moss = strength;
        vines = years <= 5 ? 1 : strength;
        trees = years <= 5 ? 0 : years <= 20 ? 1 : years <= 50 ? Math.max(1, strength - 1) : Math.max(2, strength - 1);
        damage = years <= 5 ? 0 : years <= 20 ? 1 : years <= 50 ? Math.max(1, strength - 1) : strength;
        rubble = damage;
    }

    private void rebuild() {
        clearWidgets();
        init(Minecraft.getInstance(), width, height);
    }

    private void generatePreview() {
        BuildEditNetworking.submitNature(new NatureSubmitPayload(preset.ordinal(), years, seed, vegetation, moss, vines,
                trees, damage, rubble, protectFunctional, interiorGrowth));
        Minecraft.getInstance().setScreen(null);
    }

    private int panelWidth() { return Mth.clamp(width - 24, 480, 510); }
    private int panelHeight() { return 226; }
    private int panelLeft() { return (width - panelWidth()) / 2; }
    private int panelTop() { return Math.max(8, (height - panelHeight()) / 2); }
    private static String onOff(boolean value) { return value ? "ON" : "OFF"; }
    private static String level(int value) { return switch (value) { case 0 -> "OFF"; case 1 -> "LOW"; case 2 -> "MED"; case 3 -> "HIGH"; default -> "EXTREME"; }; }
    private static String display(NaturePreset value) {
        String[] words = value.name().toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder title = new StringBuilder();
        for (String word : words) {
            if (!title.isEmpty()) title.append(' ');
            title.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return title.toString();
    }
    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }
}
