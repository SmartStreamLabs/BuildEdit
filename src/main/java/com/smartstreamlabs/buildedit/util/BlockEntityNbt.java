package com.smartstreamlabs.buildedit.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.util.Set;

public final class BlockEntityNbt {
    private static final String EMPTY_COMPONENT_JSON = "{\"text\":\"\"}";
    private static final Set<String> COMPONENT_BOOLEAN_FIELDS = Set.of(
            "bold", "italic", "underlined", "strikethrough", "obfuscated", "interpret"
    );

    private BlockEntityNbt() {
    }

    public static CompoundTag save(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return null;
        }
        return blockEntity.saveWithFullMetadata(level.registryAccess());
    }

    public static void apply(ServerLevel level, BlockPos pos, CompoundTag tag) {
        if (tag == null) {
            return;
        }

        // Some modded schematics attach metadata to ordinary blocks even though the
        // target block does not support a block entity. There is nowhere valid to
        // load that data, so ignore it instead of aborting the entire placement.
        // A missing block entity for a state that does support one remains an error.
        if (!level.getBlockState(pos).hasBlockEntity()) {
            return;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            throw new ApplyException("No block entity exists for the supplied data.");
        }

        CompoundTag copy = tag.copy();
        copy.putInt("x", pos.getX());
        copy.putInt("y", pos.getY());
        copy.putInt("z", pos.getZ());
        try {
            if (blockEntity instanceof SignBlockEntity) {
                normalizeSignTextForLoad(copy, level.registryAccess());
            }
            blockEntity.loadWithComponents(copy, level.registryAccess());
            blockEntity.setChanged();
            level.sendBlockUpdated(pos, blockEntity.getBlockState(), blockEntity.getBlockState(), Block.UPDATE_ALL);
        } catch (RuntimeException exception) {
            throw new ApplyException("Could not apply " + blockEntity.getClass().getSimpleName()
                    + " data: " + exceptionMessage(exception), exception);
        }
    }

    static int normalizeSignTextForLoad(CompoundTag blockEntityTag, HolderLookup.Provider registries) {
        return normalizeSignSide(blockEntityTag, "front_text", registries)
                + normalizeSignSide(blockEntityTag, "back_text", registries);
    }

    private static int normalizeSignSide(CompoundTag blockEntityTag, String sideKey,
                                         HolderLookup.Provider registries) {
        if (!blockEntityTag.contains(sideKey, Tag.TAG_COMPOUND)) {
            return 0;
        }
        CompoundTag side = blockEntityTag.getCompound(sideKey);
        return normalizeMessages(side, "messages", registries)
                + normalizeMessages(side, "filtered_messages", registries);
    }

    private static int normalizeMessages(CompoundTag side, String messagesKey,
                                         HolderLookup.Provider registries) {
        Tag rawMessages = side.get(messagesKey);
        if (!(rawMessages instanceof ListTag messages) || messages.isEmpty()) {
            return 0;
        }

        ListTag normalized = new ListTag();
        int changed = 0;
        for (Tag message : messages) {
            if (message instanceof StringTag stringTag) {
                String serialized = stringTag.getAsString();
                Component component;
                try {
                    component = Component.Serializer.fromJson(serialized, registries);
                } catch (JsonParseException exception) {
                    component = null;
                }
                if (component != null) {
                    normalized.add(stringTag.copy());
                    continue;
                }
                normalized.add(StringTag.valueOf(EMPTY_COMPONENT_JSON));
                changed++;
                continue;
            }

            Component component = parseStructuredComponent(message, registries);
            normalized.add(StringTag.valueOf(component == null
                    ? EMPTY_COMPONENT_JSON
                    : Component.Serializer.toJson(component, registries)));
            changed++;
        }

        if (changed > 0) {
            side.put(messagesKey, normalized);
        }
        return changed;
    }

    private static Component parseStructuredComponent(Tag message, HolderLookup.Provider registries) {
        try {
            JsonElement json = NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, message);
            restoreComponentBooleans(message, json);
            return Component.Serializer.fromJson(json, registries);
        } catch (JsonParseException exception) {
            return null;
        }
    }

    private static void restoreComponentBooleans(Tag source, JsonElement target) {
        if (source instanceof CompoundTag compound && target instanceof JsonObject object) {
            for (String key : compound.getAllKeys()) {
                Tag child = compound.get(key);
                if (child instanceof NumericTag numeric && COMPONENT_BOOLEAN_FIELDS.contains(key)) {
                    object.addProperty(key, numeric.getAsByte() != 0);
                } else if (child != null && object.has(key)) {
                    restoreComponentBooleans(child, object.get(key));
                }
            }
        } else if (source instanceof ListTag list && target instanceof JsonArray array) {
            for (int index = 0; index < Math.min(list.size(), array.size()); index++) {
                restoreComponentBooleans(list.get(index), array.get(index));
            }
        }
    }

    private static String exceptionMessage(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    public static final class ApplyException extends RuntimeException {
        private ApplyException(String message) {
            super(message);
        }

        private ApplyException(String message, RuntimeException cause) {
            super(message, cause);
        }
    }
}

