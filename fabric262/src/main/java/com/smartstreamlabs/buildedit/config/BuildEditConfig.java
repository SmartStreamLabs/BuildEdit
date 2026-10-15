package com.smartstreamlabs.buildedit.config;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.build.PlacementMode;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class BuildEditConfig {
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("buildedit-common.toml");
    private static int blocksPerTick = 64;
    private static boolean enableParticles = true;
    private static boolean enableSounds = true;
    private static boolean blockWorldEditDuringPlacement = true;
    private static boolean enableUndo = true;
    private static int maxUndoHistoryPerPlayer = 3;
    private static int maxUndoBlocks = 250_000;
    private static int undoExpiresAfterMinutes = 30;
    private static boolean allowAdminsUndoOthers = true;
    private static boolean skipChangedBlocks = false;
    private static boolean forceRestoreChangedBlocks = false;
    private static boolean playCompletionSound = true;
    private static String completionSound = "minecraft:entity.player.levelup";
    private static String errorSound = "minecraft:block.note_block.bass";
    private static boolean showPlacementWarning = true;
    private static boolean ignoreAir = true;
    private static int maxActiveBuilds = 4;
    private static int maxSchematicSize = 950_000_000;
    private static String defaultPlacementMode = "performance";
    private static int performanceGlobalMinBlocksPerTick = 64;
    private static int performanceGlobalMaxBlocksPerTick = 10_000;
    private static int instantMaxBlocksPerTick = 250_000;
    private static int floorByFloorDefaultHeight = 4;
    private static int maxGhostBlocksRendered = 950_000_000;
    private static int previewMaxRenderedBlocks = 950_000_000;
    private static int shellPreviewMaxBlocks = 950_000_000;
    private static boolean exteriorOnlyPreview = true;
    private static int previewMaxRenderDistance = 96;
    private static float previewOpacity = 0.25F;
    private static boolean alwaysShowBounds = true;
    private static boolean previewOutlineThroughWalls = true;
    private static float previewLineWidth = 2.5F;
    private static int previewBuildBudgetPerTick = 8_000;
    private static boolean operatorOnly = true;
    private static int terrainWidth = 64;
    private static int terrainHeight = 48;
    private static int terrainDepth = 64;
    private static double terrainRoughness = 0.65D;
    private static double terrainCaveDensity = 0.35D;
    private static double terrainTreeDensity = 0.035D;
    private static int terrainSnowHeight = 34;
    private static String terrainBlockPalette = "";
    private static int maxForestSurfaceArea = 262_144;
    private static int maxForestGeneratedBlocks = 500_000;
    private static boolean allowClientSchematicUploads = true;
    private static int schematicUploadMaxMiB = 64;
    private static int maxCollapseBlocksPerTick = 192;
    private static boolean collapseKeepDebris = true;
    private static boolean collapseDropItems = false;
    private static double collapseChanceToDeleteBlock = 0.35D;
    private static boolean collapseProtectBlockEntities = true;
    private static int collapseZoneSize = 4;
    private static int collapseZoneDelayTicks = 3;
    private static int collapseMaxActiveDebris = 192;
    private static int collapseMaxDustParticles = 900;
    private static int collapseMaxEffectGroupsPerTick = 18;
    private static int collapseEffectDistance = 128;
    private static boolean collapseCameraShake = true;
    private static final List<BuildEditConfigEntry<?>> ENTRIES = createEntries();

    private BuildEditConfig() {
    }

    public static void load() {
        try {
            if (Files.notExists(CONFIG_PATH)) {
                Files.createDirectories(CONFIG_PATH.getParent());
                Files.writeString(CONFIG_PATH, defaultConfig(), StandardCharsets.UTF_8);
            }
            apply(parse(CONFIG_PATH));
            BuildEdit.LOGGER.info("Loaded BuildEdit Fabric config from {}", CONFIG_PATH);
        } catch (IOException | RuntimeException exception) {
            BuildEdit.LOGGER.error("Failed to load BuildEdit Fabric config; using defaults.", exception);
        }
    }

    private static Map<String, String> parse(Path path) throws IOException {
        Map<String, String> values = new HashMap<>();
        String section = "";
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        for (String rawLine : lines) {
            String line = stripComment(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length() - 1).trim();
                continue;
            }
            int equals = line.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String key = line.substring(0, equals).trim();
            String value = unquote(line.substring(equals + 1).trim());
            values.put(key.toLowerCase(Locale.ROOT), value);
            if (!section.isEmpty()) {
                values.put((section + "." + key).toLowerCase(Locale.ROOT), value);
            }
        }
        return values;
    }

    private static String stripComment(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == '#' && !quoted) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static void apply(Map<String, String> values) {
        blocksPerTick = intValue(values, "blocksPerTick", blocksPerTick, 1, 100_000);
        maxActiveBuilds = intValue(values, "maxActiveBuilds", maxActiveBuilds, 1, 128);
        maxSchematicSize = intValue(values, "maxSchematicSize", maxSchematicSize, 1, 2_000_000_000);
        ignoreAir = boolValue(values, "ignoreAir", ignoreAir);
        defaultPlacementMode = stringValue(values, "defaultMode", defaultPlacementMode);
        performanceGlobalMinBlocksPerTick = intValue(values, "performanceGlobalMinBlocksPerTick", performanceGlobalMinBlocksPerTick, 1, 1_000_000);
        performanceGlobalMaxBlocksPerTick = intValue(values, "performanceGlobalMaxBlocksPerTick", performanceGlobalMaxBlocksPerTick, 1, 1_000_000);
        instantMaxBlocksPerTick = intValue(values, "instantMaxBlocksPerTick", instantMaxBlocksPerTick, 1, 2_000_000);
        floorByFloorDefaultHeight = intValue(values, "floorByFloorDefaultHeight", floorByFloorDefaultHeight, 1, 64);
        allowClientSchematicUploads = boolValue(values, "allowClientSchematicUploads", allowClientSchematicUploads);
        schematicUploadMaxMiB = intValue(values, "schematicUploadMaxMiB", schematicUploadMaxMiB, 1, 512);

        enableParticles = boolValue(values, "enableParticles", enableParticles);
        enableSounds = boolValue(values, "enableSounds", enableSounds);
        playCompletionSound = boolValue(values, "playCompletionSound", playCompletionSound);
        completionSound = stringValue(values, "completionSound", completionSound);
        errorSound = stringValue(values, "errorSound", errorSound);
        showPlacementWarning = boolValue(values, "showPlacementWarning", showPlacementWarning);

        blockWorldEditDuringPlacement = boolValue(values, "blockWorldEditDuringPlacement", blockWorldEditDuringPlacement);
        enableUndo = boolValue(values, "enableUndo", enableUndo);
        maxUndoHistoryPerPlayer = intValue(values, "maxUndoHistoryPerPlayer", maxUndoHistoryPerPlayer, 0, 50);
        maxUndoBlocks = intValue(values, "maxUndoBlocks", maxUndoBlocks, 0, 5_000_000);
        undoExpiresAfterMinutes = intValue(values, "undoExpiresAfterMinutes", undoExpiresAfterMinutes, 0, 10_080);
        allowAdminsUndoOthers = boolValue(values, "allowAdminsUndoOthers", allowAdminsUndoOthers);
        skipChangedBlocks = boolValue(values, "skipChangedBlocks", skipChangedBlocks);
        forceRestoreChangedBlocks = boolValue(values, "forceRestoreChangedBlocks", forceRestoreChangedBlocks);

        maxGhostBlocksRendered = intValue(values, "maxGhostBlocksRendered", maxGhostBlocksRendered, 0, 2_000_000_000);
        previewMaxRenderedBlocks = intValue(values, "previewMaxRenderedBlocks", previewMaxRenderedBlocks, 0, 2_000_000_000);
        shellPreviewMaxBlocks = intValue(values, "shellPreviewMaxBlocks", shellPreviewMaxBlocks, 0, 2_000_000_000);
        exteriorOnlyPreview = boolValue(values, "exteriorOnlyPreview", exteriorOnlyPreview);
        previewMaxRenderDistance = intValue(values, "previewMaxRenderDistance", previewMaxRenderDistance, 16, 1024);
        previewOpacity = floatValue(values, "previewOpacity", previewOpacity, 0.02F, 1.0F);
        alwaysShowBounds = boolValue(values, "alwaysShowBounds", alwaysShowBounds);
        previewOutlineThroughWalls = boolValue(values, "previewOutlineThroughWalls", previewOutlineThroughWalls);
        previewLineWidth = floatValue(values, "previewLineWidth", previewLineWidth, 1.0F, 8.0F);
        previewBuildBudgetPerTick = intValue(values, "previewBuildBudgetPerTick", previewBuildBudgetPerTick, 0, 100_000);

        operatorOnly = boolValue(values, "operatorOnly", operatorOnly);

        terrainWidth = intValue(values, "width", terrainWidth, 8, 512);
        terrainHeight = intValue(values, "height", terrainHeight, 6, 384);
        terrainDepth = intValue(values, "depth", terrainDepth, 8, 512);
        terrainRoughness = doubleValue(values, "roughness", terrainRoughness, 0.0D, 2.0D);
        terrainCaveDensity = doubleValue(values, "caveDensity", terrainCaveDensity, 0.0D, 1.0D);
        terrainTreeDensity = doubleValue(values, "treeDensity", terrainTreeDensity, 0.0D, 0.5D);
        terrainSnowHeight = intValue(values, "snowHeight", terrainSnowHeight, 0, 384);
        terrainBlockPalette = stringValue(values, "blockPalette", terrainBlockPalette);
        maxForestSurfaceArea = intValue(values, "maxSurfaceArea", maxForestSurfaceArea, 1, 16_000_000);
        maxForestGeneratedBlocks = intValue(values, "maxGeneratedBlocks", maxForestGeneratedBlocks, 1, 5_000_000);

        maxCollapseBlocksPerTick = intValue(values, "maxBlocksPerTick", maxCollapseBlocksPerTick, 1, 100_000);
        collapseKeepDebris = boolValue(values, "keepDebris", collapseKeepDebris);
        collapseDropItems = boolValue(values, "dropItems", collapseDropItems);
        collapseChanceToDeleteBlock = doubleValue(values, "visualDebrisSkipChance", collapseChanceToDeleteBlock, 0.0D, 1.0D);
        collapseProtectBlockEntities = boolValue(values, "protectBlockEntities", collapseProtectBlockEntities);
        collapseZoneSize = intValue(values, "zoneSize", collapseZoneSize, 1, 32);
        collapseZoneDelayTicks = intValue(values, "zoneDelayTicks", collapseZoneDelayTicks, 0, 40);
        collapseMaxActiveDebris = intValue(values, "maxActiveDebris", collapseMaxActiveDebris, 0, 2048);
        collapseMaxDustParticles = intValue(values, "maxDustParticles", collapseMaxDustParticles, 0, 10_000);
        collapseMaxEffectGroupsPerTick = intValue(values, "maxEffectGroupsPerTick", collapseMaxEffectGroupsPerTick, 1, 256);
        collapseEffectDistance = intValue(values, "effectDistance", collapseEffectDistance, 16, 512);
        collapseCameraShake = boolValue(values, "cameraShake", collapseCameraShake);
    }

    private static int intValue(Map<String, String> values, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(value(values, key, Integer.toString(fallback)).replace("_", ""))));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static float floatValue(Map<String, String> values, String key, float fallback, float min, float max) {
        try {
            return Math.max(min, Math.min(max, Float.parseFloat(value(values, key, Float.toString(fallback)))));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static double doubleValue(Map<String, String> values, String key, double fallback, double min, double max) {
        try {
            return Math.max(min, Math.min(max, Double.parseDouble(value(values, key, Double.toString(fallback)))));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static boolean boolValue(Map<String, String> values, String key, boolean fallback) {
        String value = value(values, key, Boolean.toString(fallback));
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)
                ? Boolean.parseBoolean(value)
                : fallback;
    }

    private static String stringValue(Map<String, String> values, String key, String fallback) {
        return value(values, key, fallback);
    }

    private static String value(Map<String, String> values, String key, String fallback) {
        return values.getOrDefault(key.toLowerCase(Locale.ROOT), fallback);
    }

    private static String defaultConfig() {
        return """
                # BuildEdit Fabric config

                [build]
                blocksPerTick = 64
                maxActiveBuilds = 4
                maxSchematicSize = 950000000
                ignoreAir = true

                [uploads]
                allowClientSchematicUploads = true
                schematicUploadMaxMiB = 64

                [placement]
                defaultMode = "performance"
                performanceGlobalMinBlocksPerTick = 64
                performanceGlobalMaxBlocksPerTick = 10000
                instantMaxBlocksPerTick = 250000
                floorByFloorDefaultHeight = 4

                [feedback]
                enableParticles = true
                enableSounds = true
                playCompletionSound = true
                completionSound = "minecraft:entity.player.levelup"
                errorSound = "minecraft:block.note_block.bass"
                showPlacementWarning = true

                [safety]
                blockWorldEditDuringPlacement = true
                enableUndo = true
                maxUndoHistoryPerPlayer = 3
                maxUndoBlocks = 250000
                undoExpiresAfterMinutes = 30
                allowAdminsUndoOthers = true
                skipChangedBlocks = false
                forceRestoreChangedBlocks = false

                [preview]
                maxGhostBlocksRendered = 950000000
                previewMaxRenderedBlocks = 950000000
                shellPreviewMaxBlocks = 950000000
                exteriorOnlyPreview = true
                previewMaxRenderDistance = 96
                previewOpacity = 0.25
                alwaysShowBounds = true
                previewOutlineThroughWalls = true
                previewLineWidth = 2.5
                previewBuildBudgetPerTick = 8000

                [terrain]
                width = 64
                height = 48
                depth = 64
                roughness = 0.65
                caveDensity = 0.35
                treeDensity = 0.035
                snowHeight = 34
                blockPalette = ""

                [forest]
                maxSurfaceArea = 262144
                maxGeneratedBlocks = 500000

                [collapse]
                maxBlocksPerTick = 192
                keepDebris = true
                dropItems = false
                visualDebrisSkipChance = 0.35
                protectBlockEntities = true
                zoneSize = 4
                zoneDelayTicks = 3
                maxActiveDebris = 192
                maxDustParticles = 900
                maxEffectGroupsPerTick = 18
                effectDistance = 128
                cameraShake = true

                [permissions]
                operatorOnly = true
                """;
    }

    public static int blocksPerTick() { return blocksPerTick; }
    public static boolean enableParticles() { return enableParticles; }
    public static boolean enableSounds() { return enableSounds; }
    public static boolean blockWorldEditDuringPlacement() { return blockWorldEditDuringPlacement; }
    public static boolean enableUndo() { return enableUndo; }
    public static int maxUndoHistoryPerPlayer() { return maxUndoHistoryPerPlayer; }
    public static int maxUndoBlocks() { return maxUndoBlocks; }
    public static int undoExpiresAfterMinutes() { return undoExpiresAfterMinutes; }
    public static boolean allowAdminsUndoOthers() { return allowAdminsUndoOthers; }
    public static boolean skipChangedBlocks() { return skipChangedBlocks; }
    public static boolean forceRestoreChangedBlocks() { return forceRestoreChangedBlocks; }
    public static boolean playCompletionSound() { return playCompletionSound; }
    public static String completionSound() { return completionSound; }
    public static String errorSound() { return errorSound; }
    public static boolean showPlacementWarning() { return showPlacementWarning; }
    public static boolean ignoreAir() { return ignoreAir; }
    public static int maxActiveBuilds() { return maxActiveBuilds; }
    public static int maxSchematicSize() { return maxSchematicSize; }
    public static PlacementMode defaultPlacementMode() {
        try { return PlacementMode.parse(defaultPlacementMode); }
        catch (IllegalArgumentException ignored) { return PlacementMode.PERFORMANCE; }
    }
    public static int performanceGlobalMinBlocksPerTick() { return performanceGlobalMinBlocksPerTick; }
    public static int performanceGlobalMaxBlocksPerTick() { return performanceGlobalMaxBlocksPerTick; }
    public static int instantMaxBlocksPerTick() { return instantMaxBlocksPerTick; }
    public static int floorByFloorDefaultHeight() { return floorByFloorDefaultHeight; }
    public static int maxGhostBlocksRendered() { return Math.max(950_000_000, maxGhostBlocksRendered); }
    public static int previewMaxRenderedBlocks() { return Math.max(950_000_000, previewMaxRenderedBlocks); }
    public static int shellPreviewMaxBlocks() { return Math.max(950_000_000, shellPreviewMaxBlocks); }
    public static boolean exteriorOnlyPreview() { return exteriorOnlyPreview; }
    public static int previewMaxRenderDistance() { return previewMaxRenderDistance; }
    public static int previewRenderDistance() { return previewMaxRenderDistance(); }
    public static float previewOpacity() { return previewOpacity; }
    public static boolean alwaysShowBounds() { return alwaysShowBounds; }
    public static boolean previewOutlineThroughWalls() { return previewOutlineThroughWalls; }
    public static float previewLineWidth() { return previewLineWidth; }
    public static int previewBuildBudgetPerTick() { return previewBuildBudgetPerTick; }
    public static boolean operatorOnly() { return operatorOnly; }
    public static int terrainWidth() { return terrainWidth; }
    public static int terrainHeight() { return terrainHeight; }
    public static int terrainDepth() { return terrainDepth; }
    public static double terrainRoughness() { return terrainRoughness; }
    public static double terrainCaveDensity() { return terrainCaveDensity; }
    public static double terrainTreeDensity() { return terrainTreeDensity; }
    public static int terrainSnowHeight() { return terrainSnowHeight; }
    public static String terrainBlockPalette() { return terrainBlockPalette; }
    public static int maxForestSurfaceArea() { return maxForestSurfaceArea; }
    public static int maxForestGeneratedBlocks() { return maxForestGeneratedBlocks; }
    public static boolean allowClientSchematicUploads() { return allowClientSchematicUploads; }
    public static long schematicUploadMaxBytes() { return (long) schematicUploadMaxMiB * 1024L * 1024L; }
    public static int maxCollapseBlocksPerTick() { return maxCollapseBlocksPerTick; }
    public static boolean collapseKeepDebris() { return collapseKeepDebris; }
    public static boolean collapseDropItems() { return collapseDropItems; }
    public static double collapseChanceToDeleteBlock() { return collapseChanceToDeleteBlock; }
    public static boolean collapseProtectBlockEntities() { return collapseProtectBlockEntities; }
    public static int collapseZoneSize() { return collapseZoneSize; }
    public static int collapseZoneDelayTicks() { return collapseZoneDelayTicks; }
    public static int collapseMaxActiveDebris() { return collapseMaxActiveDebris; }
    public static int collapseMaxDustParticles() { return collapseMaxDustParticles; }
    public static int collapseMaxEffectGroupsPerTick() { return collapseMaxEffectGroupsPerTick; }
    public static int collapseEffectDistance() { return collapseEffectDistance; }
    public static boolean collapseCameraShake() { return collapseCameraShake; }

    public static List<BuildEditConfigEntry<?>> entries() { return ENTRIES; }

    public static Optional<BuildEditConfigEntry<?>> entry(String id) {
        return ENTRIES.stream().filter(value -> value.id().equals(id)).findFirst();
    }

    public static Map<String, String> serializedValues() {
        Map<String, String> values = new LinkedHashMap<>();
        ENTRIES.forEach(entry -> values.put(entry.id(), entry.valueAsString()));
        return values;
    }

    public static void applySerializedChanges(Map<String, String> changes) {
        changes.forEach((id, value) -> entry(id).orElseThrow(() ->
                new IllegalArgumentException("Unknown BuildEdit configuration value: " + id)).setSerialized(value));
        save();
    }

    private static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, currentConfig(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save BuildEdit configuration.", exception);
        }
    }

    private static List<BuildEditConfigEntry<?>> createEntries() {
        return List.of(
                BuildEditConfigEntry.integer("build.blocksPerTick", BuildEditConfigCategory.BUILD, 64, 1, 100_000, () -> blocksPerTick, v -> blocksPerTick = v),
                BuildEditConfigEntry.integer("build.maxActiveBuilds", BuildEditConfigCategory.BUILD, 4, 1, 128, () -> maxActiveBuilds, v -> maxActiveBuilds = v),
                BuildEditConfigEntry.integer("build.maxSchematicSize", BuildEditConfigCategory.BUILD, 950_000_000, 1, 2_000_000_000, () -> maxSchematicSize, v -> maxSchematicSize = v),
                BuildEditConfigEntry.bool("build.ignoreAir", BuildEditConfigCategory.BUILD, true, () -> ignoreAir, v -> ignoreAir = v),
                BuildEditConfigEntry.choice("placement.defaultMode", BuildEditConfigCategory.PLACEMENT, "performance", () -> defaultPlacementMode, v -> defaultPlacementMode = v, "instant", "performance", "floor_by_floor"),
                BuildEditConfigEntry.integer("placement.performanceGlobalMinBlocksPerTick", BuildEditConfigCategory.PLACEMENT, 64, 1, 1_000_000, () -> performanceGlobalMinBlocksPerTick, v -> performanceGlobalMinBlocksPerTick = v),
                BuildEditConfigEntry.integer("placement.performanceGlobalMaxBlocksPerTick", BuildEditConfigCategory.PLACEMENT, 10_000, 1, 1_000_000, () -> performanceGlobalMaxBlocksPerTick, v -> performanceGlobalMaxBlocksPerTick = v),
                BuildEditConfigEntry.integer("placement.instantMaxBlocksPerTick", BuildEditConfigCategory.PLACEMENT, 250_000, 1, 2_000_000, () -> instantMaxBlocksPerTick, v -> instantMaxBlocksPerTick = v),
                BuildEditConfigEntry.integer("placement.floorByFloorDefaultHeight", BuildEditConfigCategory.PLACEMENT, 4, 1, 64, () -> floorByFloorDefaultHeight, v -> floorByFloorDefaultHeight = v),
                BuildEditConfigEntry.bool("feedback.enableParticles", BuildEditConfigCategory.FEEDBACK, true, () -> enableParticles, v -> enableParticles = v),
                BuildEditConfigEntry.bool("feedback.enableSounds", BuildEditConfigCategory.FEEDBACK, true, () -> enableSounds, v -> enableSounds = v),
                BuildEditConfigEntry.bool("feedback.playCompletionSound", BuildEditConfigCategory.FEEDBACK, true, () -> playCompletionSound, v -> playCompletionSound = v),
                BuildEditConfigEntry.text("feedback.completionSound", BuildEditConfigCategory.FEEDBACK, "minecraft:entity.player.levelup", () -> completionSound, v -> completionSound = v),
                BuildEditConfigEntry.text("feedback.errorSound", BuildEditConfigCategory.FEEDBACK, "minecraft:block.note_block.bass", () -> errorSound, v -> errorSound = v),
                BuildEditConfigEntry.bool("feedback.showPlacementWarning", BuildEditConfigCategory.FEEDBACK, true, () -> showPlacementWarning, v -> showPlacementWarning = v),
                BuildEditConfigEntry.bool("safety.blockWorldEditDuringPlacement", BuildEditConfigCategory.SAFETY, true, () -> blockWorldEditDuringPlacement, v -> blockWorldEditDuringPlacement = v),
                BuildEditConfigEntry.bool("safety.enableUndo", BuildEditConfigCategory.SAFETY, true, () -> enableUndo, v -> enableUndo = v),
                BuildEditConfigEntry.integer("safety.maxUndoHistoryPerPlayer", BuildEditConfigCategory.SAFETY, 3, 0, 50, () -> maxUndoHistoryPerPlayer, v -> maxUndoHistoryPerPlayer = v),
                BuildEditConfigEntry.integer("safety.maxUndoBlocks", BuildEditConfigCategory.SAFETY, 250_000, 0, 5_000_000, () -> maxUndoBlocks, v -> maxUndoBlocks = v),
                BuildEditConfigEntry.integer("safety.undoExpiresAfterMinutes", BuildEditConfigCategory.SAFETY, 30, 0, 10_080, () -> undoExpiresAfterMinutes, v -> undoExpiresAfterMinutes = v),
                BuildEditConfigEntry.bool("safety.allowAdminsUndoOthers", BuildEditConfigCategory.SAFETY, true, () -> allowAdminsUndoOthers, v -> allowAdminsUndoOthers = v),
                BuildEditConfigEntry.bool("safety.skipChangedBlocks", BuildEditConfigCategory.SAFETY, false, () -> skipChangedBlocks, v -> skipChangedBlocks = v),
                BuildEditConfigEntry.bool("safety.forceRestoreChangedBlocks", BuildEditConfigCategory.SAFETY, false, () -> forceRestoreChangedBlocks, v -> forceRestoreChangedBlocks = v),
                BuildEditConfigEntry.integer("preview.maxGhostBlocksRendered", BuildEditConfigCategory.PREVIEW, 950_000_000, 0, 2_000_000_000, () -> maxGhostBlocksRendered, v -> maxGhostBlocksRendered = v),
                BuildEditConfigEntry.integer("preview.previewMaxRenderedBlocks", BuildEditConfigCategory.PREVIEW, 950_000_000, 0, 2_000_000_000, () -> previewMaxRenderedBlocks, v -> previewMaxRenderedBlocks = v),
                BuildEditConfigEntry.integer("preview.shellPreviewMaxBlocks", BuildEditConfigCategory.PREVIEW, 950_000_000, 0, 2_000_000_000, () -> shellPreviewMaxBlocks, v -> shellPreviewMaxBlocks = v),
                BuildEditConfigEntry.bool("preview.exteriorOnlyPreview", BuildEditConfigCategory.PREVIEW, true, () -> exteriorOnlyPreview, v -> exteriorOnlyPreview = v),
                BuildEditConfigEntry.integer("preview.previewMaxRenderDistance", BuildEditConfigCategory.PREVIEW, 96, 16, 1024, () -> previewMaxRenderDistance, v -> previewMaxRenderDistance = v),
                BuildEditConfigEntry.decimal("preview.previewOpacity", BuildEditConfigCategory.PREVIEW, 0.25D, 0.02D, 1.0D, () -> (double) previewOpacity, v -> previewOpacity = v.floatValue()),
                BuildEditConfigEntry.bool("preview.alwaysShowBounds", BuildEditConfigCategory.PREVIEW, true, () -> alwaysShowBounds, v -> alwaysShowBounds = v),
                BuildEditConfigEntry.bool("preview.previewOutlineThroughWalls", BuildEditConfigCategory.PREVIEW, true, () -> previewOutlineThroughWalls, v -> previewOutlineThroughWalls = v),
                BuildEditConfigEntry.decimal("preview.previewLineWidth", BuildEditConfigCategory.PREVIEW, 2.5D, 1.0D, 8.0D, () -> (double) previewLineWidth, v -> previewLineWidth = v.floatValue()),
                BuildEditConfigEntry.integer("preview.previewBuildBudgetPerTick", BuildEditConfigCategory.PREVIEW, 8_000, 0, 100_000, () -> previewBuildBudgetPerTick, v -> previewBuildBudgetPerTick = v),
                BuildEditConfigEntry.integer("terrain.width", BuildEditConfigCategory.TERRAIN, 64, 8, 512, () -> terrainWidth, v -> terrainWidth = v),
                BuildEditConfigEntry.integer("terrain.height", BuildEditConfigCategory.TERRAIN, 48, 6, 384, () -> terrainHeight, v -> terrainHeight = v),
                BuildEditConfigEntry.integer("terrain.depth", BuildEditConfigCategory.TERRAIN, 64, 8, 512, () -> terrainDepth, v -> terrainDepth = v),
                BuildEditConfigEntry.decimal("terrain.roughness", BuildEditConfigCategory.TERRAIN, 0.65D, 0.0D, 2.0D, () -> terrainRoughness, v -> terrainRoughness = v),
                BuildEditConfigEntry.decimal("terrain.caveDensity", BuildEditConfigCategory.TERRAIN, 0.35D, 0.0D, 1.0D, () -> terrainCaveDensity, v -> terrainCaveDensity = v),
                BuildEditConfigEntry.decimal("terrain.treeDensity", BuildEditConfigCategory.TERRAIN, 0.035D, 0.0D, 0.5D, () -> terrainTreeDensity, v -> terrainTreeDensity = v),
                BuildEditConfigEntry.integer("terrain.snowHeight", BuildEditConfigCategory.TERRAIN, 34, 0, 384, () -> terrainSnowHeight, v -> terrainSnowHeight = v),
                BuildEditConfigEntry.text("terrain.blockPalette", BuildEditConfigCategory.TERRAIN, "", () -> terrainBlockPalette, v -> terrainBlockPalette = v),
                BuildEditConfigEntry.integer("forest.maxSurfaceArea", BuildEditConfigCategory.FOREST, 262_144, 1, 16_000_000, () -> maxForestSurfaceArea, v -> maxForestSurfaceArea = v),
                BuildEditConfigEntry.integer("forest.maxGeneratedBlocks", BuildEditConfigCategory.FOREST, 500_000, 1, 5_000_000, () -> maxForestGeneratedBlocks, v -> maxForestGeneratedBlocks = v),
                BuildEditConfigEntry.integer("collapse.maxBlocksPerTick", BuildEditConfigCategory.PLACEMENT, 192, 1, 100_000, () -> maxCollapseBlocksPerTick, v -> maxCollapseBlocksPerTick = v),
                BuildEditConfigEntry.bool("collapse.keepDebris", BuildEditConfigCategory.FEEDBACK, true, () -> collapseKeepDebris, v -> collapseKeepDebris = v),
                BuildEditConfigEntry.bool("collapse.dropItems", BuildEditConfigCategory.SAFETY, false, () -> collapseDropItems, v -> collapseDropItems = v),
                BuildEditConfigEntry.decimal("collapse.visualDebrisSkipChance", BuildEditConfigCategory.FEEDBACK, 0.35D, 0.0D, 1.0D, () -> collapseChanceToDeleteBlock, v -> collapseChanceToDeleteBlock = v),
                BuildEditConfigEntry.bool("collapse.protectBlockEntities", BuildEditConfigCategory.SAFETY, true, () -> collapseProtectBlockEntities, v -> collapseProtectBlockEntities = v),
                BuildEditConfigEntry.integer("collapse.zoneSize", BuildEditConfigCategory.PLACEMENT, 4, 1, 32, () -> collapseZoneSize, v -> collapseZoneSize = v),
                BuildEditConfigEntry.integer("collapse.zoneDelayTicks", BuildEditConfigCategory.PLACEMENT, 3, 0, 40, () -> collapseZoneDelayTicks, v -> collapseZoneDelayTicks = v),
                BuildEditConfigEntry.integer("collapse.maxActiveDebris", BuildEditConfigCategory.FEEDBACK, 192, 0, 2048, () -> collapseMaxActiveDebris, v -> collapseMaxActiveDebris = v),
                BuildEditConfigEntry.integer("collapse.maxDustParticles", BuildEditConfigCategory.FEEDBACK, 900, 0, 10_000, () -> collapseMaxDustParticles, v -> collapseMaxDustParticles = v),
                BuildEditConfigEntry.integer("collapse.maxEffectGroupsPerTick", BuildEditConfigCategory.PLACEMENT, 18, 1, 256, () -> collapseMaxEffectGroupsPerTick, v -> collapseMaxEffectGroupsPerTick = v),
                BuildEditConfigEntry.integer("collapse.effectDistance", BuildEditConfigCategory.FEEDBACK, 128, 16, 512, () -> collapseEffectDistance, v -> collapseEffectDistance = v),
                BuildEditConfigEntry.bool("collapse.cameraShake", BuildEditConfigCategory.FEEDBACK, true, () -> collapseCameraShake, v -> collapseCameraShake = v),
                BuildEditConfigEntry.bool("permissions.operatorOnly", BuildEditConfigCategory.PERMISSIONS, true, () -> operatorOnly, v -> operatorOnly = v)
        );
    }

    private static String currentConfig() {
        return "# BuildEdit Fabric config\n\n"
                + "[build]\nblocksPerTick = " + blocksPerTick + "\nmaxActiveBuilds = " + maxActiveBuilds
                + "\nmaxSchematicSize = " + maxSchematicSize + "\nignoreAir = " + ignoreAir + "\n\n"
                + "[uploads]\nallowClientSchematicUploads = " + allowClientSchematicUploads
                + "\nschematicUploadMaxMiB = " + schematicUploadMaxMiB + "\n\n"
                + "[placement]\ndefaultMode = \"" + defaultPlacementMode + "\"\nperformanceGlobalMinBlocksPerTick = " + performanceGlobalMinBlocksPerTick
                + "\nperformanceGlobalMaxBlocksPerTick = " + performanceGlobalMaxBlocksPerTick
                + "\ninstantMaxBlocksPerTick = " + instantMaxBlocksPerTick + "\nfloorByFloorDefaultHeight = " + floorByFloorDefaultHeight + "\n\n"
                + "[feedback]\nenableParticles = " + enableParticles + "\nenableSounds = " + enableSounds
                + "\nplayCompletionSound = " + playCompletionSound + "\ncompletionSound = \"" + completionSound
                + "\"\nerrorSound = \"" + errorSound + "\"\nshowPlacementWarning = " + showPlacementWarning + "\n\n"
                + "[safety]\nblockWorldEditDuringPlacement = " + blockWorldEditDuringPlacement + "\nenableUndo = " + enableUndo
                + "\nmaxUndoHistoryPerPlayer = " + maxUndoHistoryPerPlayer + "\nmaxUndoBlocks = " + maxUndoBlocks
                + "\nundoExpiresAfterMinutes = " + undoExpiresAfterMinutes + "\nallowAdminsUndoOthers = " + allowAdminsUndoOthers
                + "\nskipChangedBlocks = " + skipChangedBlocks + "\nforceRestoreChangedBlocks = " + forceRestoreChangedBlocks + "\n\n"
                + "[preview]\nmaxGhostBlocksRendered = " + maxGhostBlocksRendered + "\npreviewMaxRenderedBlocks = " + previewMaxRenderedBlocks
                + "\nshellPreviewMaxBlocks = " + shellPreviewMaxBlocks + "\nexteriorOnlyPreview = " + exteriorOnlyPreview
                + "\npreviewMaxRenderDistance = " + previewMaxRenderDistance + "\npreviewOpacity = " + previewOpacity
                + "\nalwaysShowBounds = " + alwaysShowBounds + "\npreviewOutlineThroughWalls = " + previewOutlineThroughWalls
                + "\npreviewLineWidth = " + previewLineWidth + "\npreviewBuildBudgetPerTick = " + previewBuildBudgetPerTick + "\n\n"
                + "[terrain]\nwidth = " + terrainWidth + "\nheight = " + terrainHeight + "\ndepth = " + terrainDepth
                + "\nroughness = " + terrainRoughness + "\ncaveDensity = " + terrainCaveDensity + "\ntreeDensity = " + terrainTreeDensity
                + "\nsnowHeight = " + terrainSnowHeight + "\nblockPalette = \"" + terrainBlockPalette + "\"\n\n"
                + "[forest]\nmaxSurfaceArea = " + maxForestSurfaceArea + "\nmaxGeneratedBlocks = " + maxForestGeneratedBlocks + "\n\n"
                + "[collapse]\nmaxBlocksPerTick = " + maxCollapseBlocksPerTick + "\nkeepDebris = " + collapseKeepDebris
                + "\ndropItems = " + collapseDropItems + "\nvisualDebrisSkipChance = " + collapseChanceToDeleteBlock
                + "\nprotectBlockEntities = " + collapseProtectBlockEntities + "\nzoneSize = " + collapseZoneSize
                + "\nzoneDelayTicks = " + collapseZoneDelayTicks + "\nmaxActiveDebris = " + collapseMaxActiveDebris
                + "\nmaxDustParticles = " + collapseMaxDustParticles + "\nmaxEffectGroupsPerTick = " + collapseMaxEffectGroupsPerTick
                + "\neffectDistance = " + collapseEffectDistance + "\ncameraShake = " + collapseCameraShake + "\n\n"
                + "[permissions]\noperatorOnly = " + operatorOnly + "\n";
    }
}
