package com.smartstreamlabs.buildedit.item;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

import java.util.function.Supplier;

/** BuildEdit-owned tools deliberately use their own item ids to avoid WorldEdit wand conflicts. */
public final class BuildEditItems {
    private static final ResourceKey<Item> SELECTION_AXE_KEY =
            ResourceKey.create(Registries.ITEM, BuildEdit.id("selection_axe"));
    private static Item selectionAxe;
    public static final Supplier<Item> SELECTION_AXE = () -> selectionAxe;

    public static void register() {
        if (selectionAxe != null) {
            return;
        }
        selectionAxe = Registry.register(BuiltInRegistries.ITEM, BuildEdit.id("selection_axe"),
            new AxeItem(ToolMaterial.WOOD, 3.0F, -3.2F,
                    new Item.Properties().setId(SELECTION_AXE_KEY).stacksTo(1)) {
                @Override
                public boolean isFoil(ItemStack stack) {
                    return true;
                }
            });
    }

    private BuildEditItems() {
    }

    public static boolean isSelectionAxe(ItemStack stack) {
        return stack.is(SELECTION_AXE.get());
    }

    public static boolean isHeldBy(Player player) {
        return isPreviewAxe(player.getMainHandItem()) || isPreviewAxe(player.getOffhandItem());
    }

    /** Preview visibility accepts every axe; selection clicks remain limited to the BuildEdit axe. */
    public static boolean isPreviewAxe(ItemStack stack) {
        return isSelectionAxe(stack) || stack.getItem() instanceof AxeItem;
    }
}
