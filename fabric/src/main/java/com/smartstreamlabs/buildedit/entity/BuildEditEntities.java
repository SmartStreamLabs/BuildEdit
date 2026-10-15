package com.smartstreamlabs.buildedit.entity;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.function.Supplier;

public final class BuildEditEntities {
    private static EntityType<CollapseFragmentEntity> collapseFragment;
    public static final Supplier<EntityType<CollapseFragmentEntity>> COLLAPSE_FRAGMENT = () -> collapseFragment;

    private BuildEditEntities() {}
    public static void register() {
        if (collapseFragment != null) {
            return;
        }
        collapseFragment = Registry.register(BuiltInRegistries.ENTITY_TYPE, BuildEdit.id("collapse_fragment"),
                EntityType.Builder.<CollapseFragmentEntity>of(CollapseFragmentEntity::new, MobCategory.MISC)
                        .sized(5.8F, 5.8F).clientTrackingRange(256).updateInterval(1)
                        .build(BuildEdit.MOD_ID + ":collapse_fragment"));
    }
}
