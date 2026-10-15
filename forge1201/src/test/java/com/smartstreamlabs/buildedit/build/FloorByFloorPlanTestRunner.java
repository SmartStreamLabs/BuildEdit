package com.smartstreamlabs.buildedit.build;

import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;

/** Allows the focused logic tests to run when Gradle cannot create its local daemon socket. */
public final class FloorByFloorPlanTestRunner {
    private FloorByFloorPlanTestRunner() {
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FloorByFloorPlanTest test = new FloorByFloorPlanTest();
        test.groupsRelativeToLowestTransformedYAndCreatesHardBoundaries();
        test.appliesSafeWithinFloorOrdering();
        test.rotationKeepsCoordinatesAndFloorGroupingCorrect();
        System.out.println("Floor by Floor logic tests passed.");
    }
}
