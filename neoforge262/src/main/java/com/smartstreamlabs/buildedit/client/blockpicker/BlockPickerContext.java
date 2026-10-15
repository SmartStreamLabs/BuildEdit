package com.smartstreamlabs.buildedit.client.blockpicker;

import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/** Reusable material categories. More contexts can add their own rules later. */
public enum BlockPickerContext {
    ROAD_SURFACE("Road Material"),
    SIDEWALK("Sidewalk Material"),
    FOUNDATION("Foundation Material"),
    CITYROAD_ROAD("CityRoad Surface"),
    CITYROAD_SIDEWALK("CityRoad Sidewalk"),
    CITYROAD_BIKE("CityRoad Bike Lane"),
    CITYROAD_CURB("CityRoad Curb"),
    CITYROAD_MARKING("CityRoad Marking"),
    CITYROAD_MEDIAN("CityRoad Median"),
    STYLE_SWAP("Replace Block");

    private final String title;

    BlockPickerContext(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }

    /**
     * Blocks without a normal item representation cannot be picked or shown usefully in this GUI.
     * This deliberately avoids a hard-coded list so normal modded blocks remain supported.
     */
    public boolean allows(Block block) {
        if (block.defaultBlockState().isAir() || block.asItem() == Items.AIR) return false;
        if (this != STYLE_SWAP) return true;
        return !block.defaultBlockState().hasBlockEntity()
                && !(block instanceof net.minecraft.world.level.block.DoorBlock)
                && !(block instanceof net.minecraft.world.level.block.BedBlock)
                && !(block instanceof net.minecraft.world.level.block.DoublePlantBlock);
    }
}
