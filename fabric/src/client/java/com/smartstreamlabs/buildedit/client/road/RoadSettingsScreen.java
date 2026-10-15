package com.smartstreamlabs.buildedit.client.road;

import com.smartstreamlabs.buildedit.client.blockpicker.BlockPickerContext;
import com.smartstreamlabs.buildedit.client.blockpicker.BuildEditBlockPickerScreen;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.RoadSettingsOpenPayload;
import com.smartstreamlabs.buildedit.network.RoadSettingsSubmitPayload;
import com.smartstreamlabs.buildedit.road.RoadPathMode;
import com.smartstreamlabs.buildedit.road.RoadSettings;
import com.smartstreamlabs.buildedit.road.RoadTerrainMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/** Road settings use visual material cards while the Road planner remains entirely separate. */
public final class RoadSettingsScreen extends Screen {
    private static final int PANEL_WIDTH = 270;
    private static final int PANEL_HEIGHT = 235;
    private static final int BACKGROUND = 0xE50A1319;
    private static final int BORDER = 0xFF16D9E7;
    private static final int TITLE = 0xFF8CFBFF;
    private static final int TEXT = 0xFFD8F9FC;
    private static final int MUTED = 0xFF90BEC4;
    private static final ResourceLocation DEFAULT_SIDEWALK = BuiltInRegistries.BLOCK.getKey(Blocks.SMOOTH_STONE);
    private static final ResourceLocation DEFAULT_FOUNDATION = BuiltInRegistries.BLOCK.getKey(Blocks.STONE);

    private ResourceLocation roadBlockId;
    private ResourceLocation sidewalkBlockId = DEFAULT_SIDEWALK;
    private ResourceLocation foundationBlockId = DEFAULT_FOUNDATION;
    private final long seed;
    private int roadWidth = RoadSettings.DEFAULT_WIDTH;
    private RoadPathMode pathMode = RoadPathMode.STRAIGHT;
    private RoadTerrainMode terrainMode = RoadTerrainMode.SMOOTH;
    private int maxSlopeRun = RoadSettings.DEFAULT_MAX_SLOPE_RUN;
    private boolean sidewalk;
    private int sidewalkWidth = 2;
    private boolean supportFill = true;
    private int maxFillDepth = RoadSettings.DEFAULT_MAX_FILL_DEPTH;
    private boolean cutTerrain = true;
    private boolean streetlights;
    private int lampSpacing = RoadSettings.DEFAULT_LAMP_SPACING;
    private int roadMaterialRow;
    private int sidewalkMaterialRow;
    private int foundationMaterialRow;
    private boolean suppressSuperBackground;

    private RoadSettingsScreen(ResourceLocation roadBlockId, long seed) {
        super(Component.literal("BuildEdit Road Generator"));
        this.roadBlockId = roadBlockId;
        this.seed = seed;
    }

    public static void open(RoadSettingsOpenPayload payload) {
        Minecraft.getInstance().setScreen(new RoadSettingsScreen(payload.roadBlockId(), payload.seed()));
    }

