package com.smartstreamlabs.buildedit.schematic;

import java.util.Map;
import java.util.stream.Collectors;

/** Immutable server-side result of parsing and validating one schematic snapshot. */
public record SchematicInspection(SchematicData data, Map<String, Long> missingBlocks) {
    public SchematicInspection {
        missingBlocks = Map.copyOf(missingBlocks);
    }

    public boolean hasMissingBlocks() {
        return !missingBlocks.isEmpty();
    }

    public long missingPositionCount() {
        return missingBlocks.values().stream().mapToLong(Long::longValue).sum();
    }

    public String missingSummary() {
        return missingBlocks.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .limit(8)
                .map(entry -> entry.getKey() + " (" + entry.getValue() + ")")
                .collect(Collectors.joining(", "))
                + (missingBlocks.size() > 8 ? ", ..." : "");
    }
}
