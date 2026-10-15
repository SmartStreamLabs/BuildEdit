package com.smartstreamlabs.buildedit.util;

import com.google.gson.JsonParseException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BlockEntityNbtTest {
    @Test
    void leavesNormalAndValidEmptySignMessagesUnchanged() {
        CompoundTag tag = signTag(stringMessages(
                "{\"text\":\"Hello\",\"color\":\"red\",\"bold\":true}",
                "{\"text\":\"\"}",
                "\"\"",
                "{\"text\":\"Line four\"}"
        ));
        CompoundTag original = tag.copy();

        assertEquals(0, BlockEntityNbt.normalizeSignTextForLoad(tag));
        assertEquals(original, tag);
    }

    @Test
    void repairsOnlyNullOrMalformedFlatComponents() {
        CompoundTag tag = signTag(stringMessages("", "null", "\"\"", "not-json"));

        assertEquals(3, BlockEntityNbt.normalizeSignTextForLoad(tag));

        ListTag messages = tag.getCompound("front_text").getList("messages", Tag.TAG_STRING);
        assertEquals("\"\"", messages.getString(2));
        for (int index = 0; index < messages.size(); index++) {
            assertNotNull(Component.Serializer.fromJson(messages.getString(index)));
        }
    }

    @Test
    void convertsStructuredComponentsAndPreservesTextAndFormatting() {
        ListTag messages = new ListTag();
        CompoundTag richText = new CompoundTag();
        richText.putString("text", "7 Greenville");
        richText.putString("color", "aqua");
        richText.putBoolean("bold", true);
        messages.add(richText);
        for (int index = 1; index < 4; index++) {
            CompoundTag empty = new CompoundTag();
            empty.putString("text", "");
            messages.add(empty);
        }
        CompoundTag tag = signTag(messages);

        assertEquals(4, BlockEntityNbt.normalizeSignTextForLoad(tag));

        ListTag normalized = tag.getCompound("front_text").getList("messages", Tag.TAG_STRING);
        Component first = Component.Serializer.fromJson(normalized.getString(0));
        assertNotNull(first);
        assertEquals("7 Greenville", first.getString());
        assertNotNull(first.getStyle().getColor());
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.AQUA), first.getStyle().getColor());
        assertFalse(first.getStyle().isItalic());
        assertTrue(first.getStyle().isBold());
    }

    @Test
    void emptyNbtStringsReproduceTheMinecraftListCodecCrash() {
        Codec<Component> flatComponent = Codec.STRING.flatXmap(serialized -> {
            try {
                return DataResult.success(Component.Serializer.fromJson(serialized));
            } catch (JsonParseException exception) {
                return DataResult.error(exception::getMessage);
            }
        }, component -> DataResult.success(Component.Serializer.toJson(component)));

        assertThrows(NullPointerException.class,
                () -> flatComponent.listOf().parse(NbtOps.INSTANCE, stringMessages("", "", "", "")));
    }

    @Test
    void normalizesTheObservedNewerSpongeSignPayload() {
        ListTag frontMessages = new ListTag();
        frontMessages.add(componentWithExtra("7 Greenville"));
        frontMessages.add(componentWithExtra("Toronto"));
        frontMessages.add(componentWithExtra("YC Condos"));
        CompoundTag invalidEmpty = new CompoundTag();
        invalidEmpty.putString("", "");
        frontMessages.add(invalidEmpty);

        CompoundTag tag = signTag(frontMessages);
        CompoundTag back = new CompoundTag();
        back.put("messages", stringMessages("", "", "", ""));
        tag.put("back_text", back);

        assertEquals(8, BlockEntityNbt.normalizeSignTextForLoad(tag));

        ListTag normalizedFront = tag.getCompound("front_text").getList("messages", Tag.TAG_STRING);
        assertEquals("7 Greenville", Component.Serializer.fromJson(normalizedFront.getString(0)).getString());
        assertEquals("Toronto", Component.Serializer.fromJson(normalizedFront.getString(1)).getString());
        assertEquals("YC Condos", Component.Serializer.fromJson(normalizedFront.getString(2)).getString());
        ListTag normalizedBack = tag.getCompound("back_text").getList("messages", Tag.TAG_STRING);
        for (int index = 0; index < normalizedBack.size(); index++) {
            assertNotNull(Component.Serializer.fromJson(normalizedBack.getString(index)));
        }
    }

    private static CompoundTag signTag(ListTag messages) {
        CompoundTag side = new CompoundTag();
        side.put("messages", messages);
        side.putString("color", "black");
        side.putBoolean("has_glowing_text", false);
        CompoundTag tag = new CompoundTag();
        tag.put("front_text", side);
        return tag;
    }

    private static ListTag stringMessages(String... values) {
        ListTag messages = new ListTag();
        for (String value : values) {
            messages.add(StringTag.valueOf(value));
        }
        return messages;
    }

    private static CompoundTag componentWithExtra(String value) {
        CompoundTag component = new CompoundTag();
        component.putString("text", "");
        component.put("extra", stringMessages(value));
        return component;
    }
}
