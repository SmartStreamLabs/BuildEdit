package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchematicExternalDataTest {
    @Test
    void retainsCompactDiskPayloadAndSourceMetadataAcrossNbtRoundTrip() {
        CompoundTag diskData = new CompoundTag();
        diskData.putInt("Version", 2);
        diskData.putLong("HugeCobblestoneCount", 4_915_209L);
        diskData.putString("NestedCustomData", "kept intact");
        UUID sourceId = UUID.randomUUID();
        SchematicExternalData source = new SchematicExternalData(1, List.of(
                new SchematicExternalData.RefinedStorageDisk(4, 8, 2, 3,
                        new ResourceLocation("refinedstorage", "item"), sourceId, diskData, 4_915_209L)
        ));

        CompoundTag root = new CompoundTag();
        source.writeTo(root);
        SchematicExternalData restored = SchematicExternalData.readFrom(root);

        assertTrue(restored.hasRefinedStorageData());
        assertEquals(4_915_209L, restored.storedItemCount());
        SchematicExternalData.RefinedStorageDisk disk = restored.refinedStorageDisks().get(0);
        assertEquals(sourceId, disk.sourceDiskId());
        assertEquals("refinedstorage:item", disk.factoryId().toString());
        assertEquals(4_915_209L, disk.diskData().getLong("HugeCobblestoneCount"));
        assertEquals("kept intact", disk.diskData().getString("NestedCustomData"));
    }

    @Test
    void followsTheSameRotationAndMirrorTransformAsTheDiskDriveBlock() {
        SchematicExternalData source = new SchematicExternalData(1, List.of(
                new SchematicExternalData.RefinedStorageDisk(1, 3, 2, 0,
                        new ResourceLocation("refinedstorage", "item"), UUID.randomUUID(), new CompoundTag(), 0L)
        ));

        SchematicExternalData transformed = source.transformed(new BuildTransform(90, true, false),
                new Dimensions(6, 5, 4));
        SchematicExternalData.RefinedStorageDisk disk = transformed.refinedStorageDisks().get(0);

        // mirrorX: x=6-1-1=4; clockwise rotation: x=4-1-z=1, z=4
        assertEquals(1, disk.x());
        assertEquals(3, disk.y());
        assertEquals(4, disk.z());
    }
}
