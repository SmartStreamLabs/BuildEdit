package com.smartstreamlabs.buildedit.cityroad;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

public record CityRoadPlan(SchematicData schematic, BlockPos origin, int changedBlocks, int routeSamples,
                           boolean roundabout) { }
