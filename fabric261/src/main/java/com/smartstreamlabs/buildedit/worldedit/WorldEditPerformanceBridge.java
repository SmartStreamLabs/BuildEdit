package com.smartstreamlabs.buildedit.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.event.platform.CommandEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.fabric.FabricAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.smartstreamlabs.buildedit.build.BuildScheduler;
import com.smartstreamlabs.buildedit.build.PlacementMode;
import com.smartstreamlabs.buildedit.build.WorldEditPerformanceJob;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Limits this integration to the WorldEdit command nodes explicitly supported in V1.
 * WorldEdit keeps command parsing, selection handling, and ChangeSet ownership; this
 * bridge only swaps the final world-writing extent for a tick-driven queue.
 */
public final class WorldEditPerformanceBridge {
    private static final long PENDING_OPERATION_TIMEOUT_NANOS = 2_000_000_000L;

    private final BuildScheduler scheduler;
    private final Map<UUID, PendingOperation> pendingOperations = new HashMap<>();

    public WorldEditPerformanceBridge(BuildScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Subscribe
    public void onWorldEditCommand(CommandEvent event) {
        if (event.isCancelled()) {
            return;
        }
        ServerPlayer player = FabricPlayerLookup.get(event.getActor().getUniqueId());
        if (player == null) return;
        if (scheduler.shouldBlockWorldEditCommand(player, event.getArguments())) {
            event.setCancelled(true);
            return;
        }
        OperationKind kind = supportedOperation(event.getArguments());
        if (kind == null || scheduler.modeFor(player) != PlacementMode.PERFORMANCE) {
            return;
        }

        if (scheduler.isBusy(player)) {
            event.setCancelled(true);
            player.sendSystemMessage(Component.literal("BuildEdit: Finish or stop the active performance operation first.")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }

        pendingOperations.put(player.getUUID(), new PendingOperation(player, kind,
                System.nanoTime() + PENDING_OPERATION_TIMEOUT_NANOS));
    }

    @Subscribe
    public void onEditSession(EditSessionEvent event) {
        if (event.getStage() != EditSession.Stage.BEFORE_CHANGE || event.getActor() == null) {
            return;
        }

        PendingOperation pending = pendingOperations.remove(event.getActor().getUniqueId());
        if (pending == null || pending.expiresAtNanos() < System.nanoTime()) {
            return;
        }

        ServerLevel level;
        try {
            net.minecraft.world.level.Level adapted = FabricAdapter.get().toNativeWorld(event.getWorld());
            if (!(adapted instanceof ServerLevel serverLevel)) throw new IllegalStateException("Not a server world");
            level = serverLevel;
        } catch (Exception exception) {
            pending.player().sendSystemMessage(Component.literal("BuildEdit: Could not enable WorldEdit performance mode; WorldEdit will run normally.")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }

        WorldEditPerformanceJob job;
        try {
            job = scheduler.beginWorldEditOperation(pending.player(), pending.kind().displayName());
        } catch (IllegalStateException exception) {
            pending.player().sendSystemMessage(Component.literal("BuildEdit: " + exception.getMessage()
                    + " WorldEdit will run normally.").withStyle(ChatFormatting.RED), false);
            return;
        }

        event.setExtent(new WorldEditPerformanceExtent(event.getExtent(), job));
    }

    public void tick(net.minecraft.server.MinecraftServer server) {
        if (pendingOperations.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        pendingOperations.entrySet().removeIf(entry -> entry.getValue().expiresAtNanos() < now);
    }

    private static OperationKind supportedOperation(String command) {
        String normalized = command == null ? "" : command.trim();
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        if (normalized.isEmpty()) return null;
        String root = normalized.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return switch (root) {
            case "set" -> OperationKind.SET;
            case "replace" -> OperationKind.REPLACE;
            case "undo" -> OperationKind.UNDO;
            default -> null;
        };
    }

    private enum OperationKind {
        SET("//set"),
        REPLACE("//replace"),
        UNDO("//undo");

        private final String displayName;

        OperationKind(String displayName) {
            this.displayName = displayName;
        }

        private String displayName() {
            return displayName;
        }
    }

    private record PendingOperation(ServerPlayer player, OperationKind kind, long expiresAtNanos) {
    }

    private static final class WorldEditPerformanceExtent extends AbstractDelegateExtent {
        private final WorldEditPerformanceJob job;

        private WorldEditPerformanceExtent(Extent extent, WorldEditPerformanceJob job) {
            super(extent);
            this.job = job;
        }

        @Override
        public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 position, T block)
                throws WorldEditException {
            job.capture(FabricAdapter.get().toBlockPos(position), FabricAdapter.get().toNativeBlockState(block.toImmutableState()));
            return true;
        }
    }
}

