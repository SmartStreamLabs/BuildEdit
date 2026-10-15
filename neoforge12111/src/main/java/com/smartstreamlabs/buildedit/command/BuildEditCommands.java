package com.smartstreamlabs.buildedit.command;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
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
import com.smartstreamlabs.buildedit.build.BuildJob;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.build.ClearBlocksJob;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.PreviewMode;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.undo.UndoRecord;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.terrain.ProceduralTerrainGenerator;
import com.smartstreamlabs.buildedit.terrain.TerrainSettings;
import com.smartstreamlabs.buildedit.terrain.TerrainType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.List;

public final class BuildEditCommands {
    private final BuildPreviewManager previews;
    private final BuildScheduler scheduler;

    public BuildEditCommands(BuildPreviewManager previews, BuildScheduler scheduler) {
        this.previews = previews;
        this.scheduler = scheduler;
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
        dispatcher.register(Commands.literal("buildedit")
                .requires(this::canUse)
                .then(Commands.literal("preview")
                        .then(Commands.argument("schematicName", StringArgumentType.greedyString())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        previews.listSchematicNames(context.getSource().getPlayerOrException()), builder))
                                .executes(this::preview)))
                .then(Commands.literal("move")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(this::move)))
                .then(terrainCommand(TerrainType.MOUNTAIN))
                .then(terrainCommand(TerrainType.CAVE))
                .then(terrainCommand(TerrainType.CLIFF))
                .then(terrainCommand(TerrainType.CRATER))
                .then(terrainCommand(TerrainType.VOLCANO))
                .then(terrainCommand(TerrainType.ISLAND))
                .then(terrainCommand(TerrainType.CANYON))
                .then(terrainCommand(TerrainType.RIVER))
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
                .then(Commands.literal("confirm").executes(this::confirm))
                .then(Commands.literal("cancel").executes(this::cancel))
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
                .then(Commands.literal("status").executes(this::status))
                .then(Commands.literal("undo")
                        .executes(this::undo)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(this::undoPlayer))));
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

    private boolean canUse(CommandSourceStack source) {
        return !BuildEditConfig.operatorOnly()
                || source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private int preview(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            SchematicPreview preview = previews.create(player, StringArgumentType.getString(context, "schematicName"));
            success(context.getSource(), "Preview loaded: " + preview.schematic().name()
                    + " (" + preview.schematic().blocks().size() + " blocks). Use /buildedit confirm to start.");
            return preview.schematic().blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int move(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            BlockPos anchor = BlockPosArgument.getLoadedBlockPos(context, "pos");
            previews.move(player, anchor);
            success(context.getSource(), "Preview moved to " + formatPos(anchor) + ".");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int rotate(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            int degrees = IntegerArgumentType.getInteger(context, "degrees");
            SchematicPreview preview = previews.rotate(player, degrees);
            success(context.getSource(), "Preview rotation is now " + preview.transform().rotation() + " degrees.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int mirror(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String axis = StringArgumentType.getString(context, "axis");
            previews.mirror(player, axis);
            success(context.getSource(), "Preview mirrored on " + axis.toLowerCase() + " axis.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int scale(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            int percent = IntegerArgumentType.getInteger(context, "percent");
            SchematicPreview preview = previews.scale(player, percent);
            success(context.getSource(), "Preview scaled to " + percent + "% ("
                    + preview.schematic().size().x() + " x "
                    + preview.schematic().size().y() + " x "
                    + preview.schematic().size().z() + ").");
            return percent;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int terrain(CommandContext<CommandSourceStack> context, TerrainType type, String preset,
                        int width, int height, int depth, long seed) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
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

    private int confirm(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            if (scheduler.isBusy(player)) {
                throw new BuildEditException("Please wait - a BuildEdit job is still running.");
            }
            SchematicPreview preview = previews.get(player)
                    .orElseThrow(() -> new BuildEditException("You do not have an active preview."));
            BuildJob job = scheduler.start(player, preview);
            previews.confirm(player);
            success(context.getSource(), "Build confirmed: " + preview.schematic().name()
                    + " at " + formatPos(preview.anchor()) + " with " + job.speed() + " blocks/tick.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int cancel(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            boolean cancelledPreview = previews.cancel(player);
            boolean wasClearJob = scheduler.clearJobFor(player).isPresent();
            boolean cancelledBuild = scheduler.cancel(player);
            if (cancelledBuild) {
                success(context.getSource(), wasClearJob
                        ? "Active clearblocks job cancelled."
                        : "Active build cancelled. Partial undo history was saved.");
                return 1;
            }
            if (cancelledPreview) {
                return 1;
            }
            throw new BuildEditException("There is no active preview or build to cancel.");
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int pause(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            boolean clearJob = scheduler.clearJobFor(player).isPresent();
            scheduler.pause(player);
            success(context.getSource(), clearJob ? "BuildEdit clearblocks paused." : "BuildEdit build paused.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int resume(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            boolean clearJob = scheduler.clearJobFor(player).isPresent();
            scheduler.resume(player);
            success(context.getSource(), clearJob ? "BuildEdit clearblocks resumed." : "BuildEdit build resumed.");
            return 1;
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private int speed(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer player = context.getSource().getPlayerOrException();
            int speed = IntegerArgumentType.getInteger(context, "blocksPerTick");
            if (scheduler.jobFor(player).isPresent()) {
                scheduler.speed(player, speed);
                success(context.getSource(), "Active build speed set to " + speed + " blocks/tick.");
            } else if (scheduler.clearJobFor(player).isPresent()) {
                scheduler.speed(player, speed);
                success(context.getSource(), "Active clearblocks speed set to " + speed + " blocks/tick.");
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
            String schedulerStatus = scheduler.status(player);
            if (schedulerStatus != null) {
                success(context.getSource(), schedulerStatus);
                return 1;
            }
            SchematicPreview preview = previews.get(player)
                    .orElseThrow(() -> new BuildEditException("No active preview, build, or undo."));
            success(context.getSource(), "Preview: " + preview.schematic().name()
                    + " at " + formatPos(preview.anchor())
                    + ", rotation " + preview.transform().rotation()
                    + ", style " + preview.mode().serializedName()
                    + ", mirrorX=" + preview.transform().mirrorX()
                    + ", mirrorZ=" + preview.transform().mirrorZ()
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

    private int undoPlayer(CommandContext<CommandSourceStack> context) {
        try {
            ServerPlayer requester = context.getSource().getPlayerOrException();
            ServerPlayer target = EntityArgument.getPlayer(context, "player");
            UndoRecord record = scheduler.undo(requester, target);
            success(context.getSource(), "Undo Last started for " + target.getPlainTextName()
                    + ": " + record.schematicName() + " (" + record.blocks().size() + " blocks).");
            return record.blocks().size();
        } catch (Exception exception) {
            return fail(context.getSource(), exception);
        }
    }

    private static void success(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal("BuildEdit: " + message).withStyle(ChatFormatting.GREEN), false);
    }

    private static int fail(CommandSourceStack source, Exception exception) {
        source.sendFailure(Component.literal("BuildEdit: " + exception.getMessage()).withStyle(ChatFormatting.RED));
        return 0;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static List<BlockPos> selectedWorldEditBlocks(ServerPlayer player) throws BuildEditException {
        try {
            LocalSession session = WorldEdit.getInstance()
                    .getSessionManager()
                    .get(NeoForgeAdapter.adaptPlayer(player));
            Region region = session.getSelection(NeoForgeAdapter.adapt(player.level()));
            long volume = region.getVolume();
            if (volume > BuildEditConfig.maxSchematicSize()) {
                throw new BuildEditException("Selection volume " + volume
                        + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
            }

            List<BlockPos> positions = new ArrayList<>((int) Math.min(Integer.MAX_VALUE, volume));
            for (BlockVector3 position : region) {
                positions.add(new BlockPos(position.x(), position.y(), position.z()));
            }
            return positions;
        } catch (IncompleteRegionException exception) {
            throw new BuildEditException("Set a WorldEdit selection first with //pos1 and //pos2.", exception);
        }
    }

    private static long randomSeed(CommandContext<CommandSourceStack> context) {
        return context.getSource().getLevel().random.nextLong();
    }
}
