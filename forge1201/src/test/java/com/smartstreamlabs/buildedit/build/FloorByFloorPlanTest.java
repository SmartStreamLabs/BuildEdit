package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FloorByFloorPlanTest {
    @Test
    void groupsRelativeToLowestTransformedYAndCreatesHardBoundaries() {
        List<PlacementBlock> shuffled = new ArrayList<>();
        for (int y = 9; y >= 0; y--) {
            shuffled.add(new PlacementBlock(0, y + 20, 0, Blocks.STONE.defaultBlockState(), null));
        }

        FloorByFloorPlan plan = FloorByFloorPlan.create(shuffled, 4);

        assertEquals(20, plan.minY());
        assertEquals(29, plan.maxY());
        assertEquals(3, plan.totalFloors());
        assertEquals(4, plan.floorEndExclusive(0));
        assertEquals(8, plan.floorEndExclusive(1));
        assertEquals(10, plan.floorEndExclusive(2));
        assertTrue(plan.blocks().subList(0, 4).stream().allMatch(block -> block.y() <= 23));
        assertTrue(plan.blocks().subList(4, 8).stream().allMatch(block -> block.y() >= 24 && block.y() <= 27));
    }

    @Test
    void appliesSafeWithinFloorOrdering() {
        List<PlacementBlock> blocks = List.of(
                new PlacementBlock(0, 0, 0, Blocks.WATER.defaultBlockState(), null),
                new PlacementBlock(1, 0, 0, Blocks.SAND.defaultBlockState(), null),
                new PlacementBlock(2, 0, 0, Blocks.TORCH.defaultBlockState(), null),
                new PlacementBlock(3, 0, 0, Blocks.STONE.defaultBlockState(), null));

        FloorByFloorPlan plan = FloorByFloorPlan.create(blocks, 4);

        assertEquals(Blocks.STONE, plan.blocks().get(0).state().getBlock());
        assertEquals(Blocks.TORCH, plan.blocks().get(1).state().getBlock());
        assertEquals(Blocks.SAND, plan.blocks().get(2).state().getBlock());
        assertEquals(Blocks.WATER, plan.blocks().get(3).state().getBlock());
    }

    @Test
    void rotationKeepsCoordinatesAndFloorGroupingCorrect() {
        SchematicData schematic = new SchematicData("rotation-test", new Dimensions(2, 9, 3), List.of(
                new SchematicBlock(1, 0, 2, Blocks.OAK_STAIRS.defaultBlockState(), null),
                new SchematicBlock(0, 8, 0, Blocks.STONE.defaultBlockState(), null)), 54);

        List<PlacementBlock> rotated = schematic.transformedBlocks(BuildTransform.IDENTITY.rotate(90), false);
        FloorByFloorPlan plan = FloorByFloorPlan.create(rotated, 4);

        assertEquals(3, plan.totalFloors());
        assertTrue(plan.blocks().stream().anyMatch(block -> block.x() == 0 && block.y() == 0 && block.z() == 1));
        assertTrue(plan.blocks().stream().anyMatch(block -> block.x() == 2 && block.y() == 8 && block.z() == 0));
    }
}
