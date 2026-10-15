package com.smartstreamlabs.buildedit.biome;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;

import java.util.List;

/** Runtime registry lookup only: vanilla, Forge mods and datapacks all participate automatically. */
final class BiomeVegetationCatalog {
    List<String> biomeIds(ServerPlayer player) {
        Registry<Biome> registry = player.level().registryAccess().lookupOrThrow(Registries.BIOME);
        return registry.keySet().stream().map(Identifier::toString).sorted().toList();
    }
}
