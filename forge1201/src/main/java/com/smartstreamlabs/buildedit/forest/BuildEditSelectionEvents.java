package com.smartstreamlabs.buildedit.forest;

import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.worldedit.WorldEditSelectionBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Consumes only clicks from BuildEdit's dedicated axe and updates the shared server-side selection. */
public final class BuildEditSelectionEvents {
    private final ForestService forests;

    public BuildEditSelectionEvents(ForestService forests) {
        this.forests = forests;
    }

    @SubscribeEvent
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!isSelectionAxe(event.getItemStack())) {
            return;
        }
        // Do not cancel on the client: that would prevent its click packet reaching the authoritative server.
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        event.setCanceled(true);
        updateSelection(player, event.getPos(), true);
    }

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!isSelectionAxe(event.getItemStack())) {
            return;
        }
        // The server consumes the interaction after receiving it, preventing the clicked block from activating.
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        updateSelection(player, event.getPos(), false);
    }

    private void updateSelection(ServerPlayer player, BlockPos position, boolean first) {
        if (first) {
            forests.setPos1(player, position);
        } else {
            forests.setPos2(player, position);
        }
        WorldEditSelectionBridge.select(player, position, first);
        BuildEditNetworking.sendSelectionMarkers(player, forests.pos1(player).orElse(null), forests.pos2(player).orElse(null));
        player.displayClientMessage(Component.literal("BuildEdit \u00bb Pos" + (first ? "1" : "2") + ": "
                        + format(position)).withStyle(ChatFormatting.AQUA), false);
        forests.selection(player).ifPresent(selection -> player.displayClientMessage(
                Component.literal("BuildEdit \u00bb Selection: " + selection.width() + " x "
                                + selection.height() + " x " + selection.depth())
                        .withStyle(ChatFormatting.AQUA), false));
    }

    private static boolean isSelectionAxe(ItemStack stack) {
        return BuildEditItems.isSelectionAxe(stack);
    }

    private static String format(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }
}
