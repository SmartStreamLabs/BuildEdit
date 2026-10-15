package com.smartstreamlabs.buildedit.entity;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

public final class BuildEditEntities {
    private static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, BuildEdit.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<CollapseFragmentEntity>> COLLAPSE_FRAGMENT = TYPES.register(
            "collapse_fragment", () -> EntityType.Builder.<CollapseFragmentEntity>of(CollapseFragmentEntity::new, MobCategory.MISC)
                    .sized(5.8F, 5.8F).clientTrackingRange(256).updateInterval(1)
                    .setShouldReceiveVelocityUpdates(true)
                    .build(ResourceKey.create(Registries.ENTITY_TYPE, BuildEdit.id("collapse_fragment"))));

    private BuildEditEntities() {}
    public static void register(IEventBus bus) { TYPES.register(bus); }
}
