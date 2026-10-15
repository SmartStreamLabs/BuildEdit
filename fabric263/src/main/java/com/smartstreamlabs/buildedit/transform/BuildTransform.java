package com.smartstreamlabs.buildedit.transform;

import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;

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

        BlockPos transformed = transformMirroredPosition(x, y, z, sizeX, sizeZ);
        switch (rotation) {
            case 90 -> state = state.rotate(Rotation.CLOCKWISE_90);
            case 180 -> state = state.rotate(Rotation.CLOCKWISE_180);
            case 270 -> state = state.rotate(Rotation.COUNTERCLOCKWISE_90);
            default -> {
            }
        }

        return new PlacementBlock(transformed.getX(), transformed.getY(), transformed.getZ(), state, block.blockEntityTag());
    }

    /** Transforms a local coordinate without resolving a block state or the block registry. */
    public BlockPos transformPosition(int x, int y, int z, Dimensions originalSize) {
        int mirroredX = mirrorX ? originalSize.getX() - 1 - x : x;
        int mirroredZ = mirrorZ ? originalSize.getZ() - 1 - z : z;
        return transformMirroredPosition(mirroredX, y, mirroredZ, originalSize.getX(), originalSize.getZ());
    }

    private BlockPos transformMirroredPosition(int x, int y, int z, int sizeX, int sizeZ) {
        return switch (rotation) {
            case 90 -> new BlockPos(sizeZ - 1 - z, y, x);
            case 180 -> new BlockPos(sizeX - 1 - x, y, sizeZ - 1 - z);
            case 270 -> new BlockPos(z, y, sizeX - 1 - x);
            default -> new BlockPos(x, y, z);
        };
    }

    /** Applies the exact block transform to an explicit schematic-air cell. */
    public PlacementBlock transformAir(int x, int y, int z, Dimensions originalSize) {
        return transform(new SchematicBlock(x, y, z, Blocks.AIR.defaultBlockState(), null), originalSize);
    }

    private static int normalize(int degrees) {
        int normalized = degrees % 360;
        return normalized < 0 ? normalized + 360 : normalized;
    }
}

