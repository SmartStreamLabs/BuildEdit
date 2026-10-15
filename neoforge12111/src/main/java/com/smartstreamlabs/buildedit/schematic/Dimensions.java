package com.smartstreamlabs.buildedit.schematic;

public record Dimensions(int x, int y, int z) {
    public long volume() {
        return (long) x * y * z;
    }
}
