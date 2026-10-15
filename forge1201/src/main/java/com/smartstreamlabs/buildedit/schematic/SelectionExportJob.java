package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

/** Incrementally snapshots a loaded selection, then writes its real target format off-thread. */
final class SelectionExportJob {
    static final int CAPTURE_PER_TICK = 4096;
    static final long HARD_MAX_VOLUME = 8_000_000L;

    private final UUID ownerId;
    private final String ownerName;
    private final ServerLevel level;
    private final BlockPos min;
    private final int width;
    private final int height;
    private final int length;
    private final int volume;
    private final String fileName;
    private final SchematicExportFormat format;
    private final Path directory;
    private final Path target;
    private final boolean overwrite;
    private final BlockState[] states;
    private final CompoundTag[] blockEntities;
    private int cursor;
    private int ticks;
    private volatile boolean cancelled;
    private CompletableFuture<Path> writer;

    SelectionExportJob(ServerPlayer player, BlockPos min, BlockPos max, String fileName,
                       SchematicExportFormat format, Path directory, boolean overwrite) throws BuildEditException {
        this.ownerId = player.getUUID();
        this.ownerName = player.getGameProfile().getName();
        this.level = player.serverLevel();
        this.min = min.immutable();
        this.width = max.getX() - min.getX() + 1;
        this.height = max.getY() - min.getY() + 1;
        this.length = max.getZ() - min.getZ() + 1;
        long requestedVolume = validateVolume(min, max);
        this.volume = (int) requestedVolume;
        this.fileName = fileName;
        this.format = format;
        this.directory = directory;
        this.target = directory.resolve(fileName).normalize();
        this.overwrite = overwrite;
        this.states = new BlockState[volume];
        this.blockEntities = new CompoundTag[volume];
    }

    static long validateVolume(BlockPos min, BlockPos max) throws BuildEditException {
        long width = (long) max.getX() - min.getX() + 1L;
        long height = (long) max.getY() - min.getY() + 1L;
        long length = (long) max.getZ() - min.getZ() + 1L;
        long requestedVolume;
        try {
            requestedVolume = Math.multiplyExact(Math.multiplyExact(width, height), length);
        } catch (ArithmeticException exception) {
            throw new BuildEditException("Selection dimensions are too large to export safely.", exception);
        }
        long heapLimit = Math.max(1L, Runtime.getRuntime().maxMemory() / 160L);
        long safeLimit = Math.min(HARD_MAX_VOLUME, heapLimit);
        if (requestedVolume <= 0 || requestedVolume > Integer.MAX_VALUE || requestedVolume > safeLimit) {
            throw new BuildEditException("Selection volume " + requestedVolume
                    + " exceeds the safe export limit " + safeLimit + ". Split the selection into smaller parts.");
        }
        return requestedVolume;
    }

    UUID ownerId() { return ownerId; }
    String fileName() { return fileName; }
    SchematicExportFormat format() { return format; }
    Path target() { return target; }
    int volume() { return volume; }
    boolean cancelled() { return cancelled; }

    void cancel() {
        cancelled = true;
        if (writer != null) writer.cancel(true);
    }

