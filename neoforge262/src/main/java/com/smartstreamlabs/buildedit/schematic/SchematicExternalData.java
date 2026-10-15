package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.transform.BuildTransform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Optional BuildEdit-owned data embedded alongside a normal Sponge schematic. */
public record SchematicExternalData(int externalDataVersion, List<RefinedStorageDisk> refinedStorageDisks) {
    public static final String ROOT_KEY = "BuildEditExternalData";
    private static final String VERSION_KEY = "externalDataVersion";
    private static final String RS_DISKS_KEY = "refinedStorageDisks";
    public static final int CURRENT_VERSION = 1;
    public static final SchematicExternalData EMPTY = new SchematicExternalData(0, List.of());

    public SchematicExternalData {
        refinedStorageDisks = List.copyOf(refinedStorageDisks == null ? List.of() : refinedStorageDisks);
    }

    public boolean hasRefinedStorageData() {
        return !refinedStorageDisks.isEmpty();
    }

    public long storedItemCount() {
        long total = 0L;
        for (RefinedStorageDisk disk : refinedStorageDisks) {
            total = saturatingAdd(total, disk.storedItems());
        }
        return total;
    }

    public SchematicExternalData transformed(BuildTransform transform, Dimensions size) {
        if (!hasRefinedStorageData()) {
            return this;
        }
        List<RefinedStorageDisk> transformed = new ArrayList<>(refinedStorageDisks.size());
        for (RefinedStorageDisk disk : refinedStorageDisks) {
            net.minecraft.core.BlockPos position = transform.transformPosition(disk.x(), disk.y(), disk.z(), size);
            transformed.add(disk.withPosition(position.getX(), position.getY(), position.getZ()));
        }
        return new SchematicExternalData(externalDataVersion, transformed);
    }

    public void writeTo(CompoundTag root) {
        if (!hasRefinedStorageData()) {
            return;
        }
        CompoundTag external = new CompoundTag();
        external.putInt(VERSION_KEY, CURRENT_VERSION);
        ListTag disks = new ListTag();
        for (RefinedStorageDisk disk : refinedStorageDisks) {
            disks.add(disk.toNbt());
        }
        external.put(RS_DISKS_KEY, disks);
        root.put(ROOT_KEY, external);
    }

    public static SchematicExternalData readFrom(CompoundTag root) {
        CompoundTag external = externalTag(root);
        if (external == null || !com.smartstreamlabs.buildedit.util.NbtCompat.contains(external, VERSION_KEY, Tag.TAG_INT)) {
            return EMPTY;
        }
        int version = external.getIntOr(VERSION_KEY, 0);
        if (version != CURRENT_VERSION || !com.smartstreamlabs.buildedit.util.NbtCompat.contains(external, RS_DISKS_KEY, Tag.TAG_LIST)) {
            return EMPTY;
        }

        ListTag tags = external.getListOrEmpty(RS_DISKS_KEY);
        List<RefinedStorageDisk> disks = new ArrayList<>(tags.size());
        for (int index = 0; index < tags.size(); index++) {
            RefinedStorageDisk disk = RefinedStorageDisk.fromNbt(tags.getCompoundOrEmpty(index));
            if (disk != null) {
                disks.add(disk);
            }
        }
        return disks.isEmpty() ? EMPTY : new SchematicExternalData(version, disks);
    }

    private static CompoundTag externalTag(CompoundTag root) {
        if (com.smartstreamlabs.buildedit.util.NbtCompat.contains(root, ROOT_KEY, Tag.TAG_COMPOUND)) {
            return root.getCompoundOrEmpty(ROOT_KEY);
        }
        if (com.smartstreamlabs.buildedit.util.NbtCompat.contains(root, "Schematic", Tag.TAG_COMPOUND)) {
            CompoundTag schematic = root.getCompoundOrEmpty("Schematic");
            if (com.smartstreamlabs.buildedit.util.NbtCompat.contains(schematic, ROOT_KEY, Tag.TAG_COMPOUND)) {
                return schematic.getCompoundOrEmpty(ROOT_KEY);
            }
        }
        return null;
    }

    private static long saturatingAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    public record RefinedStorageDisk(int x, int y, int z, int slot, Identifier factoryId,
                                     UUID sourceDiskId, CompoundTag diskData, long storedItems) {
        public RefinedStorageDisk {
            diskData = diskData == null ? new CompoundTag() : diskData.copy();
        }

        public RefinedStorageDisk withPosition(int newX, int newY, int newZ) {
            return new RefinedStorageDisk(newX, newY, newZ, slot, factoryId, sourceDiskId, diskData, storedItems);
        }

        private CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("x", x);
            tag.putInt("y", y);
            tag.putInt("z", z);
            tag.putInt("slot", slot);
            tag.putString("factoryId", factoryId.toString());
            if (sourceDiskId != null) {
                com.smartstreamlabs.buildedit.util.NbtCompat.putUUID(tag, "sourceDiskId", sourceDiskId);
            }
            tag.put("diskData", diskData.copy());
            tag.putLong("storedItems", storedItems);
            return tag;
        }

        private static RefinedStorageDisk fromNbt(CompoundTag tag) {
            Identifier factoryId = Identifier.tryParse(tag.getStringOr("factoryId", ""));
            if (factoryId == null || !com.smartstreamlabs.buildedit.util.NbtCompat.contains(tag, "diskData", Tag.TAG_COMPOUND)) {
                return null;
            }
            int slot = tag.getIntOr("slot", 0);
            if (slot < 0 || slot >= 8) {
                return null;
            }
            UUID sourceId = com.smartstreamlabs.buildedit.util.NbtCompat.hasUUID(tag, "sourceDiskId") ? com.smartstreamlabs.buildedit.util.NbtCompat.getUUID(tag, "sourceDiskId") : null;
            return new RefinedStorageDisk(tag.getIntOr("x", 0), tag.getIntOr("y", 0), tag.getIntOr("z", 0), slot, factoryId,
                    sourceId, tag.getCompoundOrEmpty("diskData"), Math.max(0L, tag.getLongOr("storedItems", 0L)));
        }
    }
}
