package com.smartstreamlabs.buildedit.build;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/** Direction of the fracture wave. RADIAL moves away from the configured start point. */
public enum CollapseDirection {
    RADIAL(0, 0, 0), DOWN(0, -1, 0), UP(0, 1, 0),
    NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

    private final int x;
    private final int y;
    private final int z;

    CollapseDirection(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static CollapseDirection parse(String value) {
        return value == null ? RADIAL : valueOf(value.toUpperCase(Locale.ROOT));
    }

    public double waveDistance(BlockPos pos, BlockPos origin) {
        double dx = pos.getX() - origin.getX();
        double dy = pos.getY() - origin.getY();
        double dz = pos.getZ() - origin.getZ();
        if (this == RADIAL) {
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return Math.max(0.0D, dx * x + dy * y + dz * z);
    }

    public Vec3 impulse(BlockPos pos, BlockPos origin) {
        if (this == RADIAL) {
            Vec3 radial = Vec3.atCenterOf(pos).subtract(Vec3.atCenterOf(origin));
            return radial.lengthSqr() < 0.01D ? new Vec3(1, 0, 0) : radial.normalize();
        }
        return new Vec3(x, y, z);
    }

    public boolean isHorizontal() { return y == 0 && (x != 0 || z != 0); }
    public int stepX() { return x; }
    public int stepZ() { return z; }
}
