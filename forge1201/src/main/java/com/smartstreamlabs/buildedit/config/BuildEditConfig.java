package com.smartstreamlabs.buildedit.config;

import com.smartstreamlabs.buildedit.build.PlacementMode;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class BuildEditConfig {
    public static final ForgeConfigSpec SPEC;
    private static final List<BuildEditConfigEntry<?>> ENTRIES;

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
    private static final ForgeConfigSpec.ConfigValue<String> DEFAULT_PLACEMENT_MODE;
    private static final ForgeConfigSpec.IntValue PERFORMANCE_GLOBAL_MIN_BLOCKS_PER_TICK;
    private static final ForgeConfigSpec.IntValue PERFORMANCE_GLOBAL_MAX_BLOCKS_PER_TICK;
    private static final ForgeConfigSpec.IntValue INSTANT_MAX_BLOCKS_PER_TICK;
    private static final ForgeConfigSpec.IntValue FLOOR_BY_FLOOR_DEFAULT_HEIGHT;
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
    private static final ForgeConfigSpec.IntValue MAX_FOREST_SURFACE_AREA;
    private static final ForgeConfigSpec.IntValue MAX_FOREST_GENERATED_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue ALLOW_CLIENT_SCHEMATIC_UPLOADS;
    private static final ForgeConfigSpec.IntValue SCHEMATIC_UPLOAD_MAX_MIB;
    private static final ForgeConfigSpec.IntValue MAX_COLLAPSE_BLOCKS_PER_TICK;
    private static final ForgeConfigSpec.BooleanValue COLLAPSE_KEEP_DEBRIS;
    private static final ForgeConfigSpec.BooleanValue COLLAPSE_DROP_ITEMS;
    private static final ForgeConfigSpec.DoubleValue COLLAPSE_CHANCE_TO_DELETE_BLOCK;
    private static final ForgeConfigSpec.BooleanValue COLLAPSE_PROTECT_BLOCK_ENTITIES;
    private static final ForgeConfigSpec.IntValue COLLAPSE_ZONE_SIZE;
    private static final ForgeConfigSpec.IntValue COLLAPSE_ZONE_DELAY_TICKS;
    private static final ForgeConfigSpec.IntValue COLLAPSE_MAX_ACTIVE_DEBRIS;
    private static final ForgeConfigSpec.IntValue COLLAPSE_MAX_DUST_PARTICLES;
    private static final ForgeConfigSpec.IntValue COLLAPSE_MAX_EFFECT_GROUPS_PER_TICK;
    private static final ForgeConfigSpec.IntValue COLLAPSE_EFFECT_DISTANCE;
    private static final ForgeConfigSpec.BooleanValue COLLAPSE_CAMERA_SHAKE;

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

        builder.push("uploads");
        ALLOW_CLIENT_SCHEMATIC_UPLOADS = builder
                .comment("Allow players to upload supported BuildEdit files into their own private library.")
                .define("allowClientSchematicUploads", true);
        SCHEMATIC_UPLOAD_MAX_MIB = builder
                .comment("Maximum accepted client schematic upload size in MiB.")
                .defineInRange("schematicUploadMaxMiB", 64, 1, 512);
        builder.pop();

        builder.push("placement");
        DEFAULT_PLACEMENT_MODE = builder
                .comment("Default BuildEdit execution mode for players without a saved preference. Performance is the safe default; Instant must be selected explicitly.")
                .define("defaultMode", "performance");
        PERFORMANCE_GLOBAL_MIN_BLOCKS_PER_TICK = builder
                .comment("Minimum total global block budget while adaptive PERFORMANCE placement is throttled.")
                .defineInRange("performanceGlobalMinBlocksPerTick", 64, 1, 1_000_000);
        PERFORMANCE_GLOBAL_MAX_BLOCKS_PER_TICK = builder
                .comment("Maximum total global block budget shared fairly by PERFORMANCE operations.")
                .defineInRange("performanceGlobalMaxBlocksPerTick", 10_000, 1, 1_000_000);
        INSTANT_MAX_BLOCKS_PER_TICK = builder
                .comment("Safety cap for INSTANT operations. Small edits still complete in one tick.")
                .defineInRange("instantMaxBlocksPerTick", 250_000, 1, 2_000_000);
        FLOOR_BY_FLOOR_DEFAULT_HEIGHT = builder
                .comment("Default floor height in blocks for the Floor by Floor placement mode. Players can override it per placement.")
                .defineInRange("floorByFloorDefaultHeight", 4, 1, 64);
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
                .comment("Maximum number of ghost blocks tessellated into cached preview sections per render frame. Set to 0 to pause cache construction.")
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

        builder.push("forest");
        MAX_FOREST_SURFACE_AREA = builder
                .comment("Maximum Pos1/Pos2 X/Z surface area scanned by one forest preview.")
                .defineInRange("maxSurfaceArea", 262_144, 1, 16_000_000);
        MAX_FOREST_GENERATED_BLOCKS = builder
                .comment("Maximum generated forest blocks allowed in one preview before confirmation.")
                .defineInRange("maxGeneratedBlocks", 500_000, 1, 5_000_000);
        builder.pop();

        builder.push("collapse");
        MAX_COLLAPSE_BLOCKS_PER_TICK = builder.comment("Maximum collapse world changes requested per tick.")
                .defineInRange("maxBlocksPerTick", 192, 1, 100_000);
        COLLAPSE_KEEP_DEBRIS = builder.comment("Render bounded client-side debris using original block models.")
                .define("keepDebris", true);
        COLLAPSE_DROP_ITEMS = builder.comment("Drop block items while collapsing. Disabled avoids item-entity storms.")
                .define("dropItems", false);
        COLLAPSE_CHANCE_TO_DELETE_BLOCK = builder.comment("Chance that a removed block has no visual debris representation.")
                .defineInRange("visualDebrisSkipChance", 0.35D, 0.0D, 1.0D);
        COLLAPSE_PROTECT_BLOCK_ENTITIES = builder.comment("Protect chests, machines and all other block entities by default.")
                .define("protectBlockEntities", true);
        COLLAPSE_ZONE_SIZE = builder.comment("Thickness in blocks of each sequential fracture wave.")
                .defineInRange("zoneSize", 4, 1, 32);
        COLLAPSE_ZONE_DELAY_TICKS = builder.comment("Pause between neighbouring fracture zones for a chain reaction.")
                .defineInRange("zoneDelayTicks", 3, 0, 40);
        COLLAPSE_MAX_ACTIVE_DEBRIS = builder.comment("Client cap for composite visual debris chunks.")
                .defineInRange("maxActiveDebris", 192, 0, 2048);
        COLLAPSE_MAX_DUST_PARTICLES = builder.comment("Client cap for custom dust billboards.")
                .defineInRange("maxDustParticles", 900, 0, 10_000);
        COLLAPSE_MAX_EFFECT_GROUPS_PER_TICK = builder.comment("Network/render cap for new debris groups per server tick.")
                .defineInRange("maxEffectGroupsPerTick", 18, 1, 256);
        COLLAPSE_EFFECT_DISTANCE = builder.comment("Maximum distance at which collapse effects are synchronized and rendered.")
                .defineInRange("effectDistance", 128, 16, 512);
        COLLAPSE_CAMERA_SHAKE = builder.comment("Enable subtle distance-scaled camera shake for major impacts.")
                .define("cameraShake", true);
        builder.pop();

        builder.push("permissions");
        OPERATOR_ONLY = builder
                .comment("Require permission level 2 for all BuildEdit commands.")
                .define("operatorOnly", true);
        builder.pop();

        SPEC = builder.build();
        ENTRIES = List.of(
                BuildEditConfigEntry.integer("build.blocksPerTick", BuildEditConfigCategory.BUILD,
                        BLOCKS_PER_TICK, 1, 100_000),
                BuildEditConfigEntry.integer("build.maxActiveBuilds", BuildEditConfigCategory.BUILD,
                        MAX_ACTIVE_BUILDS, 1, 128),
                BuildEditConfigEntry.integer("build.maxSchematicSize", BuildEditConfigCategory.BUILD,
                        MAX_SCHEMATIC_SIZE, 1, 2_000_000_000),
                BuildEditConfigEntry.bool("build.ignoreAir", BuildEditConfigCategory.BUILD, IGNORE_AIR),

                BuildEditConfigEntry.choice("placement.defaultMode", BuildEditConfigCategory.PLACEMENT,
                        DEFAULT_PLACEMENT_MODE, "instant", "performance", "floor_by_floor"),
                BuildEditConfigEntry.integer("placement.performanceGlobalMinBlocksPerTick", BuildEditConfigCategory.PLACEMENT,
                        PERFORMANCE_GLOBAL_MIN_BLOCKS_PER_TICK, 1, 1_000_000),
                BuildEditConfigEntry.integer("placement.performanceGlobalMaxBlocksPerTick", BuildEditConfigCategory.PLACEMENT,
                        PERFORMANCE_GLOBAL_MAX_BLOCKS_PER_TICK, 1, 1_000_000),
                BuildEditConfigEntry.integer("placement.instantMaxBlocksPerTick", BuildEditConfigCategory.PLACEMENT,
                        INSTANT_MAX_BLOCKS_PER_TICK, 1, 2_000_000),
                BuildEditConfigEntry.integer("placement.floorByFloorDefaultHeight", BuildEditConfigCategory.PLACEMENT,
                        FLOOR_BY_FLOOR_DEFAULT_HEIGHT, 1, 64),

                BuildEditConfigEntry.bool("feedback.enableParticles", BuildEditConfigCategory.FEEDBACK, ENABLE_PARTICLES),
                BuildEditConfigEntry.bool("feedback.enableSounds", BuildEditConfigCategory.FEEDBACK, ENABLE_SOUNDS),
                BuildEditConfigEntry.bool("feedback.playCompletionSound", BuildEditConfigCategory.FEEDBACK,
                        PLAY_COMPLETION_SOUND),
                BuildEditConfigEntry.text("feedback.completionSound", BuildEditConfigCategory.FEEDBACK, COMPLETION_SOUND),
                BuildEditConfigEntry.text("feedback.errorSound", BuildEditConfigCategory.FEEDBACK, ERROR_SOUND),
                BuildEditConfigEntry.bool("feedback.showPlacementWarning", BuildEditConfigCategory.FEEDBACK,
                        SHOW_PLACEMENT_WARNING),

                BuildEditConfigEntry.bool("safety.blockWorldEditDuringPlacement", BuildEditConfigCategory.SAFETY,
                        BLOCK_WORLDEDIT_DURING_PLACEMENT),
                BuildEditConfigEntry.bool("safety.enableUndo", BuildEditConfigCategory.SAFETY, ENABLE_UNDO),
                BuildEditConfigEntry.integer("safety.maxUndoHistoryPerPlayer", BuildEditConfigCategory.SAFETY,
                        MAX_UNDO_HISTORY_PER_PLAYER, 0, 50),
                BuildEditConfigEntry.integer("safety.maxUndoBlocks", BuildEditConfigCategory.SAFETY,
                        MAX_UNDO_BLOCKS, 0, 5_000_000),
                BuildEditConfigEntry.integer("safety.undoExpiresAfterMinutes", BuildEditConfigCategory.SAFETY,
                        UNDO_EXPIRES_AFTER_MINUTES, 0, 10_080),
                BuildEditConfigEntry.bool("safety.allowAdminsUndoOthers", BuildEditConfigCategory.SAFETY,
                        ALLOW_ADMINS_UNDO_OTHERS),
                BuildEditConfigEntry.bool("safety.skipChangedBlocks", BuildEditConfigCategory.SAFETY, SKIP_CHANGED_BLOCKS),
                BuildEditConfigEntry.bool("safety.forceRestoreChangedBlocks", BuildEditConfigCategory.SAFETY,
                        FORCE_RESTORE_CHANGED_BLOCKS),

                BuildEditConfigEntry.integer("preview.maxGhostBlocksRendered", BuildEditConfigCategory.PREVIEW,
                        MAX_GHOST_BLOCKS_RENDERED, 0, 2_000_000_000),
                BuildEditConfigEntry.integer("preview.previewMaxRenderedBlocks", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_MAX_RENDERED_BLOCKS, 0, 2_000_000_000),
                BuildEditConfigEntry.integer("preview.shellPreviewMaxBlocks", BuildEditConfigCategory.PREVIEW,
                        SHELL_PREVIEW_MAX_BLOCKS, 0, 2_000_000_000),
                BuildEditConfigEntry.bool("preview.exteriorOnlyPreview", BuildEditConfigCategory.PREVIEW,
                        EXTERIOR_ONLY_PREVIEW),
                BuildEditConfigEntry.integer("preview.previewMaxRenderDistance", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_MAX_RENDER_DISTANCE, 16, 1_024),
                BuildEditConfigEntry.decimal("preview.previewOpacity", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_OPACITY, 0.02D, 1.0D),
                BuildEditConfigEntry.bool("preview.alwaysShowBounds", BuildEditConfigCategory.PREVIEW, ALWAYS_SHOW_BOUNDS),
                BuildEditConfigEntry.bool("preview.previewOutlineThroughWalls", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_OUTLINE_THROUGH_WALLS),
                BuildEditConfigEntry.decimal("preview.previewLineWidth", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_LINE_WIDTH, 1.0D, 8.0D),
                BuildEditConfigEntry.integer("preview.previewBuildBudgetPerTick", BuildEditConfigCategory.PREVIEW,
                        PREVIEW_BUILD_BUDGET_PER_TICK, 0, 100_000),

                BuildEditConfigEntry.integer("terrain.width", BuildEditConfigCategory.TERRAIN, TERRAIN_WIDTH, 8, 512),
                BuildEditConfigEntry.integer("terrain.height", BuildEditConfigCategory.TERRAIN, TERRAIN_HEIGHT, 6, 384),
                BuildEditConfigEntry.integer("terrain.depth", BuildEditConfigCategory.TERRAIN, TERRAIN_DEPTH, 8, 512),
                BuildEditConfigEntry.decimal("terrain.roughness", BuildEditConfigCategory.TERRAIN,
                        TERRAIN_ROUGHNESS, 0.0D, 2.0D),
                BuildEditConfigEntry.decimal("terrain.caveDensity", BuildEditConfigCategory.TERRAIN,
                        TERRAIN_CAVE_DENSITY, 0.0D, 1.0D),
                BuildEditConfigEntry.decimal("terrain.treeDensity", BuildEditConfigCategory.TERRAIN,
                        TERRAIN_TREE_DENSITY, 0.0D, 0.5D),
                BuildEditConfigEntry.integer("terrain.snowHeight", BuildEditConfigCategory.TERRAIN,
                        TERRAIN_SNOW_HEIGHT, 0, 384),
                BuildEditConfigEntry.text("terrain.blockPalette", BuildEditConfigCategory.TERRAIN, TERRAIN_BLOCK_PALETTE),

                BuildEditConfigEntry.integer("forest.maxSurfaceArea", BuildEditConfigCategory.FOREST,
                        MAX_FOREST_SURFACE_AREA, 1, 16_000_000),
                BuildEditConfigEntry.integer("forest.maxGeneratedBlocks", BuildEditConfigCategory.FOREST,
                        MAX_FOREST_GENERATED_BLOCKS, 1, 5_000_000),

                BuildEditConfigEntry.integer("collapse.maxBlocksPerTick", BuildEditConfigCategory.PLACEMENT,
                        MAX_COLLAPSE_BLOCKS_PER_TICK, 1, 100_000),
                BuildEditConfigEntry.bool("collapse.keepDebris", BuildEditConfigCategory.FEEDBACK, COLLAPSE_KEEP_DEBRIS),
                BuildEditConfigEntry.bool("collapse.dropItems", BuildEditConfigCategory.SAFETY, COLLAPSE_DROP_ITEMS),
                BuildEditConfigEntry.decimal("collapse.visualDebrisSkipChance", BuildEditConfigCategory.FEEDBACK,
                        COLLAPSE_CHANCE_TO_DELETE_BLOCK, 0.0D, 1.0D),
                BuildEditConfigEntry.bool("collapse.protectBlockEntities", BuildEditConfigCategory.SAFETY,
                        COLLAPSE_PROTECT_BLOCK_ENTITIES),
                BuildEditConfigEntry.integer("collapse.zoneSize", BuildEditConfigCategory.PLACEMENT,
                        COLLAPSE_ZONE_SIZE, 1, 32),
                BuildEditConfigEntry.integer("collapse.zoneDelayTicks", BuildEditConfigCategory.PLACEMENT,
                        COLLAPSE_ZONE_DELAY_TICKS, 0, 40),
                BuildEditConfigEntry.integer("collapse.maxActiveDebris", BuildEditConfigCategory.FEEDBACK,
                        COLLAPSE_MAX_ACTIVE_DEBRIS, 0, 2048),
                BuildEditConfigEntry.integer("collapse.maxDustParticles", BuildEditConfigCategory.FEEDBACK,
                        COLLAPSE_MAX_DUST_PARTICLES, 0, 10_000),
                BuildEditConfigEntry.integer("collapse.maxEffectGroupsPerTick", BuildEditConfigCategory.PLACEMENT,
                        COLLAPSE_MAX_EFFECT_GROUPS_PER_TICK, 1, 256),
                BuildEditConfigEntry.integer("collapse.effectDistance", BuildEditConfigCategory.FEEDBACK,
                        COLLAPSE_EFFECT_DISTANCE, 16, 512),
                BuildEditConfigEntry.bool("collapse.cameraShake", BuildEditConfigCategory.FEEDBACK,
                        COLLAPSE_CAMERA_SHAKE),

                BuildEditConfigEntry.bool("permissions.operatorOnly", BuildEditConfigCategory.PERMISSIONS, OPERATOR_ONLY)
        );
    }

    private BuildEditConfig() {
    }

    /** All values defined by this mod's real Forge common configuration, in display order. */
    public static List<BuildEditConfigEntry<?>> entries() {
        return ENTRIES;
    }

    public static Optional<BuildEditConfigEntry<?>> entry(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    public static Map<String, String> serializedValues() {
        Map<String, String> values = new LinkedHashMap<>();
        for (BuildEditConfigEntry<?> entry : ENTRIES) {
            values.put(entry.id(), entry.valueAsString());
        }
        return values;
    }

    /** Validates the complete batch before updating the existing config values and saving their TOML file. */
    public static void applySerializedChanges(Map<String, String> changes) {
        for (Map.Entry<String, String> change : changes.entrySet()) {
            BuildEditConfigEntry<?> entry = entry(change.getKey())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown BuildEdit config setting: " + change.getKey()));
            String error = entry.validate(change.getValue());
            if (error != null) {
                throw new IllegalArgumentException(entry.id() + ": " + error);
            }
        }
        for (Map.Entry<String, String> change : changes.entrySet()) {
            entry(change.getKey()).orElseThrow().setSerialized(change.getValue());
        }
        SPEC.save();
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

    public static PlacementMode defaultPlacementMode() {
        try {
            return PlacementMode.parse(DEFAULT_PLACEMENT_MODE.get());
        } catch (IllegalArgumentException ignored) {
            return PlacementMode.PERFORMANCE;
        }
    }

    public static int performanceGlobalMinBlocksPerTick() {
        return PERFORMANCE_GLOBAL_MIN_BLOCKS_PER_TICK.get();
    }

    public static int performanceGlobalMaxBlocksPerTick() {
        return Math.max(performanceGlobalMinBlocksPerTick(), PERFORMANCE_GLOBAL_MAX_BLOCKS_PER_TICK.get());
    }

    public static int instantMaxBlocksPerTick() {
        return INSTANT_MAX_BLOCKS_PER_TICK.get();
    }

    public static int floorByFloorDefaultHeight() {
        return FLOOR_BY_FLOOR_DEFAULT_HEIGHT.get();
    }

    public static int maxCollapseBlocksPerTick() { return MAX_COLLAPSE_BLOCKS_PER_TICK.get(); }
    public static boolean collapseKeepDebris() { return COLLAPSE_KEEP_DEBRIS.get(); }
    public static boolean collapseDropItems() { return COLLAPSE_DROP_ITEMS.get(); }
    public static double collapseChanceToDeleteBlock() { return COLLAPSE_CHANCE_TO_DELETE_BLOCK.get(); }
    public static boolean collapseProtectBlockEntities() { return COLLAPSE_PROTECT_BLOCK_ENTITIES.get(); }
    public static int collapseZoneSize() { return COLLAPSE_ZONE_SIZE.get(); }
    public static int collapseZoneDelayTicks() { return COLLAPSE_ZONE_DELAY_TICKS.get(); }
    public static int collapseMaxActiveDebris() { return COLLAPSE_MAX_ACTIVE_DEBRIS.get(); }
    public static int collapseMaxDustParticles() { return COLLAPSE_MAX_DUST_PARTICLES.get(); }
    public static int collapseMaxEffectGroupsPerTick() { return COLLAPSE_MAX_EFFECT_GROUPS_PER_TICK.get(); }
    public static int collapseEffectDistance() { return COLLAPSE_EFFECT_DISTANCE.get(); }
    public static boolean collapseCameraShake() { return COLLAPSE_CAMERA_SHAKE.get(); }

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

    public static int maxForestSurfaceArea() {
        return MAX_FOREST_SURFACE_AREA.get();
    }

    public static int maxForestGeneratedBlocks() {
        return MAX_FOREST_GENERATED_BLOCKS.get();
    }

    public static boolean allowClientSchematicUploads() { return ALLOW_CLIENT_SCHEMATIC_UPLOADS.get(); }
    public static long schematicUploadMaxBytes() { return SCHEMATIC_UPLOAD_MAX_MIB.get().longValue() * 1024L * 1024L; }
}