    boolean tick(ServerPlayer player) {
        ticks++;
        if (cancelled) return true;
        if (writer != null) {
            if (!writer.isDone()) {
                if (ticks % 20 == 0) player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "BuildEdit export: writing " + fileName + "...").withStyle(ChatFormatting.AQUA), true);
                return false;
            }
            return true;
        }

        int end = Math.min(volume, cursor + CAPTURE_PER_TICK);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (cursor < end) {
            int plane = width * length;
            int y = cursor / plane;
            int remainder = cursor - y * plane;
            int z = remainder / width;
            int x = remainder - z * width;
            pos.set(min.getX() + x, min.getY() + y, min.getZ() + z);
            states[cursor] = level.getBlockState(pos);
            blockEntities[cursor] = BlockEntityNbt.save(level, pos);
            cursor++;
        }
        if (ticks % 5 == 0 || cursor == volume) {
            int percent = (int) ((long) cursor * 100L / volume);
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "BuildEdit export: capturing " + fileName + "... " + percent + "%")
                    .withStyle(ChatFormatting.AQUA), true);
        }
        if (cursor == volume) {
            writer = CompletableFuture.supplyAsync(() -> {
                try {
                    return writeAtomically();
                } catch (IOException exception) {
                    throw new java.util.concurrent.CompletionException(exception);
                }
            });
        }
        return false;
    }

    Path completedPath() throws Exception {
        if (writer == null) throw new IllegalStateException("Export writer did not start.");
        return writer.get();
    }

    String status() {
        if (writer != null) return "writing " + fileName;
        return "capturing " + fileName + " (" + (cursor * 100L / volume) + "%)";
    }

    private Path writeAtomically() throws IOException {
        Path temporary = Files.createTempFile(directory, ".buildedit-export-", ".tmp");
        try {
            checkCancelled();
            CompoundTag root = switch (format) {
                case BUILDEDIT, SCHEM -> spongeTag();
                case NBT -> structureTag();
                case LITEMATIC -> litematicTag();
            };
            checkCancelled();
            NbtIo.writeCompressed(root, temporary.toFile());
            checkCancelled();
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicMoveFailed) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private CompoundTag structureTag() {
        Palette palette = palette();
        CompoundTag root = new CompoundTag();
        root.putInt("DataVersion", dataVersion());
        root.put("size", intList(width, height, length));
        root.put("palette", palette.tags());
        ListTag blocks = new ListTag();
        for (int index = 0; index < volume; index++) {
            if ((index & 0x3FFF) == 0) checkCancelled();
            CompoundTag entry = new CompoundTag();
            int[] xyz = coordinates(index);
            entry.put("pos", intList(xyz[0], xyz[1], xyz[2]));
            entry.putInt("state", palette.indices()[index]);
            CompoundTag nbt = relativeBlockEntity(blockEntities[index], xyz[0], xyz[1], xyz[2]);
            if (nbt != null) entry.put("nbt", nbt);
            blocks.add(entry);
        }
        root.put("blocks", blocks);
        root.put("entities", new ListTag());
        root.putString("author", ownerName);
        return root;
    }

    private CompoundTag spongeTag() {
        Palette palette = palette();
        CompoundTag schematic = new CompoundTag();
        schematic.putInt("Version", 3);
        schematic.putInt("DataVersion", dataVersion());
        schematic.putShort("Width", (short) width);
        schematic.putShort("Height", (short) height);
        schematic.putShort("Length", (short) length);
        schematic.putIntArray("Offset", new int[]{0, 0, 0});
        CompoundTag metadata = new CompoundTag();
        metadata.putString("Name", stripExtension(fileName));
        metadata.putString("Author", ownerName);
        schematic.put("Metadata", metadata);

        CompoundTag blocks = new CompoundTag();
        CompoundTag paletteTag = new CompoundTag();
        for (int index = 0; index < palette.states().size(); index++) {
            paletteTag.putInt(spongeStateString(palette.states().get(index)), index);
        }
        blocks.put("Palette", paletteTag);
        blocks.putInt("PaletteMax", palette.states().size());
        ByteArrayOutputStream data = new ByteArrayOutputStream(volume);
        for (int index = 0; index < volume; index++) {
            if ((index & 0x3FFF) == 0) checkCancelled();
            writeVarInt(data, palette.indices()[index]);
        }
        blocks.putByteArray("Data", data.toByteArray());
        ListTag entities = new ListTag();
        for (int index = 0; index < volume; index++) {
            if (blockEntities[index] == null) continue;
            int[] xyz = coordinates(index);
            CompoundTag dataTag = relativeBlockEntity(blockEntities[index], xyz[0], xyz[1], xyz[2]);
            CompoundTag entry = new CompoundTag();
            entry.putIntArray("Pos", xyz);
            String id = dataTag.getString("id");
            if (!id.isBlank()) entry.putString("Id", id);
            dataTag.remove("id");
            dataTag.remove("x"); dataTag.remove("y"); dataTag.remove("z");
            entry.put("Data", dataTag);
            entities.add(entry);
        }
        blocks.put("BlockEntities", entities);
        schematic.put("Blocks", blocks);
        return schematic;
    }

    private CompoundTag litematicTag() {
        Palette palette = palette();
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 6);
        root.putInt("SubVersion", 1);
        root.putInt("MinecraftDataVersion", dataVersion());
        CompoundTag metadata = new CompoundTag();
        metadata.putString("Name", stripExtension(fileName));
        metadata.putString("Author", ownerName);
        metadata.putString("Description", "Exported by BuildEdit");
        metadata.putInt("RegionCount", 1);
        metadata.putLong("TotalVolume", volume);
        long nonAir = 0;
        for (BlockState state : states) if (!state.isAir()) nonAir++;
        metadata.putLong("TotalBlocks", nonAir);
        metadata.putLong("TimeCreated", System.currentTimeMillis());
        metadata.putLong("TimeModified", System.currentTimeMillis());
        metadata.put("EnclosingSize", vector(width, height, length));
        root.put("Metadata", metadata);

        CompoundTag region = new CompoundTag();
        region.put("Position", vector(0, 0, 0));
        region.put("Size", vector(width, height, length));
        region.put("BlockStatePalette", palette.tags());
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.states().size() - 1)));
        long[] packed = new long[(int) (((long) volume * bits + 63L) / 64L)];
        long mask = (1L << bits) - 1L;
        for (int index = 0; index < volume; index++) {
            if ((index & 0x3FFF) == 0) checkCancelled();
            long value = palette.indices()[index] & mask;
            long bit = (long) index * bits;
            int word = (int) (bit >>> 6);
            int offset = (int) (bit & 63L);
            packed[word] |= value << offset;
            if (offset + bits > 64) packed[word + 1] |= value >>> (64 - offset);
        }
        region.putLongArray("BlockStates", packed);
        ListTag tileEntities = new ListTag();
        for (int index = 0; index < volume; index++) {
            if (blockEntities[index] == null) continue;
            int[] xyz = coordinates(index);
            tileEntities.add(relativeBlockEntity(blockEntities[index], xyz[0], xyz[1], xyz[2]));
        }
        region.put("TileEntities", tileEntities);
        region.put("Entities", new ListTag());
        region.put("PendingBlockTicks", new ListTag());
        region.put("PendingFluidTicks", new ListTag());
        CompoundTag regions = new CompoundTag();
        regions.put("Main", region);
        root.put("Regions", regions);
        return root;
    }

    private Palette palette() {
        Map<BlockState, Integer> byState = new LinkedHashMap<>();
        int[] indices = new int[volume];
        for (int index = 0; index < volume; index++) {
            BlockState state = states[index] == null ? Blocks.AIR.defaultBlockState() : states[index];
            Integer paletteIndex = byState.get(state);
            if (paletteIndex == null) {
                paletteIndex = byState.size();
                byState.put(state, paletteIndex);
            }
            indices[index] = paletteIndex;
        }
        List<BlockState> paletteStates = new ArrayList<>(byState.keySet());
        ListTag tags = new ListTag();
        for (BlockState state : paletteStates) tags.add(net.minecraft.nbt.NbtUtils.writeBlockState(state));
        return new Palette(paletteStates, tags, indices);
    }

    private int[] coordinates(int index) {
        int plane = width * length;
        int y = index / plane;
        int remainder = index - y * plane;
        int z = remainder / width;
        return new int[]{remainder - z * width, y, z};
    }

    private static CompoundTag relativeBlockEntity(CompoundTag source, int x, int y, int z) {
        if (source == null) return null;
        CompoundTag copy = source.copy();
        copy.putInt("x", x); copy.putInt("y", y); copy.putInt("z", z);
        return copy;
    }

    private static ListTag intList(int x, int y, int z) {
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(x)); list.add(IntTag.valueOf(y)); list.add(IntTag.valueOf(z));
        return list;
    }

    private static CompoundTag vector(int x, int y, int z) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", x); tag.putInt("y", y); tag.putInt("z", z);
        return tag;
    }

    private static int dataVersion() {
        return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String spongeStateString(BlockState state) {
        StringBuilder value = new StringBuilder(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        if (!state.getValues().isEmpty()) {
            value.append('[');
            boolean first = true;
            for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
                if (!first) value.append(',');
                first = false;
                value.append(entry.getKey().getName()).append('=').append(propertyValue(entry.getKey(), entry.getValue()));
            }
            value.append(']');
        }
        return value.toString();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propertyValue(Property property, Comparable value) {
        return property.getName(value);
    }

    private static void writeVarInt(ByteArrayOutputStream output, int value) {
        do {
            int part = value & 0x7F;
            value >>>= 7;
            if (value != 0) part |= 0x80;
            output.write(part);
        } while (value != 0);
    }

    private void checkCancelled() {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException("Export cancelled");
    }

    private record Palette(List<BlockState> states, ListTag tags, int[] indices) { }
}
