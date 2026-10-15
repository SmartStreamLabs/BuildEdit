package com.smartstreamlabs.buildedit.material;

import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.MaterialListPayload;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Incrementally counts material types directly from immutable schematic data. */
public final class MaterialListService {
    private static final int BLOCKS_PER_TICK = 25_000;
    private static final int MAX_CACHED_SCHEMATICS = 32;

    private final Map<UUID, Job> jobs = new HashMap<>();
    private final IdentityHashMap<SchematicData, Result> cache = new IdentityHashMap<>();

    public void open(ServerPlayer player, SchematicData schematic) {
        Result cached = cache.get(schematic);
        if (cached != null) {
            send(player, schematic.name(), cached);
            return;
        }
        jobs.put(player.getUUID(), new Job(schematic));
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || jobs.isEmpty()) return;
        List<UUID> owners = new ArrayList<>(jobs.keySet());
        for (UUID owner : owners) {
            Job job = jobs.get(owner);
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(owner);
            if (job == null || player == null) {
                jobs.remove(owner);
                continue;
            }
            int end = Math.min(job.schematic.blocks().size(), job.cursor + BLOCKS_PER_TICK);
            while (job.cursor < end) {
                SchematicBlock schematicBlock = job.schematic.blocks().get(job.cursor++);
                if (schematicBlock.state().isAir()) continue;
                ResourceLocation id = BuiltInRegistries.BLOCK.getKey(schematicBlock.state().getBlock());
                job.counts.merge(id, 1L, Long::sum);
                job.total++;
            }
            if (job.cursor < job.schematic.blocks().size()) continue;

            Result result = new Result(job.total, job.counts.entrySet().stream()
                    .map(entry -> new MaterialListPayload.Entry(entry.getKey(), entry.getValue()))
                    .sorted(Comparator.comparingLong(MaterialListPayload.Entry::count).reversed()
                            .thenComparing(entry -> entry.blockId().toString()))
                    .toList());
            if (cache.size() >= MAX_CACHED_SCHEMATICS) cache.clear();
            cache.put(job.schematic, result);
            jobs.remove(owner);
            send(player, job.schematic.name(), result);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        jobs.remove(event.getEntity().getUUID());
    }

    private static void send(ServerPlayer player, String name, Result result) {
        BuildEditNetworking.sendMaterialList(player,
                new MaterialListPayload(name, result.total, result.entries));
    }

    private static final class Job {
        final SchematicData schematic;
        final Map<ResourceLocation, Long> counts = new HashMap<>();
        int cursor;
        long total;

        Job(SchematicData schematic) {
            this.schematic = schematic;
        }
    }

    private record Result(long total, List<MaterialListPayload.Entry> entries) {
    }
}
