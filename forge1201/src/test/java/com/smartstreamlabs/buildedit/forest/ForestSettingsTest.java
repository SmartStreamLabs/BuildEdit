package com.smartstreamlabs.buildedit.forest;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForestSettingsTest {
    @Test
    void normalizesSelectionAndCountsItsClosedBounds() {
        ForestSelection selection = new ForestSelection(new BlockPos(10, 80, 5), new BlockPos(2, 64, -3));

        assertEquals(new BlockPos(2, 64, -3), selection.min());
        assertEquals(new BlockPos(10, 80, 5), selection.max());
        assertEquals(81, selection.surfaceArea());
        assertEquals(1_377, selection.volume());
    }

    @Test
    void derivesDenseSettingsFromManyRegisteredTreeFeatures() {
        ForestSettings settings = ForestSettings.automatic(new ResourceLocation("minecraft:forest"), 123L, 4, 3);

        assertEquals(0.80D, settings.density());
        assertEquals(1.20D, settings.treeMultiplier());
        assertEquals(0.90D, settings.plantMultiplier());
        assertEquals(ForestSettings.ReplaceMode.SAFE, settings.replaceMode());
    }

    @Test
    void derivesVegetationOnlySettingsWithoutForcingTrees() {
        ForestSettings settings = ForestSettings.automatic(new ResourceLocation("minecraft:badlands"), 456L, 0, 2);

        assertEquals(0.35D, settings.density());
        assertEquals(0.0D, settings.treeMultiplier());
        assertEquals(0.80D, settings.plantMultiplier());
    }

    @Test
    void derivesSafeNoChangeSettingsWhenTheBiomeExposesNoSupportedFeatures() {
        ForestSettings settings = ForestSettings.automatic(new ResourceLocation("minecraft:basalt_deltas"), 789L, 0, 0);

        assertEquals(0.0D, settings.density());
        assertEquals(0.0D, settings.treeMultiplier());
        assertEquals(0.0D, settings.plantMultiplier());
        assertEquals(ForestSettings.ReplaceMode.SAFE, settings.replaceMode());
    }

    @Test
    void excludesGourdsButKeepsNaturalForestUndergrowth() {
        assertFalse(ForestPlanner.isForestUnderstory(Blocks.PUMPKIN.defaultBlockState()));
        assertFalse(ForestPlanner.isForestUnderstory(Blocks.MELON.defaultBlockState()));
        assertTrue(ForestPlanner.isForestUnderstory(Blocks.GRASS.defaultBlockState()));
        assertTrue(ForestPlanner.isForestUnderstory(Blocks.DANDELION.defaultBlockState()));
    }
}
