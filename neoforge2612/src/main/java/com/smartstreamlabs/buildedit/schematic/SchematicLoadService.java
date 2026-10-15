package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.item.BuildEditItems;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.SchematicMissingBlocksPayload;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Asynchronous, server-authoritative gate in front of normal file-backed previews. */
public final class SchematicLoadService {
    private final BuildPreviewManager previews;
    private final SchematicParser parser = new SchematicParser();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "BuildEdit schematic validation");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<UUID, UUID> activeRequests = new ConcurrentHashMap<>();
    private final Map<UUID, PendingDecision> pending = new ConcurrentHashMap<>();

    public SchematicLoadService(BuildPreviewManager previews) {
        this.previews = previews;
    }

    public void begin(ServerPlayer player, String requestedName) throws BuildEditException {
        UUID owner = player.getUUID();
        if (activeRequests.containsKey(owner)) {
            throw new BuildEditException("A schematic validation is already running.");
        }
        UUID requestId = UUID.randomUUID();
        pending.remove(owner);
        activeRequests.put(owner, requestId);
        player.sendSystemMessage(Component.literal("BuildEdit: checking schematic before loading...")
                .withStyle(ChatFormatting.AQUA), false);
        worker.execute(() -> inspect(player, requestedName, requestId, null));
    }

    public void choose(ServerPlayer player, UUID requestId, boolean deleteBlocks) {
        PendingDecision decision = pending.remove(player.getUUID());
        if (decision == null || !decision.requestId().equals(requestId)) {
            player.sendSystemMessage(Component.literal("BuildEdit: this schematic decision is no longer active.")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }
        if (!hasPermission(player) || !BuildEditItems.isHeldBy(player)) {
            reject(player, decision, "Permission or held axe changed; loading was cancelled.");
            return;
        }
        if (!deleteBlocks) {
            reject(player, decision, "Load cancelled. Install the required mods and try again.");
            return;
        }
        if (activeRequests.putIfAbsent(player.getUUID(), requestId) != null) {
            reject(player, decision, "Another schematic validation is already running.");
            return;
        }
        player.sendSystemMessage(Component.literal("BuildEdit: verifying the unchanged schematic before loading...")
                .withStyle(ChatFormatting.AQUA), false);
        worker.execute(() -> inspect(player, decision.requestedName(), requestId, decision));
    }

    private void inspect(ServerPlayer originalPlayer, String requestedName, UUID requestId,
                         PendingDecision expected) {
        try {
            SchematicInspection inspection = parser.inspect(originalPlayer, requestedName);
            String signature = signature(inspection);
            originalPlayer.level().getServer().execute(() -> complete(originalPlayer.level().getServer(), originalPlayer.getUUID(), requestedName, requestId,
                    inspection, signature, expected));
        } catch (Exception exception) {
            originalPlayer.level().getServer().execute(() -> fail(originalPlayer.level().getServer(), originalPlayer.getUUID(), requestId, exception));
        }
    }

    private void complete(MinecraftServer server, UUID owner, String requestedName, UUID requestId, SchematicInspection inspection,
                          String signature, PendingDecision expected) {
        if (!requestId.equals(activeRequests.remove(owner))) return;
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        if (player == null) return;
        if (!hasPermission(player) || !BuildEditItems.isHeldBy(player)) {
            player.sendSystemMessage(Component.literal("BuildEdit: loading cancelled because permission or held axe changed.")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }

        if (expected != null) {
            if (!expected.signature().equals(signature) || !expected.missingBlocks().equals(inspection.missingBlocks())) {
                player.sendSystemMessage(Component.literal("BuildEdit: the schematic changed after the warning. Run preview again.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            if (inspection.data().blocks().isEmpty()) {
                player.sendSystemMessage(Component.literal("BuildEdit: loading cancelled; deleting the missing positions leaves no blocks to preview.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            createPreview(player, inspection.data(), inspection.missingPositionCount());
            return;
        }

        if (inspection.hasMissingBlocks()) {
            PendingDecision decision = new PendingDecision(requestId, requestedName, signature,
                    inspection.missingBlocks());
            pending.put(owner, decision);
            BuildEditNetworking.sendMissingBlocks(player, new SchematicMissingBlocksPayload(requestId,
                    inspection.data().name(), inspection.missingBlocks().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(entry -> new SchematicMissingBlocksPayload.Entry(entry.getKey(), entry.getValue()))
                    .toList()));
            return;
        }
        createPreview(player, inspection.data(), 0);
    }

    private void createPreview(ServerPlayer player, SchematicData data, long skipped) {
        SchematicPreview preview = previews.create(player, data);
        String suffix = skipped == 0 ? "" : "; skipped " + skipped + " unavailable positions without placing air";
        player.sendSystemMessage(Component.literal("BuildEdit: Preview loaded: " + data.name() + " ("
                + preview.schematic().blocks().size() + " blocks" + suffix + "). Use //buildedit confirm to start.")
                .withStyle(ChatFormatting.GREEN), false);
    }

    private void fail(MinecraftServer server, UUID owner, UUID requestId, Exception exception) {
        if (!requestId.equals(activeRequests.remove(owner))) return;
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        if (player == null) return;
        String message = exception.getMessage() == null ? "Schematic validation failed." : exception.getMessage();
        player.sendSystemMessage(Component.literal("BuildEdit: schematic rejected — " + message)
                .withStyle(ChatFormatting.RED), false);
        BuildEdit.LOGGER.warn("BuildEdit rejected schematic before preview for {}: {}", owner, message, exception);
    }

    private void reject(ServerPlayer player, PendingDecision decision, String reason) {
        String ids = decision.missingBlocks().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .limit(12).map(entry -> entry.getKey() + " (" + entry.getValue() + ")")
                .reduce((a, b) -> a + ", " + b).orElse("unknown");
        player.sendSystemMessage(Component.literal("BuildEdit: " + reason + " Missing mod blocks: " + ids)
                .withStyle(ChatFormatting.YELLOW), false);
    }

    private static boolean hasPermission(ServerPlayer player) {
        return !BuildEditConfig.operatorOnly() || player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private static String signature(SchematicInspection inspection) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        update(digest, inspection.data().name());
        update(digest, inspection.data().size().toString());
        for (SchematicBlock block : inspection.data().blocks()) {
            update(digest, block.x() + "," + block.y() + "," + block.z());
            update(digest, BuiltInRegistries.BLOCK.getKey(block.state().getBlock()).toString());
            update(digest, block.state().toString());
            if (block.blockEntityTag() != null) update(digest, block.blockEntityTag().toString());
        }
        inspection.missingBlocks().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> update(digest, entry.getKey() + "=" + entry.getValue()));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void update(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID owner = event.getEntity().getUUID();
        activeRequests.remove(owner);
        pending.remove(owner);
    }

    private record PendingDecision(UUID requestId, String requestedName, String signature,
                                   Map<String, Long> missingBlocks) {
        private PendingDecision {
            missingBlocks = Map.copyOf(missingBlocks);
        }
    }
}
