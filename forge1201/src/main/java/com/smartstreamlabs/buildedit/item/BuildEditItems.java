package com.smartstreamlabs.buildedit.item;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** BuildEdit-owned tools deliberately use their own item ids to avoid WorldEdit wand conflicts. */
public final class BuildEditItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, BuildEdit.MOD_ID);

    public static final RegistryObject<Item> SELECTION_AXE = ITEMS.register("selection_axe",
            () -> new AxeItem(Tiers.WOOD, 3.0F, -3.2F, new Item.Properties().stacksTo(1)) {
                @Override
                public boolean isFoil(ItemStack stack) {
                    return true;
                }
            });

    private BuildEditItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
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
