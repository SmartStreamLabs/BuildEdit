package com.smartstreamlabs.buildedit.transform;

import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

public record BuildTransform(int rotation, boolean mirrorX, boolean mirrorZ) {
    public static final BuildTransform IDENTITY = new BuildTransform(0, false, false);

    public BuildTransform {
        rotation = normalize(rotation);
        if (rotation % 90 != 0) {
            throw new IllegalArgumentException("Rotation must be a multiple of 90 degrees.");
        }
    }

    public BuildTransform rotate(int degrees) {
        return new BuildTransform(rotation + degrees, mirrorX, mirrorZ);
    }

    public BuildTransform mirror(String axis) {
        return switch (axis.toLowerCase()) {
            case "x" -> new BuildTransform(rotation, !mirrorX, mirrorZ);
            case "z" -> new BuildTransform(rotation, mirrorX, !mirrorZ);
            default -> throw new IllegalArgumentException("Mirror axis must be x or z.");
        };
    }

    public Dimensions transformSize(Dimensions original) {
        if (rotation == 90 || rotation == 270) {
            return new Dimensions(original.getZ(), original.getY(), original.getX());
        }
        return original;
    }

    public PlacementBlock transform(SchematicBlock block, Dimensions originalSize) {
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        int sizeX = originalSize.getX();
        int sizeZ = originalSize.getZ();

        BlockState state = block.state();
        if (mirrorX) {
            x = sizeX - 1 - x;
            state = state.mirror(Mirror.FRONT_BACK);
        }
        if (mirrorZ) {
            z = sizeZ - 1 - z;
            state = state.mirror(Mirror.LEFT_RIGHT);
        }

        int transformedX;
        int transformedZ;
        switch (rotation) {
            case 90 -> {
                transformedX = sizeZ - 1 - z;
                transformedZ = x;
                state = state.rotate(Rotation.CLOCKWISE_90);
            }
            case 180 -> {
                transformedX = sizeX - 1 - x;
                transformedZ = sizeZ - 1 - z;
                state = state.rotate(Rotation.CLOCKWISE_180);
            }
            case 270 -> {
                transformedX = z;
                transformedZ = sizeX - 1 - x;
                state = state.rotate(Rotation.COUNTERCLOCKWISE_90);
            }
            default -> {
                transformedX = x;
                transformedZ = z;
            }
        }

        return new PlacementBlock(transformedX, y, transformedZ, state, block.blockEntityTag());
    }

    private static int normalize(int degrees) {
        int normalized = degrees % 360;
        return normalized < 0 ? normalized + 360 : normalized;
    }
}

