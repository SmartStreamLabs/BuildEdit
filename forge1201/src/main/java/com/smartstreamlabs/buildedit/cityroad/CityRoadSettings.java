package com.smartstreamlabs.buildedit.cityroad;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.road.RoadSettings;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/** Validated, compact settings consumed by the independent CityRoad planner. */
public record CityRoadSettings(CityRoadPreset preset, int lanes, int laneWidth, boolean curved,
                               boolean sidewalks, boolean bikeLanes, boolean parking, boolean median,
                               boolean streetlights, boolean roadsideTrees, CityRoadIntersection intersection,
                               int roundaboutDiameter, ResourceLocation roadBlockId,
                               ResourceLocation sidewalkBlockId, ResourceLocation bikeBlockId,
                               ResourceLocation curbBlockId, ResourceLocation markingBlockId,
                               ResourceLocation medianBlockId, ResourceLocation foundationBlockId, long seed) {
    public CityRoadSettings {
        preset = preset == null ? CityRoadPreset.RESIDENTIAL : preset;
        intersection = intersection == null ? CityRoadIntersection.NONE : intersection;
        roadBlockId = idOr(roadBlockId, Blocks.GRAY_CONCRETE);
        sidewalkBlockId = idOr(sidewalkBlockId, Blocks.SMOOTH_STONE);
        bikeBlockId = idOr(bikeBlockId, Blocks.RED_CONCRETE);
        curbBlockId = idOr(curbBlockId, Blocks.STONE_SLAB);
        markingBlockId = idOr(markingBlockId, Blocks.WHITE_CONCRETE);
        medianBlockId = idOr(medianBlockId, Blocks.GRASS_BLOCK);
        foundationBlockId = idOr(foundationBlockId, Blocks.STONE);
    }

    public static CityRoadSettings defaults(CityRoadPreset preset, long seed) {
        return switch (preset == null ? CityRoadPreset.RESIDENTIAL : preset) {
            case MAIN_ROAD -> base(CityRoadPreset.MAIN_ROAD, 4, 3, false, true, false, false, false, true, false, seed);
            case BOULEVARD -> base(CityRoadPreset.BOULEVARD, 4, 3, true, true, false, false, true, true, true, seed);
            case DOWNTOWN -> base(CityRoadPreset.DOWNTOWN, 2, 3, false, true, false, true, false, true, false, seed);
            case INDUSTRIAL -> base(CityRoadPreset.INDUSTRIAL, 2, 4, false, true, false, false, false, true, false, seed);
            case DUTCH_URBAN -> base(CityRoadPreset.DUTCH_URBAN, 2, 3, true, true, true, false, false, true, false, seed);
            case CUSTOM -> base(CityRoadPreset.CUSTOM, 2, 3, false, true, false, false, false, false, false, seed);
            case RESIDENTIAL -> base(CityRoadPreset.RESIDENTIAL, 2, 3, true, true, false, true, false, true, true, seed);
        };
    }

    private static CityRoadSettings base(CityRoadPreset preset, int lanes, int laneWidth, boolean curved,
                                         boolean sidewalks, boolean bikes, boolean parking, boolean median,
                                         boolean lights, boolean trees, long seed) {
        return new CityRoadSettings(preset, lanes, laneWidth, curved, sidewalks, bikes, parking, median, lights, trees,
                CityRoadIntersection.NONE, 21, null, null, null, null, null, null, null, seed);
    }

    public void validate() throws BuildEditException {
        if (lanes != 1 && lanes != 2 && lanes != 3 && lanes != 4 && lanes != 6) throw new BuildEditException("CityRoad lanes must be 1, 2, 3, 4, or 6.");
        if (laneWidth < 2 || laneWidth > 5) throw new BuildEditException("CityRoad lane width must be from 2 to 5.");
        if (roundaboutDiameter < 11 || roundaboutDiameter > 63 || roundaboutDiameter % 2 == 0) throw new BuildEditException("Roundabout diameter must be an odd number from 11 to 63.");
        RoadSettings.validatePlaceableBlock(roadBlockId, "road surface");
        RoadSettings.validatePlaceableBlock(sidewalkBlockId, "sidewalk");
        RoadSettings.validatePlaceableBlock(bikeBlockId, "bike lane");
        RoadSettings.validatePlaceableBlock(curbBlockId, "curb");
        RoadSettings.validatePlaceableBlock(markingBlockId, "road marking");
        RoadSettings.validatePlaceableBlock(medianBlockId, "median");
        RoadSettings.validatePlaceableBlock(foundationBlockId, "foundation");
    }

    private static ResourceLocation idOr(ResourceLocation id, net.minecraft.world.level.block.Block fallback) {
        return id == null ? BuiltInRegistries.BLOCK.getKey(fallback) : id;
    }
}
