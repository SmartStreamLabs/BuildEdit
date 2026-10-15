package com.smartstreamlabs.buildedit.river;

import net.minecraft.core.BlockPos;

/** Stable player-editable input; a finished RiverPlan is never translated. */
public record RiverDefinition(BlockPos first, BlockPos second, int offsetX, int heightOffset, int offsetZ,
                              int rotation, boolean mirrorX, boolean mirrorZ) {
    public static RiverDefinition of(BlockPos first, BlockPos second) {
        return new RiverDefinition(first, second, 0, 0, 0, 0, false, false);
    }

    public RiverDefinition move(int x, int y, int z) {
        return new RiverDefinition(first, second, offsetX + x, heightOffset + y, offsetZ + z, rotation, mirrorX, mirrorZ);
    }
    public RiverDefinition rotate90() {
        return new RiverDefinition(first, second, offsetX, heightOffset, offsetZ, (rotation + 90) % 360, mirrorX, mirrorZ);
    }
    public RiverDefinition mirror(String axis) {
        return "x".equalsIgnoreCase(axis)
                ? new RiverDefinition(first, second, offsetX, heightOffset, offsetZ, rotation, !mirrorX, mirrorZ)
                : new RiverDefinition(first, second, offsetX, heightOffset, offsetZ, rotation, mirrorX, !mirrorZ);
    }
    public Endpoints endpoints() {
        double pivotX = (first.getX() + second.getX()) / 2.0D;
        double pivotZ = (first.getZ() + second.getZ()) / 2.0D;
        return new Endpoints(transform(first, pivotX, pivotZ), transform(second, pivotX, pivotZ));
    }
    private BlockPos transform(BlockPos point, double pivotX, double pivotZ) {
        double x = point.getX() - pivotX;
        double z = point.getZ() - pivotZ;
        if (mirrorX) x = -x;
        if (mirrorZ) z = -z;
        double resultX;
        double resultZ;
        switch (rotation) {
            case 90 -> { resultX = -z; resultZ = x; }
            case 180 -> { resultX = -x; resultZ = -z; }
            case 270 -> { resultX = z; resultZ = -x; }
            default -> { resultX = x; resultZ = z; }
        }
        return new BlockPos((int) Math.round(pivotX + resultX) + offsetX, point.getY(),
                (int) Math.round(pivotZ + resultZ) + offsetZ);
    }
    public record Endpoints(BlockPos first, BlockPos second) { }
}
