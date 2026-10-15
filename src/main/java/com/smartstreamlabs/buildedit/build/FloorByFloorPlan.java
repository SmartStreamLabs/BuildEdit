package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Immutable placement order and floor boundaries for one Floor by Floor operation. */
public record FloorByFloorPlan(List<PlacementBlock> blocks, int floorHeight, int minY, int maxY,
                               int totalFloors, int[] floorEnds) {
    public FloorByFloorPlan {
        blocks = List.copyOf(blocks);
        floorEnds = floorEnds.clone();
    }

    public static FloorByFloorPlan create(List<PlacementBlock> source, int requestedFloorHeight) {
        int floorHeight = Math.max(1, requestedFloorHeight);
        if (source.isEmpty()) {
            return new FloorByFloorPlan(List.of(), floorHeight, 0, 0, 0, new int[0]);
        }
        int minY = source.stream().mapToInt(PlacementBlock::y).min().orElse(0);
        int maxY = source.stream().mapToInt(PlacementBlock::y).max().orElse(minY);
        int totalFloors = Math.floorDiv(maxY - minY, floorHeight) + 1;
        List<PlacementBlock> ordered = new ArrayList<>(source);
        ordered.sort(Comparator
                .comparingInt((PlacementBlock block) -> Math.floorDiv(block.y() - minY, floorHeight))
                .thenComparingInt(FloorByFloorPlan::placementPriority)
                .thenComparingInt(PlacementBlock::y)
                .thenComparingInt(block -> block.x() >> 4)
                .thenComparingInt(block -> block.z() >> 4)
                .thenComparingInt(PlacementBlock::x)
                .thenComparingInt(PlacementBlock::z));

        int[] floorEnds = new int[totalFloors];
        int cursor = 0;
        for (int floor = 0; floor < totalFloors; floor++) {
            while (cursor < ordered.size()
                    && Math.floorDiv(ordered.get(cursor).y() - minY, floorHeight) <= floor) {
                cursor++;
            }
            floorEnds[floor] = cursor;
        }
        return new FloorByFloorPlan(ordered, floorHeight, minY, maxY, totalFloors, floorEnds);
    }

    public int floorEndExclusive(int zeroBasedFloor) {
        return floorEnds[zeroBasedFloor];
    }

    private static int placementPriority(PlacementBlock placement) {
        if (placement.state().isAir()) return 0;
        var state = placement.state();
        var block = state.getBlock();
        if (block instanceof DoorBlock && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? 1 : 2;
        }
        if (block instanceof BedBlock && state.hasProperty(BlockStateProperties.BED_PART)) {
            return state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? 1 : 2;
        }
        if (block instanceof LiquidBlock) return 6;
        if (block instanceof FallingBlock) return 5;
        if (block instanceof BushBlock || block instanceof TorchBlock || block instanceof WallTorchBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock || block instanceof LadderBlock || block instanceof BaseRailBlock
                || block instanceof RedStoneWireBlock || block instanceof CarpetBlock || block instanceof VineBlock) {
            return 4;
        }
        return 1;
    }
}