    @Override
    protected void init() {
        int left = panelLeft();
        int top = panelTop();
        roadMaterialRow = top + 24;
        addMaterialButtons(left, roadMaterialRow, BlockPickerContext.ROAD_SURFACE, true,
                () -> roadBlockId, selected -> roadBlockId = selected);

        int row = top + 47;
        addRenderableWidget(Button.builder(Component.literal("Width " + roadWidth), button -> {
                    roadWidth = roadWidth >= 63 ? 1 : roadWidth + 2;
                    button.setMessage(Component.literal("Width " + roadWidth));
                }).bounds(left + 12, row, 119, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Path " + pathMode.displayName()), button -> {
                    pathMode = pathMode.next();
                    button.setMessage(Component.literal("Path " + pathMode.displayName()));
                }).bounds(left + 139, row, 119, 18).build());
        row += 21;
        addRenderableWidget(Button.builder(Component.literal(terrainButtonText()), button -> {
                    terrainMode = terrainMode.next();
                    button.setMessage(Component.literal(terrainButtonText()));
                }).bounds(left + 12, row, 119, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Slope 1:" + maxSlopeRun), button -> {
                    maxSlopeRun = maxSlopeRun >= 16 ? 1 : maxSlopeRun + 1;
                    button.setMessage(Component.literal("Slope 1:" + maxSlopeRun));
                }).bounds(left + 139, row, 119, 18).build());
        row += 21;
        addRenderableWidget(Button.builder(Component.literal("Sidewalk " + enabled(sidewalk)), button -> {
                    sidewalk = !sidewalk;
                    button.setMessage(Component.literal("Sidewalk " + enabled(sidewalk)));
                    init(Minecraft.getInstance(), width, height);
                }).bounds(left + 12, row, 119, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Walk width " + sidewalkWidth), button -> {
                    sidewalkWidth = sidewalkWidth >= 16 ? 1 : sidewalkWidth + 1;
                    button.setMessage(Component.literal("Walk width " + sidewalkWidth));
                }).bounds(left + 139, row, 119, 18).build());

        sidewalkMaterialRow = row + 21;
        addMaterialButtons(left, sidewalkMaterialRow, BlockPickerContext.SIDEWALK, sidewalk,
                () -> sidewalkBlockId, selected -> sidewalkBlockId = selected);
        row = sidewalkMaterialRow + 23;
        addRenderableWidget(Button.builder(Component.literal("Fill " + enabled(supportFill)), button -> {
                    supportFill = !supportFill;
                    button.setMessage(Component.literal("Fill " + enabled(supportFill)));
                }).bounds(left + 12, row, 119, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Fill depth " + maxFillDepth), button -> {
                    maxFillDepth = maxFillDepth >= 64 ? 0 : maxFillDepth + 2;
                    button.setMessage(Component.literal("Fill depth " + maxFillDepth));
                }).bounds(left + 139, row, 119, 18).build());

        foundationMaterialRow = row + 21;
        addMaterialButtons(left, foundationMaterialRow, BlockPickerContext.FOUNDATION, supportFill,
                () -> foundationBlockId, selected -> foundationBlockId = selected);
        row = foundationMaterialRow + 23;
        addRenderableWidget(Button.builder(Component.literal("Cut " + enabled(cutTerrain)), button -> {
                    cutTerrain = !cutTerrain;
                    button.setMessage(Component.literal("Cut " + enabled(cutTerrain)));
                }).bounds(left + 12, row, 119, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Lights " + enabled(streetlights)), button -> {
                    streetlights = !streetlights;
                    button.setMessage(Component.literal("Lights " + enabled(streetlights)));
                }).bounds(left + 139, row, 119, 18).build());
        row += 25;
        addRenderableWidget(Button.builder(Component.literal("Generate Preview"), ignored -> generatePreview())
                .bounds(left + 12, row, 165, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), ignored -> onClose())
                .bounds(left + 185, row, 73, 18).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = panelLeft();
        int top = panelTop();
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, BACKGROUND);
        outline(graphics, left, top, PANEL_WIDTH, PANEL_HEIGHT, BORDER);
        graphics.drawString(font, "BuildEdit Road", left + 12, top + 8, TITLE, false);
        suppressSuperBackground = true;
        try {
            super.render(graphics, mouseX, mouseY, partialTick);
        } finally {
            suppressSuperBackground = false;
        }
        renderMaterialCard(graphics, left, roadMaterialRow, "Road", roadBlockId, true);
        renderMaterialCard(graphics, left, sidewalkMaterialRow, "Sidewalk", sidewalkBlockId, sidewalk);
        renderMaterialCard(graphics, left, foundationMaterialRow, "Foundation", foundationBlockId, supportFill);
        graphics.drawString(font, "Seed " + seed + "  Lamp spacing " + lampSpacing,
                left + 12, top + PANEL_HEIGHT - 8, MUTED, false);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!suppressSuperBackground) {
            super.renderBackground(graphics, mouseX, mouseY, partialTick);
        }
    }

    private void addMaterialButtons(int left, int row, BlockPickerContext context, boolean enabled,
                                    java.util.function.Supplier<ResourceLocation> current,
                                    java.util.function.Consumer<ResourceLocation> selected) {
        Button card = Button.builder(Component.empty(), ignored -> openPicker(context, current, selected))
                .bounds(left + 12, row, 171, 18).build();
        card.active = enabled;
        addRenderableWidget(card);
        Button change = Button.builder(Component.literal("Change"), ignored -> openPicker(context, current, selected))
                .bounds(left + 191, row, 67, 18).build();
        change.active = enabled;
        addRenderableWidget(change);
    }

    private void openPicker(BlockPickerContext context, java.util.function.Supplier<ResourceLocation> current,
                            java.util.function.Consumer<ResourceLocation> selected) {
        Minecraft.getInstance().setScreen(new BuildEditBlockPickerScreen(this, context, current.get(), selected));
    }

    private void renderMaterialCard(GuiGraphics graphics, int left, int row, String label, ResourceLocation id,
                                    boolean enabled) {
        ItemStack stack = new ItemStack(BuiltInRegistries.BLOCK.get(id));
        int color = enabled ? TEXT : MUTED;
        graphics.renderItem(stack, left + 16, row + 1);
        String value = label + ": " + stack.getHoverName().getString();
        graphics.drawString(font, ellipsize(value, 138), left + 36, row + 5, color, false);
    }

    private void generatePreview() {
        BuildEditNetworking.submitRoadSettings(new RoadSettingsSubmitPayload(
                roadBlockId, roadWidth, pathMode, terrainMode, maxSlopeRun, sidewalk, sidewalkBlockId, sidewalkWidth,
                supportFill, foundationBlockId, maxFillDepth, cutTerrain, RoadSettings.DEFAULT_CLEARANCE_HEIGHT,
                streetlights, lampSpacing, seed));
        Minecraft.getInstance().setScreen(null);
    }

    private static String enabled(boolean value) {
        return value ? "ON" : "OFF";
    }

    private String terrainButtonText() {
        return switch (terrainMode) {
            case FOLLOW_TERRAIN -> "Terrain Follow";
            case SMOOTH -> "Terrain Smooth";
            case STRAIGHT_SLOPE -> "Terrain Slope";
            case FLAT -> "Terrain Flat";
        };
    }

    private int panelLeft() {
        return Math.max(6, (width - PANEL_WIDTH) / 2);
    }

    private int panelTop() {
        return Math.max(6, (height - PANEL_HEIGHT) / 2);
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

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }
}
