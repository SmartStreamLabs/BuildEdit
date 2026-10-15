package com.smartstreamlabs.buildedit.build;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BuildHeightFilterTest {
    @Test
    void partiallyOutsideVanillaRangeKeepsInsidePositions() {
        assertTrue(BuildHeightFilter.isOutside(-65, -64, 320));
        assertFalse(BuildHeightFilter.isOutside(-64, -64, 320));
        assertFalse(BuildHeightFilter.isOutside(319, -64, 320));
        assertTrue(BuildHeightFilter.isOutside(320, -64, 320));
    }

    @Test
    void usesCustomDatapackRangeAndExclusiveMaximum() {
        assertFalse(BuildHeightFilter.isOutside(-128, -128, 1024));
        assertFalse(BuildHeightFilter.isOutside(1023, -128, 1024));
        assertTrue(BuildHeightFilter.isOutside(-129, -128, 1024));
        assertTrue(BuildHeightFilter.isOutside(1024, -128, 1024));
    }
}
