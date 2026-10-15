package com.smartstreamlabs.buildedit.fabric;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.command.BuildEditCommands;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.entity.BuildEditEntities;
import com.smartstreamlabs.buildedit.forest.BuildEditSelectionEvents;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.schematic.PrivateSchematicSaveService;
import com.smartstreamlabs.buildedit.worldedit.FabricPlayerLookup;
import com.smartstreamlabs.buildedit.worldedit.WorldEditPerformanceBridge;
import com.smartstreamlabs.buildedit.worldedit.WorldEditSchematicSaveBridge;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

public final class BuildEditFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        BuildEditConfig.load();
        BuildEditItems.register();
        BuildEditEntities.register();
        BuildEditNetworking.registerPayloads();
        BuildEditCommands commands = new BuildEditCommands(BuildEdit.PREVIEWS, BuildEdit.SCHEDULER,
                BuildEdit.FORESTS, BuildEdit.ROADS, BuildEdit.TERRAIN_SMOOTH, BuildEdit.PATHS,
                BuildEdit.RIVERS, BuildEdit.BIOMES, BuildEdit.BLENDS);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                commands.register(dispatcher));

        BuildEditSelectionEvents selections = new BuildEditSelectionEvents(BuildEdit.FORESTS);
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) ->
                player instanceof ServerPlayer serverPlayer
                        ? selections.onLeftClickBlock(serverPlayer, pos, player.getItemInHand(hand))
                        : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, world, hand, hit) ->
                player instanceof ServerPlayer serverPlayer
                        ? selections.onRightClickBlock(serverPlayer, hit.getBlockPos(), player.getItemInHand(hand))
                        : InteractionResult.PASS);

        WorldEditPerformanceBridge worldEditPerformance = new WorldEditPerformanceBridge(BuildEdit.SCHEDULER);
        com.sk89q.worldedit.WorldEdit.getInstance().getEventBus().register(worldEditPerformance);
        com.sk89q.worldedit.WorldEdit.getInstance().getEventBus().register(new WorldEditSchematicSaveBridge());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            commands.onPlayerLoggedIn(handler.player);
            FabricPlayerLookup.joined(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.player;
            FabricPlayerLookup.left(player);
            BuildEdit.MATERIALS.onLogout(player);
            BuildEdit.STYLE_SWAPS.onLogout(player);
            BuildEdit.SCHEMATIC_LOADS.onLogout(player);
            BuildEdit.UPLOADS.onPlayerLogout(player);
            BuildEdit.SAVED_SCHEMATIC_DELIVERIES.onPlayerLogout(player);
            PrivateSchematicSaveService.INSTANCE.onPlayerLogout(player);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            BuildEdit.SCHEDULER.tick(server);
            BuildEdit.MATERIALS.tick(server);
            BuildEdit.STYLE_SWAPS.tick(server);
            BuildEdit.RIVERS.tick(server);
            BuildEdit.UPLOADS.tick(server);
            BuildEdit.SAVED_SCHEMATIC_DELIVERIES.tick(server);
            PrivateSchematicSaveService.INSTANCE.tick(server);
            worldEditPerformance.tick(server);
        });
    }
}
