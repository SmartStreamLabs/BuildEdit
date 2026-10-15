package com.smartstreamlabs.buildedit.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class BuildEditConfig {
    public static final ForgeConfigSpec SPEC;

    private static final ForgeConfigSpec.IntValue BLOCKS_PER_TICK;
    private static final ForgeConfigSpec.BooleanValue ENABLE_PARTICLES;
    private static final ForgeConfigSpec.BooleanValue ENABLE_SOUNDS;
    private static final ForgeConfigSpec.BooleanValue BLOCK_WORLDEDIT_DURING_PLACEMENT;
    private static final ForgeConfigSpec.BooleanValue ENABLE_UNDO;
    private static final ForgeConfigSpec.IntValue MAX_UNDO_HISTORY_PER_PLAYER;
    private static final ForgeConfigSpec.IntValue MAX_UNDO_BLOCKS;
    private static final ForgeConfigSpec.IntValue UNDO_EXPIRES_AFTER_MINUTES;
    private static final ForgeConfigSpec.BooleanValue ALLOW_ADMINS_UNDO_OTHERS;
    private static final ForgeConfigSpec.BooleanValue SKIP_CHANGED_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue FORCE_RESTORE_CHANGED_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue PLAY_COMPLETION_SOUND;
    private static final ForgeConfigSpec.ConfigValue<String> COMPLETION_SOUND;
    private static final ForgeConfigSpec.ConfigValue<String> ERROR_SOUND;
    private static final ForgeConfigSpec.BooleanValue SHOW_PLACEMENT_WARNING;
    private static final ForgeConfigSpec.BooleanValue IGNORE_AIR;
    private static final ForgeConfigSpec.IntValue MAX_ACTIVE_BUILDS;
    private static final ForgeConfigSpec.IntValue MAX_SCHEMATIC_SIZE;
    private static final ForgeConfigSpec.IntValue MAX_GHOST_BLOCKS_RENDERED;
    private static final ForgeConfigSpec.IntValue PREVIEW_MAX_RENDERED_BLOCKS;
    private static final ForgeConfigSpec.IntValue SHELL_PREVIEW_MAX_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue EXTERIOR_ONLY_PREVIEW;
    private static final ForgeConfigSpec.IntValue PREVIEW_MAX_RENDER_DISTANCE;
    private static final ForgeConfigSpec.DoubleValue PREVIEW_OPACITY;
    private static final ForgeConfigSpec.BooleanValue ALWAYS_SHOW_BOUNDS;
    private static final ForgeConfigSpec.BooleanValue PREVIEW_OUTLINE_THROUGH_WALLS;
    private static final ForgeConfigSpec.DoubleValue PREVIEW_LINE_WIDTH;
    private static final ForgeConfigSpec.IntValue PREVIEW_BUILD_BUDGET_PER_TICK;
    private static final ForgeConfigSpec.BooleanValue OPERATOR_ONLY;
    private static final ForgeConfigSpec.IntValue TERRAIN_WIDTH;
    private static final ForgeConfigSpec.IntValue TERRAIN_HEIGHT;
    private static final ForgeConfigSpec.IntValue TERRAIN_DEPTH;
    private static final ForgeConfigSpec.DoubleValue TERRAIN_ROUGHNESS;
    private static final ForgeConfigSpec.DoubleValue TERRAIN_CAVE_DENSITY;
    private static final ForgeConfigSpec.DoubleValue TERRAIN_TREE_DENSITY;
    private static final ForgeConfigSpec.IntValue TERRAIN_SNOW_HEIGHT;
    private static final ForgeConfigSpec.ConfigValue<String> TERRAIN_BLOCK_PALETTE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.push("build");
        BLOCKS_PER_TICK = builder
                .comment("Default number of schematic blocks placed per server tick.")
                .defineInRange("blocksPerTick", 64, 1, 100_000);
        MAX_ACTIVE_BUILDS = builder
                .comment("Maximum number of active build jobs allowed at once.")
                .defineInRange("maxActiveBuilds", 4, 1, 128);
        MAX_SCHEMATIC_SIZE = builder
                .comment("Maximum schematic volume accepted by BuildEdit.")
                .defineInRange("maxSchematicSize", 950_000_000, 1, 2_000_000_000);
        IGNORE_AIR = builder
                .comment("Skip air blocks when previewing and placing schematics.")
                .define("ignoreAir", true);
        builder.pop();

        builder.push("feedback");
        ENABLE_PARTICLES = builder
                .comment("Spawn construction particles while blocks are placed.")
                .define("enableParticles", true);
        ENABLE_SOUNDS = builder
                .comment("Play block placement sounds during construction.")
                .define("enableSounds", true);
        PLAY_COMPLETION_SOUND = builder
                .comment("Play a completion or error sound when a BuildEdit placement finishes, fails, or is cancelled.")
                .define("playCompletionSound", true);
        COMPLETION_SOUND = builder
                .comment("Sound event played to the owner when schematic placement completes.")
                .define("completionSound", "minecraft:entity.player.levelup");
        ERROR_SOUND = builder
                .comment("Sound event played to the owner when schematic placement fails or is cancelled.")
                .define("errorSound", "minecraft:block.note_block.bass");
        SHOW_PLACEMENT_WARNING = builder
                .comment("Keep a red placement warning visible to the owner while BuildEdit is placing blocks.")
                .define("showPlacementWarning", true);
        builder.pop();

        builder.push("safety");
        BLOCK_WORLDEDIT_DURING_PLACEMENT = builder
                .comment("Block common WorldEdit commands for a player while their BuildEdit schematic is still placing.")
                .define("blockWorldEditDuringPlacement", true);
        ENABLE_UNDO = builder
                .comment("Save undo snapshots for completed BuildEdit placements.")
                .define("enableUndo", true);
        MAX_UNDO_HISTORY_PER_PLAYER = builder
                .comment("Maximum completed placement undo snapshots kept for each player.")
                .defineInRange("maxUndoHistoryPerPlayer", 3, 0, 50);
        MAX_UNDO_BLOCKS = builder
                .comment("Maximum number of replaced blocks stored in one undo snapshot. Larger placements continue without undo.")
                .defineInRange("maxUndoBlocks", 250_000, 0, 5_000_000);
        UNDO_EXPIRES_AFTER_MINUTES = builder
                .comment("Minutes before an undo snapshot expires. Set to 0 to disable expiry.")
                .defineInRange("undoExpiresAfterMinutes", 30, 0, 10_080);
        ALLOW_ADMINS_UNDO_OTHERS = builder
                .comment("Allow permission level 2 users to undo another player's last BuildEdit placement.")
                .define("allowAdminsUndoOthers", true);
        SKIP_CHANGED_BLOCKS = builder
                .comment("When undoing, skip positions that no longer contain the block placed by BuildEdit.")
                .define("skipChangedBlocks", false);
        FORCE_RESTORE_CHANGED_BLOCKS = builder
                .comment("Force undo to restore saved blocks even if another player changed them after placement.")
                .define("forceRestoreChangedBlocks", false);
        builder.pop();

        builder.push("preview");
        MAX_GHOST_BLOCKS_RENDERED = builder
                .comment("Maximum number of schematic ghost blocks sent to and rendered by the client preview.")
                .defineInRange("maxGhostBlocksRendered", 950_000_000, 0, 2_000_000_000);
        PREVIEW_MAX_RENDERED_BLOCKS = builder
                .comment("Maximum non-air schematic blocks sent for full ghost rendering. Larger schematics use shell or sample preview.")
                .defineInRange("previewMaxRenderedBlocks", 950_000_000, 0, 2_000_000_000);
        SHELL_PREVIEW_MAX_BLOCKS = builder
                .comment("Maximum non-air schematic blocks eligible for exterior shell preview before using voxel sampling.")
                .defineInRange("shellPreviewMaxBlocks", 950_000_000, 0, 2_000_000_000);
        EXTERIOR_ONLY_PREVIEW = builder
                .comment("Only send visible exterior schematic blocks to the client preview.")
                .define("exteriorOnlyPreview", true);
        PREVIEW_MAX_RENDER_DISTANCE = builder
                .comment("Maximum client distance in blocks for rendering the schematic placement volume.")
                .defineInRange("previewMaxRenderDistance", 96, 16, 1024);
        PREVIEW_OPACITY = builder
                .comment("Opacity multiplier for the transparent placement volume.")
                .defineInRange("previewOpacity", 0.25D, 0.02D, 1.0D);
        ALWAYS_SHOW_BOUNDS = builder
                .comment("Always render the full schematic placement bounds while a preview is active.")
                .define("alwaysShowBounds", true);
        PREVIEW_OUTLINE_THROUGH_WALLS = builder
                .comment("Render preview outline lines through blocks and ghost geometry.")
                .define("previewOutlineThroughWalls", true);
        PREVIEW_LINE_WIDTH = builder
                .comment("Requested preview outline line width in pixels. Driver support may vary.")
                .defineInRange("previewLineWidth", 2.5D, 1.0D, 8.0D);
        PREVIEW_BUILD_BUDGET_PER_TICK = builder
                .comment("Maximum number of cached ghost blocks drawn per preview frame.")
                .defineInRange("previewBuildBudgetPerTick", 8_000, 0, 100_000);
        builder.pop();

        builder.push("terrain");
        TERRAIN_WIDTH = builder
                .comment("Default procedural terrain width in blocks.")
                .defineInRange("width", 64, 8, 512);
        TERRAIN_HEIGHT = builder
                .comment("Default procedural terrain height in blocks.")
                .defineInRange("height", 48, 6, 384);
        TERRAIN_DEPTH = builder
                .comment("Default procedural terrain depth in blocks.")
                .defineInRange("depth", 64, 8, 512);
        TERRAIN_ROUGHNESS = builder
                .comment("Procedural terrain roughness multiplier.")
                .defineInRange("roughness", 0.65D, 0.0D, 2.0D);
        TERRAIN_CAVE_DENSITY = builder
                .comment("Cave/ravine carving density for generated terrain.")
                .defineInRange("caveDensity", 0.35D, 0.0D, 1.0D);
        TERRAIN_TREE_DENSITY = builder
                .comment("Tree density for terrain presets that support vegetation.")
                .defineInRange("treeDensity", 0.035D, 0.0D, 0.5D);
        TERRAIN_SNOW_HEIGHT = builder
                .comment("Y level inside generated terrain where snow starts appearing.")
                .defineInRange("snowHeight", 34, 0, 384);
        TERRAIN_BLOCK_PALETTE = builder
                .comment("Optional comma-separated terrain palette override: top, soil, stone. Example: minecraft:grass_block,minecraft:dirt,minecraft:stone")
                .define("blockPalette", "");
        builder.pop();

        builder.push("permissions");
        OPERATOR_ONLY = builder
                .comment("Require permission level 2 for all BuildEdit commands.")
                .define("operatorOnly", true);
        builder.pop();

        SPEC = builder.build();
    }

    private BuildEditConfig() {
    }

    public static int blocksPerTick() {
        return BLOCKS_PER_TICK.get();
    }

    public static boolean enableParticles() {
        return ENABLE_PARTICLES.get();
    }

    public static boolean enableSounds() {
        return ENABLE_SOUNDS.get();
    }

    public static boolean blockWorldEditDuringPlacement() {
        return BLOCK_WORLDEDIT_DURING_PLACEMENT.get();
    }

    public static boolean enableUndo() {
        return ENABLE_UNDO.get();
    }

    public static int maxUndoHistoryPerPlayer() {
        return MAX_UNDO_HISTORY_PER_PLAYER.get();
    }

    public static int maxUndoBlocks() {
        return MAX_UNDO_BLOCKS.get();
    }

    public static int undoExpiresAfterMinutes() {
        return UNDO_EXPIRES_AFTER_MINUTES.get();
    }

    public static boolean allowAdminsUndoOthers() {
        return ALLOW_ADMINS_UNDO_OTHERS.get();
    }

    public static boolean skipChangedBlocks() {
        return SKIP_CHANGED_BLOCKS.get();
    }

    public static boolean forceRestoreChangedBlocks() {
        return FORCE_RESTORE_CHANGED_BLOCKS.get();
    }

    public static boolean playCompletionSound() {
        return PLAY_COMPLETION_SOUND.get();
    }

    public static String completionSound() {
        return COMPLETION_SOUND.get();
    }

    public static String errorSound() {
        return ERROR_SOUND.get();
    }

    public static boolean showPlacementWarning() {
        return SHOW_PLACEMENT_WARNING.get();
    }

    public static boolean ignoreAir() {
        return IGNORE_AIR.get();
    }

    public static int maxActiveBuilds() {
        return MAX_ACTIVE_BUILDS.get();
    }

    public static int maxSchematicSize() {
        return MAX_SCHEMATIC_SIZE.get();
    }

    public static int maxGhostBlocksRendered() {
        return Math.max(950_000_000, MAX_GHOST_BLOCKS_RENDERED.get());
    }

    public static int previewMaxRenderedBlocks() {
        return Math.max(950_000_000, PREVIEW_MAX_RENDERED_BLOCKS.get());
    }

    public static int shellPreviewMaxBlocks() {
        return Math.max(950_000_000, SHELL_PREVIEW_MAX_BLOCKS.get());
    }

    public static boolean exteriorOnlyPreview() {
        return EXTERIOR_ONLY_PREVIEW.get();
    }

    public static int previewMaxRenderDistance() {
        return PREVIEW_MAX_RENDER_DISTANCE.get();
    }

    public static int previewRenderDistance() {
        return previewMaxRenderDistance();
    }

    public static float previewOpacity() {
        return PREVIEW_OPACITY.get().floatValue();
    }

    public static boolean alwaysShowBounds() {
        return ALWAYS_SHOW_BOUNDS.get();
    }

    public static boolean previewOutlineThroughWalls() {
        return PREVIEW_OUTLINE_THROUGH_WALLS.get();
    }

    public static float previewLineWidth() {
        return PREVIEW_LINE_WIDTH.get().floatValue();
    }

    public static int previewBuildBudgetPerTick() {
        return PREVIEW_BUILD_BUDGET_PER_TICK.get();
    }

    public static boolean operatorOnly() {
        return OPERATOR_ONLY.get();
    }

    public static int terrainWidth() {
        return TERRAIN_WIDTH.get();
    }

    public static int terrainHeight() {
        return TERRAIN_HEIGHT.get();
    }

    public static int terrainDepth() {
        return TERRAIN_DEPTH.get();
    }

    public static double terrainRoughness() {
        return TERRAIN_ROUGHNESS.get();
    }

    public static double terrainCaveDensity() {
        return TERRAIN_CAVE_DENSITY.get();
    }

    public static double terrainTreeDensity() {
        return TERRAIN_TREE_DENSITY.get();
    }

    public static int terrainSnowHeight() {
        return TERRAIN_SNOW_HEIGHT.get();
    }

    public static String terrainBlockPalette() {
        return TERRAIN_BLOCK_PALETTE.get();
    }
}

