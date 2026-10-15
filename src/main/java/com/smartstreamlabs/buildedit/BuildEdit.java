package com.smartstreamlabs.buildedit;

import com.mojang.logging.LogUtils;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.biome.BiomeService;
import com.smartstreamlabs.buildedit.blend.BlendService;
import com.smartstreamlabs.buildedit.cityroad.CityRoadService;
import com.smartstreamlabs.buildedit.cliff.CliffService;
import com.smartstreamlabs.buildedit.structure.tomb.TombService;
import com.smartstreamlabs.buildedit.command.BuildEditCommands;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.forest.BuildEditSelectionEvents;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.forest.ForestService;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.entity.BuildEditEntities;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.path.PathService;
import com.smartstreamlabs.buildedit.nature.NatureService;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.road.RoadService;
import com.smartstreamlabs.buildedit.river.RiverService;
import com.smartstreamlabs.buildedit.terrain.TerrainSmoothService;
import com.smartstreamlabs.buildedit.worldedit.WorldEditPerformanceBridge;
import com.smartstreamlabs.buildedit.worldedit.WorldEditSchematicSaveBridge;
import com.smartstreamlabs.buildedit.upload.SchematicUploadService;
import com.smartstreamlabs.buildedit.upload.SchematicSaveDeliveryService;
import com.smartstreamlabs.buildedit.schematic.PrivateSchematicSaveService;
import com.smartstreamlabs.buildedit.schematic.SchematicLoadService;
import com.smartstreamlabs.buildedit.styleswap.StyleSwapService;
import com.smartstreamlabs.buildedit.material.MaterialListService;
import com.smartstreamlabs.buildedit.biome.BiomePlacement;
import com.smartstreamlabs.buildedit.build.BuildJob;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(BuildEdit.MOD_ID)
public final class BuildEdit {
    public static final String MOD_ID = "buildedit";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final BuildPreviewManager PREVIEWS = new BuildPreviewManager();
    public static final BuildScheduler SCHEDULER = new BuildScheduler();
    public static final MaterialListService MATERIALS = new MaterialListService();
    public static final StyleSwapService STYLE_SWAPS = new StyleSwapService(PREVIEWS);
    public static final SchematicLoadService SCHEMATIC_LOADS = new SchematicLoadService(PREVIEWS);
    public static final ForestSelectionManager SELECTIONS = new ForestSelectionManager();
    public static final ForestService FORESTS = new ForestService(SELECTIONS, PREVIEWS);
    public static final RoadService ROADS = new RoadService(SELECTIONS, PREVIEWS);
    public static final TerrainSmoothService TERRAIN_SMOOTH = new TerrainSmoothService(SELECTIONS, PREVIEWS);
    public static final PathService PATHS = new PathService(SELECTIONS, PREVIEWS);
    public static final RiverService RIVERS = new RiverService(SELECTIONS, PREVIEWS);
    public static final CityRoadService CITY_ROADS = new CityRoadService(SELECTIONS, PREVIEWS);
    public static final CliffService CLIFFS = new CliffService(SELECTIONS, PREVIEWS);
    public static final TombService TOMBS = new TombService(SELECTIONS, PREVIEWS);
    public static final NatureService NATURE = new NatureService(SELECTIONS, PREVIEWS);
    public static final BiomeService BIOMES = new BiomeService(SELECTIONS, PREVIEWS);
    public static final BlendService BLENDS = new BlendService(PREVIEWS);
    public static final SchematicUploadService UPLOADS = new SchematicUploadService();
    public static final SchematicSaveDeliveryService SAVED_SCHEMATIC_DELIVERIES = new SchematicSaveDeliveryService();

    public BuildEdit(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, BuildEditConfig.SPEC, "buildedit-common.toml");
        modEventBus.addListener(BuildEditNetworking::registerPayloads);
        BuildEditItems.register(modEventBus);
        BuildEditEntities.register(modEventBus);

        NeoForge.EVENT_BUS.register(new BuildEditCommands(PREVIEWS, SCHEDULER, FORESTS, ROADS, TERRAIN_SMOOTH,
                PATHS, RIVERS, BIOMES, BLENDS));
        NeoForge.EVENT_BUS.register(new BuildEditSelectionEvents(FORESTS));
        NeoForge.EVENT_BUS.register(SCHEDULER);
        NeoForge.EVENT_BUS.register(MATERIALS);
        NeoForge.EVENT_BUS.register(STYLE_SWAPS);
        NeoForge.EVENT_BUS.register(SCHEMATIC_LOADS);
        NeoForge.EVENT_BUS.register(RIVERS);
        NeoForge.EVENT_BUS.register(UPLOADS);
        NeoForge.EVENT_BUS.register(SAVED_SCHEMATIC_DELIVERIES);
        NeoForge.EVENT_BUS.register(PrivateSchematicSaveService.INSTANCE);
        WorldEditPerformanceBridge worldEditBridge = new WorldEditPerformanceBridge(SCHEDULER);
        NeoForge.EVENT_BUS.register(worldEditBridge);
        NeoForge.EVENT_BUS.register(new WorldEditSchematicSaveBridge());
        com.sk89q.worldedit.WorldEdit.getInstance().getEventBus().register(worldEditBridge);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /** The normal preview-to-build transition. */
    public static void startPlacement(ServerPlayer player, java.util.UUID previewId) throws BuildEditException {
        SchematicPreview preview = PREVIEWS.get(player)
                .filter(candidate -> candidate.id().equals(previewId))
                .orElseThrow(() -> new BuildEditException("The preview is no longer active."));
        if (RIVERS.isActive(player)) RIVERS.requireReadyForConfirm(player, preview);
        BiomePlacement biomePlacement = BIOMES.placementFor(player, preview).orElse(null);
        BuildJob job = SCHEDULER.start(player, preview, biomePlacement);
        PREVIEWS.confirm(player);
        RIVERS.finish(player);
        BIOMES.consume(player, preview);
        player.displayClientMessage(Component.literal("BuildEdit: build started at "
                        + preview.anchor().getX() + ", " + preview.anchor().getY() + ", " + preview.anchor().getZ()
                        + " with " + job.speed() + " blocks/tick.")
                .withStyle(ChatFormatting.GREEN), false);
    }
}

