package com.smartstreamlabs.buildedit.worldedit;

import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.forge.CommandWrapper;
import com.sk89q.worldedit.forge.ForgeAdapter;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.schematic.PrivateSchematicSaveService;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Saves normal WorldEdit schematics to BuildEdit's private library and local import folder. */
public final class WorldEditSchematicSaveBridge {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onForgeCommand(CommandEvent event) {
        if (event.isCanceled() || event.getParseResults().getContext().getCommand() != CommandWrapper.FAKE_COMMAND) {
            return;
        }

        SaveRequest request = parseSaveRequest(event.getParseResults().getReader().getString());
        if (request == null) {
            return;
        }

        CommandSourceStack source = event.getParseResults().getContext().getSource();
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ignored) {
            return;
        }

        event.setCanceled(true);
        try {
            ClipboardFormat format = ClipboardFormats.findByAlias(request.formatName());
            if (format == null) {
                throw new BuildEditException("Unknown WorldEdit schematic format: " + request.formatName() + ".");
            }
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(ForgeAdapter.adaptPlayer(player));
            Clipboard clipboard = session.getClipboard().getClipboard();
            PrivateSchematicSaveService.SaveResult result = PrivateSchematicSaveService.INSTANCE.save(player, request.fileName(), format, clipboard,
                    request.allowOverwrite());
            String feedback = "BuildEdit: Saved " + result.fileName() + "; sending it to your local import folder.";
            if (result.refinedStorageDisks() > 0) {
                feedback += " " + result.refinedStorageDisks() + " Refined Storage disks, "
                        + result.storedItems() + " stored items captured.";
            }
            player.displayClientMessage(Component.literal(feedback).withStyle(ChatFormatting.GREEN), false);
            for (String warning : result.warnings()) {
                player.displayClientMessage(Component.literal("BuildEdit: " + warning).withStyle(ChatFormatting.YELLOW), false);
            }
        } catch (EmptyClipboardException exception) {
            player.displayClientMessage(Component.literal("BuildEdit: Copy a selection before saving a schematic.")
                    .withStyle(ChatFormatting.RED), false);
        } catch (BuildEditException exception) {
            player.displayClientMessage(Component.literal("BuildEdit: " + exception.getMessage())
                    .withStyle(ChatFormatting.RED), false);
        } catch (Exception exception) {
            player.displayClientMessage(Component.literal("BuildEdit: Could not save your schematic.")
                    .withStyle(ChatFormatting.RED), false);
        }
    }

    private static SaveRequest parseSaveRequest(String rawCommand) {
        String command = rawCommand == null ? "" : rawCommand.trim();
        while (command.startsWith("/")) {
            command = command.substring(1);
        }
        if (command.isEmpty()) {
            return null;
        }

        String[] tokens = command.split("\\s+");
        if (tokens.length < 3
                || !(tokens[0].equalsIgnoreCase("schem") || tokens[0].equalsIgnoreCase("schematic"))
                || !tokens[1].equalsIgnoreCase("save")) {
            return null;
        }

        boolean allowOverwrite = false;
        List<String> arguments = new ArrayList<>();
        for (int index = 2; index < tokens.length; index++) {
            String token = tokens[index];
            if (token.equalsIgnoreCase("-f")) {
                allowOverwrite = true;
            } else if (!token.startsWith("-")) {
                arguments.add(token);
            } else {
                return null;
            }
        }
        if (arguments.isEmpty() || arguments.size() > 2) {
            return null;
        }
        String format = arguments.size() == 2 ? arguments.get(1).toLowerCase(Locale.ROOT) : "sponge";
        return new SaveRequest(arguments.get(0), format, allowOverwrite);
    }

    private record SaveRequest(String fileName, String formatName, boolean allowOverwrite) {
    }
}
