package com.smartstreamlabs.buildedit.road;

import com.smartstreamlabs.buildedit.BuildEditException;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Immutable, validated settings collected by the Road Settings screen. */
public record RoadSettings(
        ResourceLocation roadBlockId,
        int width,
        RoadPathMode pathMode,
        RoadTerrainMode terrainMode,
        int maxSlopeRun,
        boolean sidewalk,
        ResourceLocation sidewalkBlockId,
        int sidewalkWidth,
        boolean supportFill,
        ResourceLocation foundationBlockId,
        int maxFillDepth,
        boolean cutTerrain,
        int clearanceHeight,
        boolean streetlights,
        int lampSpacing,
        long seed
) {
    public static final int DEFAULT_WIDTH = 5;
    public static final int DEFAULT_MAX_SLOPE_RUN = 4;
    public static final int DEFAULT_MAX_FILL_DEPTH = 8;
    public static final int DEFAULT_CLEARANCE_HEIGHT = 4;
    public static final int DEFAULT_LAMP_SPACING = 16;

    public RoadSettings {
        roadBlockId = roadBlockId == null ? BuiltInRegistries.BLOCK.getKey(Blocks.BLACK_CONCRETE) : roadBlockId;
        sidewalkBlockId = sidewalkBlockId == null ? BuiltInRegistries.BLOCK.getKey(Blocks.SMOOTH_STONE) : sidewalkBlockId;
        foundationBlockId = foundationBlockId == null ? BuiltInRegistries.BLOCK.getKey(Blocks.STONE) : foundationBlockId;
        pathMode = pathMode == null ? RoadPathMode.STRAIGHT : pathMode;
        terrainMode = terrainMode == null ? RoadTerrainMode.SMOOTH : terrainMode;
    }

    public static RoadSettings defaults(ResourceLocation roadBlockId, long seed) {
        return new RoadSettings(roadBlockId, DEFAULT_WIDTH, RoadPathMode.STRAIGHT, RoadTerrainMode.SMOOTH,
                DEFAULT_MAX_SLOPE_RUN, false, BuiltInRegistries.BLOCK.getKey(Blocks.SMOOTH_STONE), 2,
                true, BuiltInRegistries.BLOCK.getKey(Blocks.STONE), DEFAULT_MAX_FILL_DEPTH,
                true, DEFAULT_CLEARANCE_HEIGHT, false, DEFAULT_LAMP_SPACING, seed);
    }

    public void validate() throws BuildEditException {
        validatePlaceableBlock(roadBlockId, "road");
        if (sidewalk) {
            validatePlaceableBlock(sidewalkBlockId, "sidewalk");
        }
        if (supportFill) {
            validatePlaceableBlock(foundationBlockId, "foundation");
        }
        if (width < 1 || width > 63 || width % 2 == 0) {
            throw new BuildEditException("Road width must be an odd number from 1 to 63.");
        }
        if (sidewalkWidth < 1 || sidewalkWidth > 16) {
            throw new BuildEditException("Sidewalk width must be between 1 and 16.");
        }
        if (maxSlopeRun < 1 || maxSlopeRun > 32) {
            throw new BuildEditException("Maximum slope must be from 1:1 to 1:32.");
        }
        if (maxFillDepth < 0 || maxFillDepth > 64) {
            throw new BuildEditException("Maximum fill depth must be between 0 and 64.");
        }
        if (clearanceHeight < 0 || clearanceHeight > 32) {
            throw new BuildEditException("Clearance height must be between 0 and 32.");
        }
        if (lampSpacing < 4 || lampSpacing > 512) {
            throw new BuildEditException("Streetlight spacing must be between 4 and 512.");
        }
    }

    public Block roadBlock() {
        return BuiltInRegistries.BLOCK.get(roadBlockId);
    }

    public Block sidewalkBlock() {
        return BuiltInRegistries.BLOCK.get(sidewalkBlockId);
    }

    public Block foundationBlock() {
        return BuiltInRegistries.BLOCK.get(foundationBlockId);
    }

    public static void validatePlaceableBlock(ResourceLocation id, String role) throws BuildEditException {
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            String value = id == null ? "" : id.toString();
            throw new BuildEditException("Unknown block '" + value + "'.");
        }
        if (BuiltInRegistries.BLOCK.get(id) == Blocks.AIR) {
            throw new BuildEditException("Air cannot be used as a " + role + " block.");
        }
    }
}
