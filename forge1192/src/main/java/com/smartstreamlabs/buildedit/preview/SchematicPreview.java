package com.smartstreamlabs.buildedit.preview;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.PlacementBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.UUID;

public record SchematicPreview(
        UUID id,
        SchematicData schematic,
        BlockPos anchor,
        BuildTransform transform,
        int speed,
        PreviewMode mode,
        int selectedLayer
) {
    public SchematicPreview move(BlockPos newAnchor) {
        return new SchematicPreview(id, schematic, newAnchor, transform, speed, mode, selectedLayer);
    }

    public SchematicPreview rotate(int degrees) {
        return new SchematicPreview(id, schematic, anchor, transform.rotate(degrees), speed, mode, selectedLayer);
    }

    public SchematicPreview mirror(String axis) {
        return new SchematicPreview(id, schematic, anchor, transform.mirror(axis), speed, mode, selectedLayer);
    }

    public SchematicPreview speed(int blocksPerTick) {
        return new SchematicPreview(id, schematic, anchor, transform, blocksPerTick, mode, selectedLayer);
    }

    public SchematicPreview previewMode(PreviewMode newMode, int newSelectedLayer) {
        int clampedLayer = Math.max(0, Math.min(transformedSize().getY() - 1, newSelectedLayer));
        return new SchematicPreview(id, schematic, anchor, transform, speed, newMode, clampedLayer);
    }

    public List<PlacementBlock> transformedBlocks() {
        return schematic.transformedBlocks(transform, BuildEditConfig.ignoreAir());
    }

    public Dimensions transformedSize() {
        return schematic.transformedSize(transform);
    }
}

