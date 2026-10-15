package com.smartstreamlabs.buildedit.command;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.regions.Region;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.build.BuildJob;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.build.ClearBlocksJob;
import com.smartstreamlabs.buildedit.build.CollapseJob;
import com.smartstreamlabs.buildedit.build.CollapseMode;
import com.smartstreamlabs.buildedit.build.PlacementMode;
import com.smartstreamlabs.buildedit.biome.BiomePlacement;
import com.smartstreamlabs.buildedit.biome.BiomeService;
import com.smartstreamlabs.buildedit.biome.BiomeTransformationPlan;
import com.smartstreamlabs.buildedit.blend.BlendService;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.forest.ForestPlan;
import com.smartstreamlabs.buildedit.forest.ForestService;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.nature.NaturePlan;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.path.PathPlan;
import com.smartstreamlabs.buildedit.path.PathService;
import com.smartstreamlabs.buildedit.road.RoadService;
import com.smartstreamlabs.buildedit.river.RiverPlan;
import com.smartstreamlabs.buildedit.river.RiverService;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.schematic.PrivateSchematicSaveService;
import com.smartstreamlabs.buildedit.schematic.SchematicExportFormat;
import com.smartstreamlabs.buildedit.terrain.ProceduralTerrainGenerator;
import com.smartstreamlabs.buildedit.terrain.TerrainSettings;
import com.smartstreamlabs.buildedit.terrain.TerrainType;
import com.smartstreamlabs.buildedit.terrain.TerrainSmoothPlan;
import com.smartstreamlabs.buildedit.terrain.TerrainSmoothService;
import com.smartstreamlabs.buildedit.worldedit.WorldEditSelectionBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Prediction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;

public final class BuildEditCommands {
    private final BuildPreviewManager previews;
    private final BuildScheduler scheduler;
    private final ForestService forests;
    private final RoadService roads;
    private final TerrainSmoothService terrainSmooth;
    private final PathService paths;
    private final RiverService rivers;
    private final BiomeService biomes;
    private final BlendService blends;

    public BuildEditCommands(BuildPreviewManager previews, BuildScheduler scheduler, ForestService forests,
                             RoadService roads, TerrainSmoothService terrainSmooth, PathService paths, RiverService rivers, BiomeService biomes,
                             BlendService blends) {
        this.previews = previews;
        this.scheduler = scheduler;
        this.forests = forests;
        this.roads = roads;
        this.terrainSmooth = terrainSmooth;
        this.paths = paths;
        this.rivers = rivers;
        this.biomes = biomes;
        this.blends = blends;
    }

