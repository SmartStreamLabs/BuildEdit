package com.smartstreamlabs.buildedit.river;

import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;

import java.util.List;

/** Complete server-side river transaction ready for the ordinary BuildEdit preview. */
public record RiverPlan(SchematicData schematic, BlockPos anchor, BlockPos upstream, BlockPos downstream,
                        int terrainSamples, int stations, int routeLength, int averageWidth, int maxDepth,
                        int waterBlocks, int bankBlocks, int bedBlocks,
                        int vegetationBlocks, int protectedColumns, List<RiverCrossing> crossings) {
}
