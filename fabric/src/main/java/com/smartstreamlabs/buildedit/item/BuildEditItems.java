package com.smartstreamlabs.buildedit.item;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.function.Supplier;

/** BuildEdit-owned tools deliberately use their own item ids to avoid WorldEdit wand conflicts. */
public final class BuildEditItems {
    private static Item selectionAxe;
    public static final Supplier<Item> SELECTION_AXE = () -> selectionAxe;

    public static void register() {
        if (selectionAxe != null) {
            return;
        }
        selectionAxe = Registry.register(BuiltInRegistries.ITEM, BuildEdit.id("selection_axe"),
            new AxeItem(Tiers.WOOD, new Item.Properties()
                    .attributes(AxeItem.createAttributes(Tiers.WOOD, 3.0F, -3.2F)).stacksTo(1)) {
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
