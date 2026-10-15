package com.smartstreamlabs.buildedit.schematic;

import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.neoforge.internal.NBTConverter;
import com.sk89q.worldedit.regions.Region;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class SchematicParser {
    private static final List<String> EXTENSIONS = List.of("", ".schem", ".schematic", ".nbt", ".litematic");

    public SchematicData load(ServerPlayer player, String requestedName) throws BuildEditException {
        String cleaned = requestedName.trim();
        if (cleaned.equalsIgnoreCase("clipboard") || cleaned.equalsIgnoreCase("@clipboard")) {
            return loadClipboard(player);
        }
        Path file = findSchematic(playerRoots(player), requestedName);
        return load(server(player), file);
    }

    public SchematicData load(MinecraftServer server, String requestedName) throws BuildEditException {
        Path file = findSchematic(roots(server), requestedName);
        return load(server, file);
    }

    private SchematicData load(MinecraftServer server, Path file) throws BuildEditException {
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".litematic")) {
            return loadLitematic(server, file);
        }
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".nbt")) {
            return loadMinecraftStructure(server, file);
        }
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".schem")) {
            return loadSpongeSchematic(server, file);
        }

        ClipboardFormat format = clipboardFormatFor(file);
        if (format == null) {
            throw new BuildEditException("Unsupported schematic format: " + file.getFileName());
        }

        try (InputStream inputStream = Files.newInputStream(file);
             ClipboardReader reader = format.getReader(inputStream)) {
            Clipboard clipboard = reader.read();
            return readClipboard(file.getFileName().toString(), clipboard);
        } catch (IOException exception) {
            throw new BuildEditException("Failed to read schematic " + file.getFileName(), exception);
        }
    }

    public List<String> listSchematicNames(ServerPlayer player) {
        Set<String> names = new LinkedHashSet<>();
        names.add("@clipboard");
        addSchematicNames(names, privateRoots(player));
        addSchematicNames(names, roots(server(player)));
        return List.copyOf(names);
    }

    public List<String> listSchematicNames(MinecraftServer server) {
        Set<String> names = new LinkedHashSet<>();
        names.add("@clipboard");
        addSchematicNames(names, roots(server));
        return List.copyOf(names);
    }

    public void ensurePrivateDirectories(ServerPlayer player) {
        privateRoots(player);
    }

    private static void addSchematicNames(Set<String> names, List<Path> roots) {
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (var stream = Files.walk(root, 4)) {
                stream.filter(Files::isRegularFile)
                        .filter(SchematicParser::isSupportedFile)
                        .map(root::relativize)
                        .map(Path::toString)
                        .map(name -> name.replace('\\', '/'))
                        .forEach(names::add);
            } catch (IOException ignored) {
            }
        }
    }

    private SchematicData loadClipboard(ServerPlayer player) throws BuildEditException {
        try {
            Clipboard clipboard = WorldEdit.getInstance()
                    .getSessionManager()
                    .get(NeoForgeAdapter.adaptPlayer(player))
                    .getClipboard()
                    .getClipboard();
            return readClipboard("WorldEdit clipboard", clipboard);
        } catch (EmptyClipboardException exception) {
            throw new BuildEditException("Your WorldEdit clipboard is empty.", exception);
        }
    }

    private SchematicData readClipboard(String name, Clipboard clipboard) throws BuildEditException {
        Region region = clipboard.getRegion();
        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        Dimensions size = new Dimensions(
                max.x() - min.x() + 1,
                max.y() - min.y() + 1,
                max.z() - min.z() + 1
        );

        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        List<SchematicBlock> blocks = new ArrayList<>();
        boolean ignoreAir = BuildEditConfig.ignoreAir();
        for (int y = min.y(); y <= max.y(); y++) {
            for (int x = min.x(); x <= max.x(); x++) {
                for (int z = min.z(); z <= max.z(); z++) {
                    BlockVector3 worldEditPos = BlockVector3.at(x, y, z);
                    BaseBlock fullBlock = clipboard.getFullBlock(worldEditPos);
                    BlockState state = NeoForgeAdapter.adapt(fullBlock.toImmutableState());
                    if (ignoreAir && state.isAir()) {
                        continue;
                    }
                    CompoundTag blockEntityTag = null;
                    if (fullBlock.getNbtReference() != null) {
                        blockEntityTag = NBTConverter.toNative(fullBlock.getNbtReference().getValue());
                    }
                    blocks.add(new SchematicBlock(x - min.x(), y - min.y(), z - min.z(), state, blockEntityTag));
                }
            }
        }

        if (blocks.isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
        }

        return new SchematicData(name, size, blocks, size.volume());
    }

    private SchematicData loadMinecraftStructure(MinecraftServer server, Path file) throws BuildEditException {
        try {
            CompoundTag root = readStructureTag(file);
            return readMinecraftStructure(server, file.getFileName().toString(), root);
        } catch (BuildEditException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.", exception);
        }
    }

    private SchematicData loadLitematic(MinecraftServer server, Path file) throws BuildEditException {
        try {
            CompoundTag root = readStructureTag(file);
            return readLitematic(server, file.getFileName().toString(), root);
        } catch (BuildEditException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BuildEditException("Invalid Litematica schematic file.", exception);
        }
    }

    private CompoundTag readStructureTag(Path file) throws IOException {
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException compressedFailed) {
            CompoundTag uncompressed = NbtIo.read(file);
            if (uncompressed == null) {
                throw compressedFailed;
            }
            return uncompressed;
        }
    }

    private SchematicData loadSpongeSchematic(MinecraftServer server, Path file) throws BuildEditException {
        try {
            CompoundTag root = readStructureTag(file);
            return readSpongeSchematic(server, file.getFileName().toString(), root);
        } catch (BuildEditException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BuildEditException("Invalid Sponge schematic file.", exception);
        }
    }

    private SchematicData readSpongeSchematic(MinecraftServer server, String name, CompoundTag root) throws BuildEditException {
        CompoundTag schematic = containsTag(root, "Schematic", Tag.TAG_COMPOUND)
                ? root.getCompoundOrEmpty("Schematic")
                : root;
        int version = schematic.getIntOr("Version", 0);
        if (version < 1 || version > 3) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }

        int width = readSpongeDimension(schematic, "Width");
        int height = readSpongeDimension(schematic, "Height");
        int length = readSpongeDimension(schematic, "Length");
        Dimensions size = new Dimensions(width, height, length);
        if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }
        if (size.volume() > Integer.MAX_VALUE) {
            throw new BuildEditException("Schematic is too large to decode safely.");
        }

        CompoundTag blockContainer = version >= 3 ? schematic.getCompoundOrEmpty("Blocks") : schematic;
        String dataKey = version >= 3 ? "Data" : "BlockData";
        if (!containsTag(blockContainer, "Palette", Tag.TAG_COMPOUND) || !containsTag(blockContainer, dataKey, Tag.TAG_BYTE_ARRAY)) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }

        Map<Integer, BlockState> palette = readSpongePalette(server, name, blockContainer.getCompoundOrEmpty("Palette"));
        Map<Long, CompoundTag> blockEntities = readSpongeBlockEntities(version >= 3 ? blockContainer : schematic, version >= 3);
        byte[] blockData = byteArray(blockContainer, dataKey);
        List<SchematicBlock> blocks = new ArrayList<>();
        SpongeVarIntCursor cursor = new SpongeVarIntCursor(blockData);
        int expectedBlocks = (int) size.volume();
        int decodedBlocks = 0;
        int nonAirBlocks = 0;
        int skippedInvalidBlocks = 0;

        while (cursor.hasNext() && decodedBlocks < expectedBlocks) {
            int paletteIndex;
            try {
                paletteIndex = cursor.nextInt();
            } catch (IllegalArgumentException exception) {
                throw new BuildEditException("Invalid Sponge schematic file.", exception);
            }

            BlockState state = palette.get(paletteIndex);
            if (state == null) {
                skippedInvalidBlocks++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping block in {} with invalid Sponge palette index {}",
                        name, paletteIndex);
                decodedBlocks++;
                continue;
            }

            if (!isIgnoredStructureState(state)) {
                int y = decodedBlocks / (size.x() * size.z());
                int remainder = decodedBlocks - (y * size.x() * size.z());
                int z = remainder / size.x();
                int x = remainder - z * size.x();
                blocks.add(new SchematicBlock(x, y, z, state, blockEntities.get(packLocal(x, y, z))));
                nonAirBlocks++;
            }
            decodedBlocks++;
        }

        if (decodedBlocks < expectedBlocks) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }
        if (cursor.hasNext()) {
            BuildEdit.LOGGER.warn("BuildEdit: Sponge schematic {} contains extra block data after {} blocks.",
                    name, expectedBlocks);
        }
        if (blocks.isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
        }

        SchematicDebugInfo debugInfo = new SchematicDebugInfo(
                true,
                size,
                palette.size(),
                expectedBlocks,
                nonAirBlocks,
                0,
                skippedInvalidBlocks
        );
        return new SchematicData(name, size, blocks, size.volume(), debugInfo);
    }

    private static boolean containsTag(CompoundTag tag, String key, byte expectedType) {
        Tag value = tag.get(key);
        return value != null && value.getId() == expectedType;
    }

    private static byte[] byteArray(CompoundTag tag, String key) {
        return tag.getByteArray(key).orElseGet(() -> new byte[0]);
    }

    private static int[] intArray(CompoundTag tag, String key) {
        return tag.getIntArray(key).orElseGet(() -> new int[0]);
    }

    private static long[] longArray(CompoundTag tag, String key) {
        return tag.getLongArray(key).orElseGet(() -> new long[0]);
    }

    private int readSpongeDimension(CompoundTag schematic, String key) {
        if (containsTag(schematic, key, Tag.TAG_SHORT)) {
            return schematic.getShortOr(key, (short) 0) & 0xFFFF;
        }
        return schematic.getIntOr(key, 0);
    }

    private Map<Integer, BlockState> readSpongePalette(MinecraftServer server, String name,
                                                       CompoundTag paletteTag) throws BuildEditException {
        Map<Integer, BlockState> palette = new HashMap<>();
        for (String stateString : paletteTag.keySet()) {
            int paletteIndex = paletteTag.getIntOr(stateString, 0);
            if (paletteIndex < 0) {
                BuildEdit.LOGGER.warn("BuildEdit: Skipping negative Sponge palette index {} in {}",
                        paletteIndex, name);
                continue;
            }
            palette.put(paletteIndex, readSchematicState(server, stateString, "Invalid Sponge schematic file."));
        }
        if (palette.isEmpty()) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }
        return palette;
    }

    private Map<Long, CompoundTag> readSpongeBlockEntities(CompoundTag container, boolean nestedData) {
        Map<Long, CompoundTag> blockEntities = new HashMap<>();
        if (!containsTag(container, "BlockEntities", Tag.TAG_LIST) && !containsTag(container, "TileEntities", Tag.TAG_LIST)) {
            return blockEntities;
        }

        ListTag blockEntityTags = containsTag(container, "BlockEntities", Tag.TAG_LIST)
                ? container.getListOrEmpty("BlockEntities")
                : container.getListOrEmpty("TileEntities");
        for (int index = 0; index < blockEntityTags.size(); index++) {
            CompoundTag tag = blockEntityTags.getCompoundOrEmpty(index);
            int[] pos = intArray(tag, "Pos");
            if (pos.length != 3) {
                continue;
            }

            CompoundTag blockEntityTag = nestedData && containsTag(tag, "Data", Tag.TAG_COMPOUND)
                    ? tag.getCompoundOrEmpty("Data").copy()
                    : tag.copy();
            blockEntityTag.remove("Pos");
            blockEntityTag.remove("Id");
            String id = tag.getStringOr("Id", "");
            if (!id.isBlank()) {
                blockEntityTag.putString("id", id);
            }
            blockEntityTag.putInt("x", pos[0]);
            blockEntityTag.putInt("y", pos[1]);
            blockEntityTag.putInt("z", pos[2]);
            blockEntities.put(packLocal(pos[0], pos[1], pos[2]), blockEntityTag);
        }
        return blockEntities;
    }

    private BlockState readSchematicState(MinecraftServer server, String stateString,
                                          String invalidMessage) throws BuildEditException {
        try {
            var blockLookup = server.registryAccess().lookupOrThrow(Registries.BLOCK);
            return BlockStateParser.parseForBlock(blockLookup, stateString, false).blockState();
        } catch (Exception exception) {
            String name = blockNameFromStateString(stateString);
            BlockState downgraded = downgradedLitematicState(server, name);
            if (downgraded != null) {
                BuildEdit.LOGGER.warn("BuildEdit: Downgraded unsupported schematic block state '{}' to '{}'.",
                        stateString, downgraded);
                return downgraded;
            }

            BuildEdit.LOGGER.warn("BuildEdit: Skipping unsupported schematic block state '{}' because it is not available in this Minecraft version.",
                    stateString);
            return Blocks.AIR.defaultBlockState();
        }
    }

    private static String blockNameFromStateString(String stateString) {
        int propertiesStart = stateString.indexOf('[');
        return propertiesStart >= 0 ? stateString.substring(0, propertiesStart) : stateString;
    }

    private SchematicData readMinecraftStructure(MinecraftServer server, String name, CompoundTag root) throws BuildEditException {
        if (!containsTag(root, "size", Tag.TAG_LIST) || !containsTag(root, "palette", Tag.TAG_LIST)
                || !containsTag(root, "blocks", Tag.TAG_LIST)) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.");
        }

        ListTag sizeTag = root.getListOrEmpty("size");
        if (sizeTag.size() < 3) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.");
        }

        Dimensions size = new Dimensions(sizeTag.getIntOr(0, 0), sizeTag.getIntOr(1, 0), sizeTag.getIntOr(2, 0));
        if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.");
        }
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        List<BlockState> palette = readStructurePalette(server, root.getListOrEmpty("palette"),
                "Invalid Minecraft structure NBT file.", true);
        ListTag blockTags = root.getListOrEmpty("blocks");
        List<SchematicBlock> blocks = new ArrayList<>();
        Set<Long> seenPositions = new HashSet<>();
        int rawBlockCount = blockTags.size();
        int nonAirBlockCount = 0;
        int duplicateBlockCount = 0;
        int skippedInvalidBlocks = 0;

        for (int index = 0; index < blockTags.size(); index++) {
            CompoundTag blockTag = blockTags.getCompoundOrEmpty(index);
            if (!containsTag(blockTag, "pos", Tag.TAG_LIST) || !containsTag(blockTag, "state", Tag.TAG_INT)) {
                skippedInvalidBlocks++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping invalid structure block entry {} in {}", index, name);
                continue;
            }

            int stateIndex = blockTag.getIntOr("state", 0);
            if (stateIndex < 0 || stateIndex >= palette.size()) {
                skippedInvalidBlocks++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping structure block {} in {} with invalid palette index {}",
                        index, name, stateIndex);
                continue;
            }

            ListTag pos = blockTag.getListOrEmpty("pos");
            if (pos.size() < 3) {
                skippedInvalidBlocks++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping structure block {} in {} with invalid pos", index, name);
                continue;
            }

            int x = pos.getIntOr(0, 0);
            int y = pos.getIntOr(1, 0);
            int z = pos.getIntOr(2, 0);
            if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
                skippedInvalidBlocks++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping out-of-bounds structure block {} in {} at [{}, {}, {}], size {}x{}x{}",
                        index, name, x, y, z, size.x(), size.y(), size.z());
                continue;
            }

            long packed = packLocal(x, y, z);
            if (!seenPositions.add(packed)) {
                duplicateBlockCount++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping duplicate structure block position in {} at [{}, {}, {}]",
                        name, x, y, z);
                continue;
            }

            BlockState state = palette.get(stateIndex);
            if (isIgnoredStructureState(state)) {
                continue;
            }
            nonAirBlockCount++;

            CompoundTag blockEntityTag = containsTag(blockTag, "nbt", Tag.TAG_COMPOUND)
                    ? blockTag.getCompoundOrEmpty("nbt").copy()
                    : null;
            blocks.add(new SchematicBlock(x, y, z, state, blockEntityTag));
        }

        if (blocks.isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
        }

        SchematicDebugInfo debugInfo = new SchematicDebugInfo(
                true,
                size,
                palette.size(),
                rawBlockCount,
                nonAirBlockCount,
                duplicateBlockCount,
                skippedInvalidBlocks
        );
        return new SchematicData(name, size, blocks, size.volume(), debugInfo);
    }

    private SchematicData readLitematic(MinecraftServer server, String name, CompoundTag root) throws BuildEditException {
        if (!containsTag(root, "Regions", Tag.TAG_COMPOUND)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        if (regions.isEmpty()) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        List<DecodedLitematicBlock> decodedBlocks = new ArrayList<>();
        int paletteCount = 0;
        int rawBlockCount = 0;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (String regionName : regions.keySet()) {
            CompoundTag region = regions.getCompoundOrEmpty(regionName);
            LitematicRegionBounds bounds = litematicRegionBounds(region, regionName);
            long regionVolume = (long) Math.abs(bounds.sizeX()) * Math.abs(bounds.sizeY()) * Math.abs(bounds.sizeZ());
            if (regionVolume > Integer.MAX_VALUE) {
                throw new BuildEditException("Schematic volume " + regionVolume
                        + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
            }
            rawBlockCount += (int) regionVolume;
            if (containsTag(region, "BlockStatePalette", Tag.TAG_LIST)) {
                paletteCount += region.getListOrEmpty("BlockStatePalette").size();
            }
            minX = Math.min(minX, bounds.minX());
            minY = Math.min(minY, bounds.minY());
            minZ = Math.min(minZ, bounds.minZ());
            maxX = Math.max(maxX, bounds.maxX());
            maxY = Math.max(maxY, bounds.maxY());
            maxZ = Math.max(maxZ, bounds.maxZ());
            decodedBlocks.addAll(readLitematicRegion(server, name, regionName, region, bounds));
        }

        if (decodedBlocks.isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
        }

        Dimensions size = new Dimensions(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        Set<Long> emitted = new HashSet<>(decodedBlocks.size() * 2);
        List<SchematicBlock> blocks = new ArrayList<>(decodedBlocks.size());
        int duplicates = 0;
        for (DecodedLitematicBlock decoded : decodedBlocks) {
            int localX = decoded.x() - minX;
            int localY = decoded.y() - minY;
            int localZ = decoded.z() - minZ;
            long packed = packLocal(localX, localY, localZ);
            if (!emitted.add(packed)) {
                duplicates++;
                BuildEdit.LOGGER.warn("BuildEdit: Skipping duplicate Litematica block position in {} at [{}, {}, {}]",
                        name, decoded.x(), decoded.y(), decoded.z());
                continue;
            }
            blocks.add(new SchematicBlock(localX, localY, localZ, decoded.state(), decoded.blockEntityTag()));
        }

        SchematicDebugInfo debugInfo = new SchematicDebugInfo(
                true,
                size,
                paletteCount,
                rawBlockCount,
                blocks.size(),
                duplicates,
                0
        );
        return new SchematicData(name, size, blocks, size.volume(), debugInfo);
    }

    private List<DecodedLitematicBlock> readLitematicRegion(MinecraftServer server, String schematicName,
                                                            String regionName, CompoundTag region,
                                                            LitematicRegionBounds bounds) throws BuildEditException {
        if (!containsTag(region, "BlockStatePalette", Tag.TAG_LIST)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        List<BlockState> palette = readStructurePalette(server, region.getListOrEmpty("BlockStatePalette"),
                "Invalid Litematica schematic file.", true);
        int width = Math.abs(bounds.sizeX());
        int height = Math.abs(bounds.sizeY());
        int length = Math.abs(bounds.sizeZ());
        long volumeLong = (long) width * height * length;
        if (volumeLong > Integer.MAX_VALUE) {
            throw new BuildEditException("Schematic volume " + volumeLong
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }
        int volume = (int) volumeLong;
        long[] blockStates = containsTag(region, "BlockStates", Tag.TAG_LONG_ARRAY)
                ? longArray(region, "BlockStates")
                : new long[0];
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.size() - 1)));
        if (palette.size() > 1) {
            int expectedLength = (int) (((long) volume * bits + 63L) / 64L);
            if (blockStates.length < expectedLength) {
                throw new BuildEditException("Invalid Litematica schematic file.");
            }
        }

        Map<Long, CompoundTag> blockEntities = litematicBlockEntities(region, bounds);
        List<DecodedLitematicBlock> blocks = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    int index = y * width * length + z * width + x;
                    int paletteIndex = palette.size() == 1 ? 0 : unpackLitematicPaletteIndex(blockStates, index, bits);
                    if (paletteIndex < 0 || paletteIndex >= palette.size()) {
                        BuildEdit.LOGGER.warn("BuildEdit: Skipping Litematica block in {} region {} with invalid palette index {}",
                                schematicName, regionName, paletteIndex);
                        continue;
                    }

                    BlockState state = palette.get(paletteIndex);
                    if (isIgnoredStructureState(state)) {
                        continue;
                    }

                    int regionX = bounds.sizeX() < 0 ? x + bounds.sizeX() + 1 : x;
                    int regionY = bounds.sizeY() < 0 ? y + bounds.sizeY() + 1 : y;
                    int regionZ = bounds.sizeZ() < 0 ? z + bounds.sizeZ() + 1 : z;
                    int schemX = bounds.originX() + regionX;
                    int schemY = bounds.originY() + regionY;
                    int schemZ = bounds.originZ() + regionZ;
                    CompoundTag blockEntityTag = blockEntities.get(packLocal(regionX, regionY, regionZ));
                    blocks.add(new DecodedLitematicBlock(schemX, schemY, schemZ, state, blockEntityTag));
                }
            }
        }
        return blocks;
    }

    private Map<Long, CompoundTag> litematicBlockEntities(CompoundTag region, LitematicRegionBounds bounds) {
        Map<Long, CompoundTag> blockEntities = new HashMap<>();
        if (!containsTag(region, "TileEntities", Tag.TAG_LIST)) {
            return blockEntities;
        }
        ListTag tileEntities = region.getListOrEmpty("TileEntities");
        for (int index = 0; index < tileEntities.size(); index++) {
            CompoundTag tag = tileEntities.getCompoundOrEmpty(index).copy();
            int x = tag.getIntOr("x", 0);
            int y = tag.getIntOr("y", 0);
            int z = tag.getIntOr("z", 0);
            if (x < bounds.minRegionX() || x > bounds.maxRegionX()
                    || y < bounds.minRegionY() || y > bounds.maxRegionY()
                    || z < bounds.minRegionZ() || z > bounds.maxRegionZ()) {
                continue;
            }
            blockEntities.put(packLocal(x, y, z), tag);
        }
        return blockEntities;
    }

    private LitematicRegionBounds litematicRegionBounds(CompoundTag region, String regionName) throws BuildEditException {
        if (!containsTag(region, "Position", Tag.TAG_COMPOUND) || !containsTag(region, "Size", Tag.TAG_COMPOUND)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        CompoundTag position = region.getCompoundOrEmpty("Position");
        CompoundTag size = region.getCompoundOrEmpty("Size");
        int sizeX = size.getIntOr("x", 0);
        int sizeY = size.getIntOr("y", 0);
        int sizeZ = size.getIntOr("z", 0);
        if (sizeX == 0 || sizeY == 0 || sizeZ == 0) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        int originX = position.getIntOr("x", 0);
        int originY = position.getIntOr("y", 0);
        int originZ = position.getIntOr("z", 0);
        int minRegionX = sizeX < 0 ? sizeX + 1 : 0;
        int minRegionY = sizeY < 0 ? sizeY + 1 : 0;
        int minRegionZ = sizeZ < 0 ? sizeZ + 1 : 0;
        int maxRegionX = sizeX < 0 ? 0 : sizeX - 1;
        int maxRegionY = sizeY < 0 ? 0 : sizeY - 1;
        int maxRegionZ = sizeZ < 0 ? 0 : sizeZ - 1;
        return new LitematicRegionBounds(
                regionName,
                originX,
                originY,
                originZ,
                sizeX,
                sizeY,
                sizeZ,
                minRegionX,
                minRegionY,
                minRegionZ,
                maxRegionX,
                maxRegionY,
                maxRegionZ,
                originX + minRegionX,
                originY + minRegionY,
                originZ + minRegionZ,
                originX + maxRegionX,
                originY + maxRegionY,
                originZ + maxRegionZ
        );
    }

    private List<BlockState> readStructurePalette(MinecraftServer server, ListTag paletteTag) throws BuildEditException {
        return readStructurePalette(server, paletteTag, "Invalid Minecraft structure NBT file.", false);
    }

    private List<BlockState> readStructurePalette(MinecraftServer server, ListTag paletteTag,
                                                  String invalidMessage, boolean allowDowngradeFallback) throws BuildEditException {
        if (paletteTag.isEmpty()) {
            throw new BuildEditException(invalidMessage);
        }

        var blockLookup = server.registryAccess().lookupOrThrow(Registries.BLOCK);
        List<BlockState> palette = new ArrayList<>(paletteTag.size());
        for (int index = 0; index < paletteTag.size(); index++) {
            CompoundTag paletteEntry = paletteTag.getCompoundOrEmpty(index);
            if (!containsTag(paletteEntry, "Name", Tag.TAG_STRING)) {
                throw new BuildEditException(invalidMessage);
            }
            String stateString = structureStateString(paletteEntry);
            try {
                palette.add(BlockStateParser.parseForBlock(blockLookup, stateString, false).blockState());
            } catch (Exception exception) {
                if (allowDowngradeFallback) {
                    String name = paletteEntry.getStringOr("Name", "");
                    BlockState downgraded = downgradedLitematicState(server, name);
                    if (downgraded != null) {
                        BuildEdit.LOGGER.warn("BuildEdit: Downgraded unsupported schematic block state '{}' to '{}'.",
                                stateString, downgraded);
                        palette.add(downgraded);
                        continue;
                    }

                    BlockState air = Blocks.AIR.defaultBlockState();
                    BuildEdit.LOGGER.warn("BuildEdit: Skipping unsupported schematic block state '{}' because it is not available in Minecraft 1.21.1.",
                            stateString);
                    palette.add(air);
                    continue;
                }
                throw new BuildEditException(invalidMessage, exception);
            }
        }
        return palette;
    }

    private BlockState downgradedLitematicState(MinecraftServer server, String name) {
        String fallback = litematicFallbackBlockName(name);
        if (fallback == null) {
            fallback = name;
        }

        try {
            var blockLookup = server.registryAccess().lookupOrThrow(Registries.BLOCK);
            return BlockStateParser.parseForBlock(blockLookup, fallback, false).blockState();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String litematicFallbackBlockName(String name) {
        return switch (name) {
            case "minecraft:iron_chain" -> "minecraft:chain";
            case "minecraft:waxed_copper_lantern" -> "minecraft:lantern";
            case "minecraft:oxidized_copper_golem_statue" -> "minecraft:oxidized_copper";
            case "minecraft:weathered_copper_golem_statue" -> "minecraft:weathered_copper";
            case "minecraft:exposed_copper_golem_statue" -> "minecraft:exposed_copper";
            case "minecraft:copper_golem_statue" -> "minecraft:copper_block";
            default -> {
                if (name.startsWith("minecraft:") && name.endsWith("_shelf")) {
                    yield name.substring(0, name.length() - "_shelf".length()) + "_planks";
                }
                if (name.startsWith("minecraft:pale_oak_")) {
                    yield "minecraft:birch_" + name.substring("minecraft:pale_oak_".length());
                }
                yield null;
            }
        };
    }

    private static String structureStateString(CompoundTag paletteEntry) {
        StringBuilder builder = new StringBuilder(paletteEntry.getStringOr("Name", ""));
        if (containsTag(paletteEntry, "Properties", Tag.TAG_COMPOUND)) {
            CompoundTag properties = paletteEntry.getCompoundOrEmpty("Properties");
            if (!properties.isEmpty()) {
                builder.append('[');
                boolean first = true;
                for (String key : properties.keySet().stream().sorted().toList()) {
                    if (!first) {
                        builder.append(',');
                    }
                    first = false;
                    builder.append(key).append('=').append(properties.getStringOr(key, ""));
                }
                builder.append(']');
            }
        }
        return builder.toString();
    }

    private static boolean isIgnoredStructureState(BlockState state) {
        return state.isAir() || state.is(Blocks.STRUCTURE_VOID);
    }

    private static long packLocal(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38
                | ((long) z & 0x3FFFFFFL) << 12
                | (long) (y & 0xFFFL);
    }

    private static int unpackLitematicPaletteIndex(long[] blockStates, int index, int bits) {
        long startOffset = (long) index * bits;
        int startLong = (int) (startOffset >>> 6);
        int endLong = (int) ((((long) index + 1L) * bits - 1L) >>> 6);
        if (startLong < 0 || startLong >= blockStates.length || endLong < 0 || endLong >= blockStates.length) {
            return -1;
        }

        int startBit = (int) (startOffset & 0x3FL);
        long mask = (1L << bits) - 1L;
        long value;
        if (startLong == endLong) {
            value = blockStates[startLong] >>> startBit;
        } else {
            int endOffset = 64 - startBit;
            value = (blockStates[startLong] >>> startBit) | (blockStates[endLong] << endOffset);
        }
        return (int) (value & mask);
    }

    private static final class SpongeVarIntCursor {
        private final byte[] data;
        private int offset;

        private SpongeVarIntCursor(byte[] data) {
            this.data = data;
        }

        private boolean hasNext() {
            return offset < data.length;
        }

        private int nextInt() {
            int value = 0;
            int shift = 0;
            while (offset < data.length) {
                int next = data[offset++] & 0xFF;
                value |= (next & 0x7F) << shift;
                if ((next & 0x80) == 0) {
                    return value;
                }
                shift += 7;
                if (shift > 28) {
                    throw new IllegalArgumentException("Sponge schematic VarInt is too large.");
                }
            }
            throw new IllegalArgumentException("Sponge schematic VarInt ended unexpectedly.");
        }
    }

    private record DecodedLitematicBlock(int x, int y, int z, BlockState state, CompoundTag blockEntityTag) {
        private DecodedLitematicBlock {
            blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
        }
    }

    private record LitematicRegionBounds(
            String name,
            int originX,
            int originY,
            int originZ,
            int sizeX,
            int sizeY,
            int sizeZ,
            int minRegionX,
            int minRegionY,
            int minRegionZ,
            int maxRegionX,
            int maxRegionY,
            int maxRegionZ,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ
    ) {
    }

    private Path findSchematic(List<Path> roots, String requestedName) throws BuildEditException {
        String cleaned = requestedName.trim().replace('\\', '/');
        if (cleaned.isEmpty() || cleaned.contains("..")) {
            throw new BuildEditException("Invalid schematic name.");
        }

        for (Path root : roots) {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            for (String extension : candidateExtensions(cleaned)) {
                Path candidate = normalizedRoot.resolve(cleaned + extension).normalize();
                if (candidate.startsWith(normalizedRoot) && Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }

        throw new BuildEditException("Could not find schematic '" + requestedName + "'.");
    }

    private static List<String> candidateExtensions(String requestedName) {
        String lower = requestedName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".schem") || lower.endsWith(".schematic") || lower.endsWith(".nbt")
                || lower.endsWith(".litematic")) {
            return List.of("");
        }
        return EXTENSIONS;
    }

    private static ClipboardFormat clipboardFormatFor(Path file) {
        ClipboardFormat format = ClipboardFormats.findByFile(file.toFile());
        if (format != null) {
            return format;
        }

        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".schem")) {
            return ClipboardFormats.findByAlias("sponge");
        }
        if (name.endsWith(".schematic")) {
            return ClipboardFormats.findByAlias("mcedit");
        }
        return null;
    }

    private static List<Path> playerRoots(ServerPlayer player) {
        Set<Path> roots = new LinkedHashSet<>();
        roots.addAll(privateRoots(player));
        roots.addAll(roots(server(player)));
        return List.copyOf(roots);
    }

    private static List<Path> privateRoots(ServerPlayer player) {
        Set<Path> roots = new LinkedHashSet<>();
        String uuidFolder = player.getUUID().toString();
        String nameFolder = privateFolderName(player);
        Path gameDir = FMLPaths.GAMEDIR.get();
        addPrivateRoots(roots, gameDir, uuidFolder);
        addPrivateRoots(roots, gameDir, nameFolder);
        addPrivateRoots(roots, server(player).getServerDirectory(), uuidFolder);
        addPrivateRoots(roots, server(player).getServerDirectory(), nameFolder);
        roots.forEach(root -> {
            try {
                Files.createDirectories(root);
            } catch (IOException ignored) {
            }
        });
        return List.copyOf(roots);
    }

    private static void addPrivateRoots(Set<Path> roots, Path base, String playerFolder) {
        Path playerRoot = base.resolve("config").resolve("buildedit").resolve("private").resolve(playerFolder);
        roots.add(playerRoot.resolve("schematics"));
        roots.add(playerRoot.resolve("structures"));
        roots.add(playerRoot.resolve("nbt"));
        roots.add(playerRoot.resolve("litematics"));
        roots.add(base.resolve("schematics").resolve("uploaded").resolve(playerFolder));
    }

    private static String privateFolderName(ServerPlayer player) {
        String name = player.getPlainTextName().replaceAll("[^A-Za-z0-9_.-]", "_");
        return name.isBlank() ? player.getUUID().toString() : name;
    }

    private static MinecraftServer server(ServerPlayer player) {
        return player.level().getServer();
    }

    private static List<Path> roots(MinecraftServer server) {
        Path gameDir = FMLPaths.GAMEDIR.get();
        return List.of(
                gameDir.resolve("config").resolve("buildedit").resolve("structures"),
                gameDir.resolve("buildedit").resolve("nbt"),
                gameDir.resolve("config").resolve("buildedit").resolve("litematics"),
                gameDir.resolve("buildedit").resolve("litematic"),
                gameDir.resolve("buildedit").resolve("litematics"),
                gameDir.resolve("litematica").resolve("schematics"),
                gameDir.resolve("config").resolve("worldedit").resolve("schematics"),
                gameDir.resolve("schematics"),
                gameDir.resolve("worldedit").resolve("schematics"),
                server.getServerDirectory().resolve("config").resolve("buildedit").resolve("structures"),
                server.getServerDirectory().resolve("buildedit").resolve("nbt"),
                server.getServerDirectory().resolve("config").resolve("buildedit").resolve("litematics"),
                server.getServerDirectory().resolve("buildedit").resolve("litematic"),
                server.getServerDirectory().resolve("buildedit").resolve("litematics"),
                server.getServerDirectory().resolve("litematica").resolve("schematics"),
                server.getServerDirectory().resolve("config").resolve("worldedit").resolve("schematics")
        );
    }

    private static boolean isSupportedFile(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".schem") || name.endsWith(".schematic")
                || name.endsWith(".nbt") || name.endsWith(".litematic")
                || ClipboardFormats.findByFile(path.toFile()) != null;
    }
}
