package com.smartstreamlabs.buildedit.nature;

/** Aggregate diagnostics only; deliberately no per-block logging. */
public record NatureDebugInfo(
        int selectionVolume, int nonAirBlocks, int horizontalCandidates, int verticalCandidates, int edgeCandidates,
        int protectedCandidates, int eligibleCandidates, int mossAttempts, int mossAccepted,
        int plantAttempts, int plantAccepted, int vineAttempts, int vineAccepted,
        int treeAttempts, int treeSuccesses, int damageAttempts, int damageAccepted,
        int rubbleAttempts, int rubbleAccepted, int rejectedNoAir, int rejectedUnsupported,
        int rejectedOutside, int rejectedCollision, int rejectedIntensity
) {
}
