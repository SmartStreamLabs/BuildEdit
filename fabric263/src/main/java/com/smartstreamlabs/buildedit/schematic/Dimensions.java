package com.smartstreamlabs.buildedit.schematic;

public record Dimensions(int x, int y, int z) {
    public long volume() {
        return (long) x * y * z;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }
}

