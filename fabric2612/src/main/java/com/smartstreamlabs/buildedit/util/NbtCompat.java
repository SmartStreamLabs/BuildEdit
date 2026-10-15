package com.smartstreamlabs.buildedit.util;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;

/** Narrow compatibility helpers for Minecraft 26.1.2's optional NBT accessors. */
public final class NbtCompat {
    private NbtCompat() {
    }

    public static boolean contains(CompoundTag tag, String key, int expectedType) {
        Tag value = tag.get(key);
        return value != null && value.getId() == expectedType;
    }

    public static void putUUID(CompoundTag tag, String key, UUID value) {
        tag.putIntArray(key, UUIDUtil.uuidToIntArray(value));
    }

    public static boolean hasUUID(CompoundTag tag, String key) {
        return tag.getIntArray(key).filter(value -> value.length == 4).isPresent();
    }

    public static UUID getUUID(CompoundTag tag, String key) {
        return tag.getIntArray(key).filter(value -> value.length == 4)
                .map(UUIDUtil::uuidFromIntArray)
                .orElseThrow(() -> new IllegalArgumentException("Invalid UUID tag: " + key));
    }
}
