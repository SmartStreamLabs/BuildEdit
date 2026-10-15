package com.smartstreamlabs.buildedit.build;

/** Dimension build-height predicate. The maximum height is always exclusive. */
final class BuildHeightFilter {
    private BuildHeightFilter() {
    }

    static boolean isOutside(int y, int minimumBuildHeight, int maximumBuildHeightExclusive) {
        return y < minimumBuildHeight || y >= maximumBuildHeightExclusive;
    }
}