    @SubscribeEvent
    public void register(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            previews.ensurePrivateDirectories(player);
        }
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // Minecraft sends //command as /command after removing the first slash on the client.
        dispatcher.register(buildEditRoot("/buildedit"));
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildEditRoot(String commandName) {
        return Commands.literal(commandName)
                .requires(this::canUse)
                .then(Commands.literal("preview")
                        .then(Commands.argument("schematicName", StringArgumentType.greedyString())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        previews.listSchematicNames(context.getSource().getPlayerOrException()), builder))
                                .executes(this::preview)))
                .then(Commands.literal("folder").executes(this::openFolder))
                .then(Commands.literal("materials").executes(this::materials))
                .then(Commands.literal("styleswap").executes(this::styleSwap))
                .then(Commands.literal("import")
                        .executes(this::requestImport)
                        .then(Commands.argument("fileName", StringArgumentType.word())
                                .executes(this::requestImport)))
                .then(saveCommand())
                .then(Commands.literal("move")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(this::move)))
                .then(Commands.literal("pos1").executes(this::setPos1))
                .then(Commands.literal("pos2").executes(this::setPos2))
                .then(Commands.literal("wand").executes(this::giveWand))
                .then(modeCommand())
                .then(forestCommand())
                .then(biomeCommand())
                .then(blendCommand())
                .then(roadCommand())
                .then(Commands.literal("cityroad").executes(this::openCityRoadDesigner))
                .then(Commands.literal("nature").executes(this::openNatureDesigner))
                .then(Commands.literal("tomb").executes(this::tomb))
                .then(Commands.literal("path").executes(this::path))
                .then(terrainSmoothCommand())
                .then(terrainCommand(TerrainType.MOUNTAIN))
                .then(terrainCommand(TerrainType.CAVE))
                .then(Commands.literal("cliff").executes(this::openCliffDesigner))
                .then(terrainCommand(TerrainType.CRATER))
                .then(terrainCommand(TerrainType.VOLCANO))
                .then(terrainCommand(TerrainType.ISLAND))
                .then(terrainCommand(TerrainType.CANYON))
                .then(Commands.literal("river").executes(this::river))
                .then(Commands.literal("rotate")
                        .then(Commands.argument("degrees", IntegerArgumentType.integer())
                                .executes(this::rotate)))
                .then(Commands.literal("mirror")
                        .then(Commands.argument("axis", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(new String[]{"x", "z"}, builder))
                                .executes(this::mirror)))
                .then(Commands.literal("scale")
                        .then(Commands.argument("percent", IntegerArgumentType.integer(25, 400))
                                .executes(this::scale)))
                .then(carveCommand())
                .then(Commands.literal("confirm").executes(this::confirm))
                .then(Commands.literal("cancel").executes(this::cancel))
                .then(Commands.literal("stop").executes(this::stop))
                .then(Commands.literal("pause").executes(this::pause))
                .then(Commands.literal("resume").executes(this::resume))
                .then(Commands.literal("speed")
                        .then(Commands.argument("blocksPerTick", IntegerArgumentType.integer(1, 100_000))
                                .executes(this::speed)))
                .then(Commands.literal("previewmode")
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"simple"}, builder))
                                .executes(this::previewMode)))
                .then(Commands.literal("previewstyle")
                        .then(Commands.argument("style", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"simple"}, builder))
                                .executes(this::previewStyle)))
                .then(Commands.literal("clearblocks").executes(this::clearBlocks))
                .then(collapseCommand())
                .then(countNearCommand())
                .then(Commands.literal("status").executes(this::status))
                .then(Commands.literal("undo")
                        .executes(this::undo)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(this::undoPlayer)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> collapseCommand() {
        return Commands.literal("collapse")
                .executes(context -> collapse(context, null, false, false, null, null))
                .then(Commands.literal("confirm")
                        .executes(context -> collapse(context, null, false, true, null, null)))
                .then(Commands.literal("down")
                        .executes(context -> collapseMode(context, false, "down", false))
                        .then(Commands.literal("confirm")
                                .executes(context -> collapseMode(context, false, "down", true))))
                .then(Commands.literal("topple")
                        .then(Commands.argument("toppleDirection", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"north", "east", "south", "west"}, builder))
                                .executes(context -> collapseMode(context, true,
                                        StringArgumentType.getString(context, "toppleDirection"), false))
                                .then(Commands.literal("confirm")
                                        .executes(context -> collapseMode(context, true,
                                                StringArgumentType.getString(context, "toppleDirection"), true)))))
                .then(Commands.literal("selection")
                        .executes(context -> collapse(context, null, true, false, null, null))
                        .then(Commands.literal("confirm")
                                .executes(context -> collapse(context, null, true, true, null, null)))
                        .then(Commands.literal("direction")
                                .then(Commands.argument("collapseDirection", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                new String[]{"radial", "down", "up", "north", "south", "west", "east"}, builder))
                                        .executes(context -> collapse(context, null, true, false,
                                                StringArgumentType.getString(context, "collapseDirection"), null))
                                        .then(Commands.literal("confirm")
                                                .executes(context -> collapse(context, null, true, true,
                                                        StringArgumentType.getString(context, "collapseDirection"), null)))
                                        .then(Commands.literal("start")
                                                .then(Commands.argument("collapseStart", BlockPosArgument.blockPos())
                                                        .executes(context -> collapse(context, null, true, false,
                                                                StringArgumentType.getString(context, "collapseDirection"),
                                                                BlockPosArgument.getBlockPos(context, "collapseStart")))
                                                        .then(Commands.literal("confirm")
                                                                .executes(context -> collapse(context, null, true, true,
                                                                        StringArgumentType.getString(context, "collapseDirection"),
                                                                        BlockPosArgument.getBlockPos(context, "collapseStart")))))))))
                .then(Commands.literal("cancel").executes(this::cancel))
                .then(Commands.literal("speed").then(Commands.argument("blocksPerTick", IntegerArgumentType.integer(1, 100_000))
                        .executes(this::speed)))
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 256))
                        .executes(context -> collapse(context, IntegerArgumentType.getInteger(context, "radius"), false,
                                false, "radial", null))
                        .then(Commands.literal("confirm")
                                .executes(context -> collapse(context, IntegerArgumentType.getInteger(context, "radius"),
                                        false, true, "radial", null))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> saveCommand() {
        return Commands.literal("save")
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(this::showSaveFormatMenu)
                        // Backwards-compatible force-save spelling: this keeps using the current
                        // WorldEdit clipboard and the historical Sponge .schem writer.
                        .then(Commands.literal("overwrite")
                                .executes(context -> savePrivateSchematic(context, true)))
                        .then(Commands.argument("format", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"buildedit", "schem", "nbt", "litematic"}, builder))
                                .executes(context -> startSelectionExport(context, false))
                                .then(Commands.literal("overwrite")
                                        .executes(context -> startSelectionExport(context, true)))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> countNearCommand() {
        return Commands.literal("countnear")
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 256))
                        .then(Commands.argument("block", IdentifierArgument.id())
                                .suggests((context, builder) -> {
                                    BuiltInRegistries.BLOCK.keySet().stream()
                                            .filter(id -> BuiltInRegistries.BLOCK.getValue(id) != net.minecraft.world.level.block.Blocks.AIR)
                                            .map(Identifier::toString)
                                            .forEach(builder::suggest);
                                    return builder.buildFuture();
                                })
                                .executes(this::countNear)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> forestCommand() {
        return Commands.literal("forest")
                .executes(this::forestFromCurrentBiome)
                .then(Commands.literal("regenerate").executes(this::regenerateForest))
                .then(Commands.argument("biome", IdentifierArgument.id())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                forests.biomeIds(context.getSource().getPlayerOrException()), builder))
                        .executes(this::forest));
    }

    private LiteralArgumentBuilder<CommandSourceStack> biomeCommand() {
        return Commands.literal("biome")
                .then(Commands.literal("reset").executes(this::resetBiome))
                .then(Commands.argument("biome", IdentifierArgument.id())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                biomes.biomeIds(context.getSource().getPlayerOrException()), builder))
                          .executes(this::biome));
    }

    private LiteralArgumentBuilder<CommandSourceStack> blendCommand() {
        return Commands.literal("blend")
                .executes(this::showBlend)
                .then(Commands.literal("on")
                        .executes(context -> setBlend(context, true, false))
                        .then(Commands.literal("confirm")
                                .executes(context -> setBlend(context, true, true))))
                .then(Commands.literal("off").executes(context -> setBlend(context, false, true)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> roadCommand() {
        return Commands.literal("road")
                .executes(this::openDefaultRoadSettings)
                .then(Commands.argument("roadBlock", IdentifierArgument.id())
                        .suggests((context, builder) -> {
                            BuiltInRegistries.BLOCK.keySet().stream()
                                    .filter(id -> BuiltInRegistries.BLOCK.getValue(id) != net.minecraft.world.level.block.Blocks.AIR)
                                    .map(Identifier::toString)
                                    .forEach(builder::suggest);
                            return builder.buildFuture();
                        })
                    .executes(this::openRoadSettings));
    }

    private LiteralArgumentBuilder<CommandSourceStack> modeCommand() {
        return Commands.literal("mode")
                .executes(this::showPlacementMode)
                .then(Commands.argument("mode", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                new String[]{"instant", "performance", "floor_by_floor"}, builder))
                        .executes(this::setPlacementMode)
                        .then(Commands.argument("floorHeight", IntegerArgumentType.integer(1, 64))
                                .executes(this::setPlacementModeWithFloorHeight)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> carveCommand() {
        return Commands.literal("carve")
                .executes(this::showCarveTerrain)
                .then(Commands.argument("state", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(new String[]{"on", "off"}, builder))
                        .executes(context -> setCarveTerrain(context, false))
                        .then(Commands.literal("confirm")
                                .executes(context -> setCarveTerrain(context, true))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> terrainCommand(TerrainType type) {
        return Commands.literal(type.commandName())
                .executes(context -> terrain(context, type, type.defaultVariant(),
                        BuildEditConfig.terrainWidth(), BuildEditConfig.terrainHeight(),
                        BuildEditConfig.terrainDepth(), randomSeed(context)))
                .then(Commands.argument("preset", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(type.variants(), builder))
                        .executes(context -> terrain(context, type,
                                StringArgumentType.getString(context, "preset"),
                                BuildEditConfig.terrainWidth(), BuildEditConfig.terrainHeight(),
                                BuildEditConfig.terrainDepth(), randomSeed(context)))
                        .then(Commands.argument("width", IntegerArgumentType.integer(8, 512))
                                .executes(context -> terrain(context, type,
                                        StringArgumentType.getString(context, "preset"),
                                        IntegerArgumentType.getInteger(context, "width"),
                                        BuildEditConfig.terrainHeight(),
                                        IntegerArgumentType.getInteger(context, "width"),
                                        randomSeed(context)))
                                .then(Commands.argument("height", IntegerArgumentType.integer(6, 384))
                                        .executes(context -> terrain(context, type,
                                                StringArgumentType.getString(context, "preset"),
                                                IntegerArgumentType.getInteger(context, "width"),
                                                IntegerArgumentType.getInteger(context, "height"),
                                                IntegerArgumentType.getInteger(context, "width"),
                                                randomSeed(context)))
                                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                                .executes(context -> terrain(context, type,
                                                        StringArgumentType.getString(context, "preset"),
                                                        IntegerArgumentType.getInteger(context, "width"),
                                                        IntegerArgumentType.getInteger(context, "height"),
                                                        IntegerArgumentType.getInteger(context, "width"),
                                                        LongArgumentType.getLong(context, "seed")))))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> terrainSmoothCommand() {
        return Commands.literal("terrain")
                .then(Commands.literal("smooth").executes(this::smoothTerrain));
    }

    private boolean canUse(CommandSourceStack source) {
        return !BuildEditConfig.operatorOnly() || source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private int preview(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            BuildEdit.SCHEMATIC_LOADS.begin(player, StringArgumentType.getString(context, "schematicName"));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int biome(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            Identifier target = IdentifierArgument.getId(context, "biome");
            BiomeTransformationPlan plan = biomes.preview(player, target, randomSeed(context));
            success(context.getSource(), "Biome preview: " + plan.targetBiome() + ", " + plan.surfaceColumns()
                    + " natural surface columns, " + plan.blockChanges() + " block changes, "
                    + plan.estimatedQuartChanges() + " biome quart changes across " + plan.affectedChunks()
                    + " chunks. Use //buildedit confirm to start.");
            BuildEdit.LOGGER.info("BuildEdit Biome Transformation: target {}, surface columns {}, block changes {}, "
                            + "biome quart changes {}, trees {}, vegetation {}, affected chunks {}",
                    plan.targetBiome(), plan.surfaceColumns(), plan.blockChanges(), plan.estimatedQuartChanges(),
                    plan.treesPlanned(), plan.vegetationPlacements(), plan.affectedChunks());
            return plan.blockChanges();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int showBlend(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            boolean enabled = blends.isEnabled(player);
            success(context.getSource(), "Blend: " + (enabled ? "ON" : "OFF")
                    + ". Use //buildedit blend " + (enabled ? "off" : "on")
                    + " to " + (enabled ? "place schematics normally." : "fill beneath schematic placements."));
            return enabled ? 1 : 0;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int setBlend(CommandContext<CommandSourceStack> context, boolean enabled, boolean confirmed) {
        try {
            if (enabled && !confirmed) {
                return dangerousWarning(context.getSource(), "BLEND",
                        "This can add many foundation blocks beneath the schematic and overwrite terrain. "
                                + "Check the preview and use //buildedit blend on confirm to enable it.");
            }
            ServerPlayer player = context.getSource().getPlayerOrException();
            BlendService.ToggleResult result = blends.setEnabled(player, enabled);
            String message = "Blend is now " + (enabled ? "ON" : "OFF") + ".";
            if (result.previewUpdated()) {
                message += enabled
                        ? " Current preview updated with " + result.fillBlocks() + " foundation blocks."
                        : " Current preview updated without foundation fill.";
            }
            success(context.getSource(), message);
            return result.fillBlocks();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int openFolder(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            BuildEditNetworking.openBuildEditFolder(player);
            success(context.getSource(), "Opening your local BuildEdit folder.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int requestImport(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String requestedFile = context.getNodes().stream()
                    .anyMatch(node -> node.getNode().getName().equals("fileName"))
                    ? StringArgumentType.getString(context, "fileName")
                    : "";
            BuildEditNetworking.requestLocalImport(player, requestedFile);
            success(context.getSource(), requestedFile.isBlank()
                    ? "Scanning your local BuildEdit import folder."
                    : "Importing local file " + requestedFile + ".");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int move(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            BlockPos anchor = BlockPosArgument.getLoadedBlockPos(context, "pos");
            if (rivers.isActive(player)) rivers.moveTo(player, anchor);
            else previews.move(player, anchor);
            success(context.getSource(), "Preview moved to " + formatPos(anchor) + ".");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int setPos1(CommandContext<CommandSourceStack> context) {
        return setSelectionPosition(context, true);
    }

    private int setPos2(CommandContext<CommandSourceStack> context) {
        return setSelectionPosition(context, false);
    }

    private int setSelectionPosition(CommandContext<CommandSourceStack> context, boolean first) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            BlockPos position;
            if (player.getAbilities().flying) {
                // A distant raycast is not useful while positioning an aerial selection.
                position = player.blockPosition();
            } else {
                HitResult hit = player.pick(128.0D, 1.0F, false);
                if (!(hit instanceof BlockHitResult blockHit)) {
                    throw new BuildEditException("Look at a block within 128 blocks first.");
                }
                position = blockHit.getBlockPos();
            }
            if (first) {
                forests.setPos1(player, position);
            } else {
                forests.setPos2(player, position);
            }
            WorldEditSelectionBridge.select(player, position, first);
            BuildEditNetworking.sendSelectionMarkers(player, forests.pos1(player).orElse(null), forests.pos2(player).orElse(null));
            success(context.getSource(), "Pos" + (first ? "1" : "2") + " set to " + formatPos(position) + ".");
            forests.selection(player).ifPresent(selection -> success(context.getSource(), "Selection: "
                    + selection.width() + " x " + selection.height() + " x " + selection.depth() + "."));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int rotate(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            int degrees = IntegerArgumentType.getInteger(context, "degrees");
            SchematicPreview preview = rivers.isActive(player)
                    ? rivers.rotate(player, degrees) : previews.rotate(player, degrees);
            success(context.getSource(), "Preview rotation is now " + preview.transform().rotation() + " degrees.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int mirror(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            String axis = StringArgumentType.getString(context, "axis");
            if (rivers.isActive(player)) rivers.mirror(player, axis);
            else previews.mirror(player, axis);
            success(context.getSource(), "Preview mirrored on " + axis.toLowerCase() + " axis.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int scale(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            int percent = IntegerArgumentType.getInteger(context, "percent");
            SchematicPreview preview = previews.scale(player, percent);
            success(context.getSource(), "Preview scaled to " + percent + "% ("
                    + preview.schematic().size().getX() + " x "
                    + preview.schematic().size().getY() + " x "
                    + preview.schematic().size().getZ() + ").");
            return percent;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int showCarveTerrain(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            SchematicPreview preview = previews.get(player)
                    .orElseThrow(() -> new BuildEditException("No active schematic preview."));
            success(context.getSource(), "Carve Terrain: " + (preview.placeAir() ? "ON" : "OFF"));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int setCarveTerrain(CommandContext<CommandSourceStack> context, boolean confirmed) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String state = StringArgumentType.getString(context, "state");
            boolean enabled;
            if (state.equalsIgnoreCase("on")) {
                enabled = true;
            } else if (state.equalsIgnoreCase("off")) {
                enabled = false;
            } else {
                throw new BuildEditException("Carve Terrain must be on or off.");
            }
            if (enabled && !confirmed) {
                return dangerousWarning(context.getSource(), "CARVE",
                        "Schematic air can permanently delete every existing block inside the schematic volume. "
                                + "Check the preview and use //buildedit carve on confirm to enable it.");
            }
            previews.carveTerrain(player, enabled);
            success(context.getSource(), enabled
                    ? "Carve Terrain enabled for this preview. Schematic air will clear existing blocks on Confirm."
                    : "Carve Terrain disabled. Schematic air will be ignored.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int terrain(CommandContext<CommandSourceStack> context, TerrainType type, String preset,
                        int width, int height, int depth, long seed) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            String variant = type.normalizeVariant(preset);
            TerrainSettings settings = new TerrainSettings(
                    width,
                    height,
                    depth,
                    seed,
                    variant,
                    BuildEditConfig.terrainRoughness(),
                    BuildEditConfig.terrainCaveDensity(),
                    BuildEditConfig.terrainTreeDensity(),
                    BuildEditConfig.terrainSnowHeight()
            );
            SchematicData terrain = ProceduralTerrainGenerator.generate(player, type, settings);
            SchematicPreview preview = previews.create(player, terrain);
            success(context.getSource(), "Terrain preview loaded: " + type.commandName() + " " + variant
                    + " (" + preview.schematic().blocks().size() + " blocks, seed " + seed + ").");
            return preview.schematic().blocks().size();
        } catch (IllegalArgumentException exception) {
            return fail(context.getSource(), new BuildEditException(exception.getMessage()));
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int smoothTerrain(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            TerrainSmoothPlan plan = terrainSmooth.preview(player);
            success(context.getSource(), "Terrain Smooth preview: area " + plan.selection().width() + " x "
                    + plan.selection().depth() + ", " + plan.smoothableColumns() + "/" + plan.selectedColumns()
                    + " terrain columns, " + plan.changedColumns() + " changed columns, "
                    + plan.changedBlocks() + " block changes, " + plan.protectedColumns()
                    + " protected, " + plan.waterColumns() + " water, " + plan.invalidColumns()
                    + " invalid. Use //buildedit confirm to start.");
            return plan.changedBlocks();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int path(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            PathPlan plan = paths.preview(player);
            success(context.getSource(), "Path preview: " + plan.samples() + " route samples, "
                    + plan.changedBlocks() + " block changes, " + plan.avoidedObstacles()
                    + " detours, " + plan.skippedWaterSegments() + " water skips, seed "
                    + plan.seed() + ". Use //buildedit confirm to start.");
            return plan.changedBlocks();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int river(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            RiverPlan plan = rivers.preview(player);
            success(context.getSource(), "River preview: upstream " + formatPos(plan.upstream())
                    + ", downstream " + formatPos(plan.downstream()) + ", " + plan.stations()
                    + " stations, water " + plan.waterBlocks() + ", banks " + plan.bankBlocks()
                    + ", bed " + plan.bedBlocks() + ", vegetation " + plan.vegetationBlocks()
                    + ". Use //buildedit confirm to start.");
            if (!plan.crossings().isEmpty()) {
                player.sendSystemMessage(Component.literal("BuildEdit: River route intersects " + plan.crossings().size()
                        + " protected road/rail/structure columns. They will be preserved; review the preview.")
                        .withStyle(ChatFormatting.YELLOW), false);
            }
            return plan.schematic().blocks().size() + plan.schematic().carveAirCells().length;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int openCityRoadDesigner(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            BuildEditNetworking.openCityRoadDesigner(player, randomSeed(context));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int openCliffDesigner(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            BuildEditNetworking.openCliffDesigner(player, randomSeed(context));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int openNatureDesigner(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            com.smartstreamlabs.buildedit.forest.ForestSelection selection = BuildEdit.SELECTIONS.require(player);
            BuildEditNetworking.openNatureDesigner(player, selection, randomSeed(context));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int tomb(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            com.smartstreamlabs.buildedit.structure.tomb.AncientCryptGenerator.Result result =
                    BuildEdit.TOMBS.previewAncientCrypt(player, randomSeed(context));
            success(context.getSource(), "Ancient Crypt preview generated: " + result.solid()
                    + " structure blocks and " + result.air() + " excavation blocks. Use //buildedit confirm to start.");
            return result.solid() + result.air();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int giveWand(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            ItemStack wand = new ItemStack(BuildEditItems.SELECTION_AXE.get());
            if (!player.getInventory().add(wand)) {
                player.drop(wand, false, Prediction.SERVER_ONLY);
            }
            success(context.getSource(), "BuildEdit Selection Axe added to your inventory. Left click sets Pos1; right click sets Pos2.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int savePrivateSchematic(CommandContext<CommandSourceStack> context, boolean overwrite) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(NeoForgeAdapter.get().fromNativePlayer(player));
            Clipboard clipboard = session.getClipboard().getClipboard();
            PrivateSchematicSaveService.SaveResult result = PrivateSchematicSaveService.INSTANCE.save(player,
                    StringArgumentType.getString(context, "name"), BuiltInClipboardFormat.SPONGE_SCHEMATIC, clipboard,
                    overwrite);
            String feedback = "Saved " + result.fileName() + "; sending it to your local import folder.";
            if (result.refinedStorageDisks() > 0) {
                feedback += " Captured " + result.refinedStorageDisks() + " Refined Storage disks with "
                        + result.storedItems() + " stored items.";
            }
            success(context.getSource(), feedback);
            for (String warning : result.warnings()) {
                context.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("BuildEdit: " + warning)
                        .withStyle(ChatFormatting.YELLOW), false);
            }
            return 1;
        } catch (EmptyClipboardException exception) {
            return fail(context.getSource(), new BuildEditException("Copy a selection before saving a schematic."));
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int showSaveFormatMenu(CommandContext<CommandSourceStack> context) {
        try {
            context.getSource().getPlayerOrException();
            String name = StringArgumentType.getString(context, "name");
            context.getSource().sendSuccess(() -> Component.literal("BuildEdit: Choose an export format for '" + name
                    + "'. BuildEdit/current keeps the historical Sponge .schem workflow.\n")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(saveFormatButton(name, SchematicExportFormat.BUILDEDIT, ChatFormatting.GREEN))
                    .append(Component.literal("  "))
                    .append(saveFormatButton(name, SchematicExportFormat.SCHEM, ChatFormatting.AQUA))
                    .append(Component.literal("  "))
                    .append(saveFormatButton(name, SchematicExportFormat.NBT, ChatFormatting.GOLD))
                    .append(Component.literal("  "))
                    .append(saveFormatButton(name, SchematicExportFormat.LITEMATIC, ChatFormatting.LIGHT_PURPLE)), false);
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private static MutableComponent saveFormatButton(String name, SchematicExportFormat format,
                                                       ChatFormatting color) {
        String command = "//buildedit save " + name + " " + format.commandName();
        return Component.literal("[" + format.displayName() + "]").withStyle(style -> style
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal("Export the current WorldEdit Pos1/Pos2 selection with " + command))));
    }

    private int startSelectionExport(CommandContext<CommandSourceStack> context, boolean overwrite) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String name = StringArgumentType.getString(context, "name");
            SchematicExportFormat format = SchematicExportFormat.parse(
                    StringArgumentType.getString(context, "format"));
            int volume = PrivateSchematicSaveService.INSTANCE.startSelectionExport(player, name, format, overwrite);
            success(context.getSource(), "Export started: " + name + format.extension() + " as "
                    + format.displayName() + " (" + volume + " positions). Use //buildedit status or //buildedit cancel.");
            return volume;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int forest(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            Identifier biomeId = IdentifierArgument.getId(context, "biome");
            ForestPlan plan = forests.preview(player, biomeId, randomSeed(context));
            forestPreviewMessage(context.getSource(), plan);
            return plan.schematic().blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int forestFromCurrentBiome(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            Identifier biomeId = forests.biomeAtPlayer(player);
            success(context.getSource(), "Detected current biome: " + biomeId + ". Generating matching vegetation.");
            ForestPlan plan = forests.preview(player, biomeId, randomSeed(context));
            forestPreviewMessage(context.getSource(), plan);
            return plan.schematic().blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int regenerateForest(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            ForestPlan plan = forests.regenerate(player, randomSeed(context));
            forestPreviewMessage(context.getSource(), plan);
            return plan.schematic().blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int openRoadSettings(CommandContext<CommandSourceStack> context) {
        return openRoadSettings(context, IdentifierArgument.getId(context, "roadBlock"));
    }

    private int openDefaultRoadSettings(CommandContext<CommandSourceStack> context) {
        return openRoadSettings(context, BuiltInRegistries.BLOCK.getKey(net.minecraft.world.level.block.Blocks.CONCRETE.gray()));
    }

    private int openRoadSettings(CommandContext<CommandSourceStack> context, Identifier roadBlock) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            roads.validateRoadBlock(roadBlock);
            BuildEditNetworking.openRoadSettings(player, roadBlock, randomSeed(context));
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int showPlacementMode(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            PlacementMode mode = scheduler.modeFor(player);
            success(context.getSource(), "WorldEdit execution mode: " + mode.displayName());
            if (mode == PlacementMode.FLOOR_BY_FLOOR) {
                showFloorByFloorSummary(context.getSource(), player);
            }
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int setPlacementMode(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            PlacementMode mode = PlacementMode.parse(StringArgumentType.getString(context, "mode"));
            scheduler.setMode(player, mode);
            success(context.getSource(), "WorldEdit execution mode set to " + mode.displayName() + ".");
            if (mode == PlacementMode.FLOOR_BY_FLOOR) {
                showFloorByFloorSummary(context.getSource(), player);
            }
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int setPlacementModeWithFloorHeight(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            PlacementMode mode = PlacementMode.parse(StringArgumentType.getString(context, "mode"));
            if (mode != PlacementMode.FLOOR_BY_FLOOR) {
                throw new BuildEditException("Floor height can only be set for Floor by Floor mode.");
            }
            int floorHeight = IntegerArgumentType.getInteger(context, "floorHeight");
            scheduler.setMode(player, mode);
            scheduler.setFloorHeight(player, floorHeight);
            success(context.getSource(), "WorldEdit execution mode set to Floor by Floor.");
            showFloorByFloorSummary(context.getSource(), player);
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private void showFloorByFloorSummary(CommandSourceStack source, ServerPlayer player) {
        SchematicPreview preview = previews.get(player).orElse(null);
        if (preview == null) {
            success(source, "Floor by Floor floor height: " + scheduler.floorHeightFor(player)
                    + " blocks. Load a preview to see the resulting floor count.");
        } else {
            success(source, scheduler.floorByFloorSummary(player, preview));
        }
    }

    private static void forestPreviewMessage(CommandSourceStack source, ForestPlan plan) {
        if (plan.usableTreeFeatures() == 0 && plan.usablePlantFeatures() == 0) {
            success(source, "Biome " + plan.biomeId()
                    + " exposes no supported safe vegetation features; created a no-change preview.");
        } else if (plan.usableTreeFeatures() == 0) {
            success(source, "Biome " + plan.biomeId() + " contains no supported tree features; generated biome vegetation only.");
        }
        success(source, "Forest Preview - biome " + plan.biomeId() + ", seed " + plan.seed()
                + ", area " + plan.selection().surfaceArea() + " blocks2, trees " + plan.treeCount()
                + ", plants " + plan.plantCount() + ", generated " + plan.schematic().blocks().size()
                + " blocks. Use //buildedit confirm to start.");
    }

    private int confirm(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            SchematicPreview preview = previews.get(player)
                    .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
            com.smartstreamlabs.buildedit.BuildEdit.startPlacement(player, preview.id());
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int materials(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            SchematicPreview preview = previews.get(player).orElseThrow(() -> new BuildEditException(
                    "No schematic is selected. Load a BuildEdit preview first."));
            BuildEdit.MATERIALS.open(player, preview.schematic());
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int styleSwap(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            requirePreviewAxe(player);
            com.smartstreamlabs.buildedit.BuildEdit.STYLE_SWAPS.open(player);
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int cancel(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            if (PrivateSchematicSaveService.INSTANCE.cancelExport(player)) {
                success(context.getSource(), "Active schematic export cancelled. No partial file will be kept.");
                return 1;
            }
            if (scheduler.stopWorldEditOperation(player)) {
                success(context.getSource(), "WorldEdit performance operation cancelled. Already applied changes remain; use WorldEdit //undo to restore them.");
                return 1;
            }
            rivers.cancel(player);
            boolean cancelledPreview = previews.cancel(player);
            if (cancelledPreview) {
                return 1;
            }
            boolean wasClearJob = scheduler.clearJobFor(player).isPresent();
            boolean wasCountJob = scheduler.countJobFor(player).isPresent();
            boolean cancelledBuild = scheduler.cancel(player);
            if (cancelledBuild) {
                success(context.getSource(), wasClearJob
                        ? "Active clearblocks job cancelled."
                        : wasCountJob
                        ? "Active block count cancelled."
                        : "Active build cancelled. Partial undo history was saved.");
                return 1;
            }
            throw new BuildEditException("There is no active preview or build to cancel.");
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int stop(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            if (PrivateSchematicSaveService.INSTANCE.cancelExport(player)) {
                success(context.getSource(), "Active schematic export stopped. No partial file will be kept.");
                return 1;
            }
            if (scheduler.stopWorldEditOperation(player)) {
                success(context.getSource(), "WorldEdit performance operation stopped. Already applied changes remain; use WorldEdit //undo to restore them.");
                return 1;
            }
            if (!scheduler.cancel(player)) {
                throw new BuildEditException("You do not have an active placement operation to stop.");
            }
            success(context.getSource(), "Operation stopped. Already applied changes remain; use //buildedit undo to restore them.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int pause(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            scheduler.pause(player);
            success(context.getSource(), "BuildEdit operation paused.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int resume(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            scheduler.resume(player);
            success(context.getSource(), "BuildEdit operation resumed.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int speed(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            int speed = IntegerArgumentType.getInteger(context, "blocksPerTick");
            if (scheduler.isBusy(player)) {
                int changed = scheduler.speed(player, speed);
                success(context.getSource(), "Speed set to " + speed + " blocks/tick for " + changed
                        + (changed == 1 ? " active operation." : " active placements.")
                        + " This speed is applied directly without adaptive throttling.");
            } else {
                previews.speed(player, speed);
                success(context.getSource(), "Preview build speed set to " + speed + " blocks/tick.");
            }
            return speed;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int status(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String exportStatus = PrivateSchematicSaveService.INSTANCE.exportStatus(player);
            if (exportStatus != null) {
                success(context.getSource(), "Schematic export: " + exportStatus + ".");
                return 1;
            }
            String schedulerStatus = scheduler.status(player);
            if (schedulerStatus != null) {
                success(context.getSource(), schedulerStatus);
                return 1;
            }
            SchematicPreview preview = previews.get(player).orElse(null);
            if (preview == null) {
                success(context.getSource(), "No active operation. WorldEdit execution mode: "
                        + scheduler.modeFor(player).displayName());
                return 1;
            }
            success(context.getSource(), "Preview: " + preview.schematic().name()
                    + " at " + formatPos(preview.anchor())
                    + ", rotation " + preview.transform().rotation()
                    + ", style " + preview.mode().serializedName()
                    + ", mirrorX=" + preview.transform().mirrorX()
                    + ", mirrorZ=" + preview.transform().mirrorZ()
                    + ", carve=" + (preview.placeAir() ? "on" : "off")
                    + ", speed " + preview.speed() + " blocks/tick.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int previewMode(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            PreviewMode mode = PreviewMode.parse(StringArgumentType.getString(context, "mode"));
            SchematicPreview preview = previews.previewMode(player, mode);
            success(context.getSource(), "Preview mode set to " + preview.mode().serializedName() + ".");
            return 1;
        } catch (IllegalArgumentException exception) {
            return fail(context.getSource(), new BuildEditException("Preview mode must be simple."));
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int previewStyle(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            PreviewMode mode = PreviewMode.parse(StringArgumentType.getString(context, "style"));
            SchematicPreview preview = previews.previewMode(player, mode);
            success(context.getSource(), "Preview style set to " + preview.mode().serializedName() + ".");
            return 1;
        } catch (IllegalArgumentException exception) {
            return fail(context.getSource(), new BuildEditException("Preview style must be simple."));
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int clearBlocks(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            List<BlockPos> positions = selectedWorldEditBlocks(player);
            ClearBlocksJob job = scheduler.startClearBlocks(player, positions);
            success(context.getSource(), "Clearblocks queued for " + job.totalPositions()
                    + " selected positions. Blocks will drop at your feet.");
            return job.totalPositions();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int countNear(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            int radius = IntegerArgumentType.getInteger(context, "radius");
            Identifier blockId = IdentifierArgument.getId(context, "block");
            scheduler.startCountNear(player, blockId, radius);
            success(context.getSource(), "Counting " + blockId + " within radius " + radius
                    + ". Only loaded chunks are scanned; use //buildedit status to check progress.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int collapse(CommandContext<CommandSourceStack> context, Integer radius, boolean selectionOnly,
                         boolean confirmed, String directionName, BlockPos configuredOrigin) {
        try {
            if (!confirmed) {
                return dangerousWarning(context.getSource(), "COLLAPSE",
                        "This removes the selected structure, moves debris and can affect the surrounding fall area. "
                                + "Make a backup, verify the selection, then repeat this command with confirm at the end.");
            }
            ServerPlayer player = context.getSource().getPlayerOrException();
            List<BlockPos> positions;
            if (radius != null) positions = collapseRadius(player, radius);
            else {
                try { positions = selectedWorldEditBlocksForCollapse(player); }
                catch (BuildEditException error) {
                    if (selectionOnly || !error.getMessage().startsWith("Set a WorldEdit selection")) {
                        throw error;
                    }
                    positions = collapseRadius(player, 10);
                }
            }
            if (positions.size() > 5_000 && !confirmed) {
                throw new BuildEditException("Collapse affects " + positions.size()
                        + " positions. Repeat the command with 'confirm' at the end.");
            }
            com.smartstreamlabs.buildedit.build.CollapseDirection direction;
            try {
                direction = com.smartstreamlabs.buildedit.build.CollapseDirection.parse(directionName);
            } catch (IllegalArgumentException exception) {
                throw new BuildEditException("Direction must be radial, down, up, north, south, west or east.");
            }
            BlockPos origin = configuredOrigin == null ? player.blockPosition() : configuredOrigin;
            CollapseJob job = scheduler.startCollapse(player, positions, origin, direction);
            success(context.getSource(), "Collapse queued for " + job.totalPositions() + " positions from "
                    + origin.getX() + " " + origin.getY() + " " + origin.getZ() + " toward "
                    + direction.name().toLowerCase(java.util.Locale.ROOT) + ".");
            return job.totalPositions();
        } catch (Exception exception) { return fail(context.getSource(), exception); }
    }

    private int collapseMode(CommandContext<CommandSourceStack> context, boolean topple,
                             String directionName, boolean confirmed) {
        try {
            if (!confirmed) {
                return dangerousWarning(context.getSource(), "COLLAPSE",
                        "This removes the selected structure, moves debris and can affect the surrounding fall area. "
                                + "Make a backup, verify the selection, then repeat this command with confirm at the end.");
            }
            ServerPlayer player = context.getSource().getPlayerOrException();
            List<BlockPos> positions = selectedWorldEditBlocksForCollapse(player);
            if (positions.size() > 5_000 && !confirmed) {
                String mode = topple ? "Topple " + directionName : "Collapse Down";
                throw new BuildEditException(mode + " affects " + positions.size()
                        + " positions. Estimated fall area extends beyond the selection; repeat with 'confirm'.");
            }
            com.smartstreamlabs.buildedit.build.CollapseDirection direction;
            try { direction = com.smartstreamlabs.buildedit.build.CollapseDirection.parse(directionName); }
            catch (IllegalArgumentException exception) {
                throw new BuildEditException("Topple direction must be north, east, south or west.");
            }
            CollapseMode mode = topple ? CollapseMode.TOPPLE : CollapseMode.DOWN;
            if (topple && !direction.isHorizontal()) {
                throw new BuildEditException("Topple direction must be north, east, south or west.");
            }
            CollapseJob job = scheduler.startCollapse(player, positions, player.blockPosition(), direction, mode);
            success(context.getSource(), (topple ? "Topple " + directionName : "Collapse Down") + " queued for "
                    + job.totalPositions() + " positions. The fall area is an estimate because impact fracture can spread debris.");
            return job.totalPositions();
        } catch (Exception exception) { return fail(context.getSource(), exception); }
    }

    private static List<BlockPos> collapseRadius(ServerPlayer player, int radius) throws BuildEditException {
        BlockPos center = player.blockPosition();
        int minY = Math.max(player.level().getMinY(), center.getY() - Math.max(4, radius / 2));
        int maxY = Math.min(player.level().getMaxY() - 1, center.getY() + Math.max(4, radius / 2));
        List<BlockPos> result = new ArrayList<>();
        long squared = (long) radius * radius;
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            if ((long) x * x + (long) z * z > squared) continue;
            for (int y = minY; y <= maxY; y++) result.add(new BlockPos(center.getX() + x, y, center.getZ() + z));
        }
        return result;
    }

    private int undo(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            UndoRecord record = scheduler.undo(player);
            success(context.getSource(), "Undo Last started for " + record.schematicName()
                    + " (" + record.blocks().size() + " blocks).");
            return record.blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int resetBiome(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            UndoRecord record = scheduler.resetBiome(player);
            success(context.getSource(), "Biome reset started for " + record.schematicName()
                    + " (" + record.biomeData().quartCount() + " biome quart cells)." );
            return record.biomeData().quartCount();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int undoPlayer(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer requester = context.getSource().getPlayerOrException();
            ServerPlayer target = EntityArgument.getPlayer(context, "player");
            UndoRecord record = scheduler.undo(requester, target);
            success(context.getSource(), "Undo Last started for " + target.getGameProfile().name()
                    + ": " + record.schematicName() + " (" + record.blocks().size() + " blocks).");
            return record.blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private static void success(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal("BuildEdit: " + message).withStyle(ChatFormatting.GREEN), false);
    }

    private static int dangerousWarning(CommandSourceStack source, String feature, String message) {
        source.sendFailure(Component.literal("BuildEdit DANGER - " + feature + ": " + message)
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        return 0;
    }

    private static int fail(CommandSourceStack source, Exception exception) {
        source.sendFailure(Component.literal("BuildEdit: " + exception.getMessage()).withStyle(ChatFormatting.RED));
        return 0;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void requirePreviewAxe(ServerPlayer player) throws BuildEditException {
        if (!BuildEditItems.isHeldBy(player)) {
            throw new BuildEditException("Hold an axe to use a preview.");
        }
    }

    private static List<BlockPos> selectedWorldEditBlocks(ServerPlayer player) throws BuildEditException {
        return selectedWorldEditBlocks(player, true);
    }

    private static List<BlockPos> selectedWorldEditBlocksForCollapse(ServerPlayer player) throws BuildEditException {
        return selectedWorldEditBlocks(player, false);
    }

    private static List<BlockPos> selectedWorldEditBlocks(ServerPlayer player, boolean enforceSchematicLimit)
            throws BuildEditException {
        try {
            LocalSession session = WorldEdit.getInstance()
                    .getSessionManager()
                    .get(NeoForgeAdapter.get().fromNativePlayer(player));
            Region region = session.getSelection(NeoForgeAdapter.get().fromNativeWorld(player.level()));
            long volume = region.getVolume();
            if (enforceSchematicLimit && volume > BuildEditConfig.maxSchematicSize()) {
                throw new BuildEditException("Selection volume " + volume
                        + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
            }
            if (volume > Integer.MAX_VALUE) {
                throw new BuildEditException("Selection is too large to process in one collapse job.");
            }

            List<BlockPos> positions = new ArrayList<>((int) Math.min(65_536L, volume));
            for (BlockVector3 position : region) {
                positions.add(new BlockPos(position.getX(), position.getY(), position.getZ()));
            }
            return positions;
        } catch (IncompleteRegionException exception) {
            throw new BuildEditException("Set a WorldEdit selection first with //pos1 and //pos2.", exception);
        }
    }

    private static long randomSeed(CommandContext<CommandSourceStack> context) {
        return context.getSource().getLevel().getRandom().nextLong();
    }
}

