package com.smartstreamlabs.buildedit.entity;

import com.smartstreamlabs.buildedit.BuildEdit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class BuildEditEntities {
    private static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, BuildEdit.MOD_ID);

    public static final RegistryObject<EntityType<CollapseFragmentEntity>> COLLAPSE_FRAGMENT = TYPES.register(
            "collapse_fragment", () -> EntityType.Builder.<CollapseFragmentEntity>of(CollapseFragmentEntity::new, MobCategory.MISC)
                    .sized(5.8F, 5.8F).clientTrackingRange(256).updateInterval(1)
                    .setShouldReceiveVelocityUpdates(true).build(BuildEdit.MOD_ID + ":collapse_fragment"));

    private BuildEditEntities() {}
    public static void register(IEventBus bus) { TYPES.register(bus); }
}
