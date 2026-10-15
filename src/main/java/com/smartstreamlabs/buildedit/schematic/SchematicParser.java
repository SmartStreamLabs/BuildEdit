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
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.io.InputStream;
import java.io.DataInputStream;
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
import java.util.zip.GZIPInputStream;

public final class SchematicParser {
    private static final long MAX_DECOMPRESSED_NBT_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_HORIZONTAL_DIMENSION = 32_768;
    private final PrivateLibraryService privateLibrary = PrivateLibraryService.INSTANCE;

    public SchematicInspection inspect(ServerPlayer player, String requestedName) throws BuildEditException {
        String cleaned = requestedName.trim();
        if (cleaned.equalsIgnoreCase("clipboard") || cleaned.equalsIgnoreCase("@clipboard")) {
            SchematicData data = loadClipboard(player);
            validateDimensions(player, data.size());
            return new SchematicInspection(data, Map.of());
        }
        Path file = privateLibrary.find(player, requestedName);
        return inspect(player.getServer(), player, file);
    }

    public SchematicInspection inspect(MinecraftServer server, ServerPlayer player, Path file) throws BuildEditException {
        ParseAudit audit = new ParseAudit();
        SchematicData data = load(server, file, audit);
        validateDimensions(player, data.size());
        return new SchematicInspection(data, audit.missingBlocks());
    }

    public SchematicData load(ServerPlayer player, String requestedName) throws BuildEditException {
        SchematicInspection inspection = inspect(player, requestedName);
        if (inspection.hasMissingBlocks()) {
            throw new BuildEditException("Schematic requires missing blocks: " + inspection.missingSummary());
        }
        return inspection.data();
    }

    public SchematicData load(MinecraftServer server, String requestedName) throws BuildEditException {
        Path file = findSchematic(BuildEditPaths.sharedDirectories(server), requestedName);
        return load(server, file);
    }

    private SchematicData load(MinecraftServer server, Path file) throws BuildEditException {
        return load(server, file, new ParseAudit());
    }

    private SchematicData load(MinecraftServer server, Path file, ParseAudit audit) throws BuildEditException {
        enforceFileSize(file);
        activeAudit.set(audit);
        try {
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
        } finally {
            activeAudit.remove();
        }
    }

    private final ThreadLocal<ParseAudit> activeAudit = new ThreadLocal<>();

    private static void enforceFileSize(Path file) throws BuildEditException {
        try {
            long bytes = Files.size(file);
            long limit = BuildEditConfig.schematicUploadMaxBytes();
            if (bytes <= 0 || bytes > limit) {
                throw new BuildEditException("Schematic file size " + bytes + " bytes exceeds the server limit of "
                        + limit + " bytes.");
            }
        } catch (IOException exception) {
            throw new BuildEditException("Could not inspect schematic file size.", exception);
        }
    }

    private static void validateDimensions(ServerPlayer player, Dimensions size) throws BuildEditException {
        if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0) {
            throw new BuildEditException("Invalid schematic dimensions: " + size.x() + "x" + size.y() + "x" + size.z() + ".");
        }
        if (size.x() > MAX_HORIZONTAL_DIMENSION || size.z() > MAX_HORIZONTAL_DIMENSION) {
            throw new BuildEditException("Unsafe schematic dimensions: " + size.x() + "x" + size.y() + "x" + size.z()
                    + "; horizontal dimensions may not exceed " + MAX_HORIZONTAL_DIMENSION + ".");
        }
    }

    public List<String> listSchematicNames(ServerPlayer player) {
        Set<String> names = new LinkedHashSet<>();
        names.add("@clipboard");
        names.addAll(privateLibrary.listCommandNames(player));
        return List.copyOf(names);
    }

    public List<String> listSchematicNames(MinecraftServer server) {
        Set<String> names = new LinkedHashSet<>();
        names.add("@clipboard");
        addSchematicNames(names, BuildEditPaths.sharedDirectories(server));
        return List.copyOf(names);
    }

    public void ensurePrivateDirectories(ServerPlayer player) {
        BuildEditPaths.playerDirectories(player);
        privateLibrary.refresh(player);
    }

    /** Server-side validation entry point for a completed, already path-validated upload. */
    public void validateUploadedFile(MinecraftServer server, Path file) throws BuildEditException {
        ParseAudit audit = new ParseAudit();
        load(server, file, audit);
        if (!audit.missingBlocks().isEmpty()) {
            BuildEdit.LOGGER.info("BuildEdit upload contains unavailable block IDs that will require an explicit "
                    + "load decision: {}", audit.missingBlocks().keySet().stream().sorted().toList());
        }
    }

    private static void addSchematicNames(Set<String> names, List<BuildEditPaths.LibraryDirectory> directories) {
        for (BuildEditPaths.LibraryDirectory directory : directories) {
            Path root = directory.path();
            int discovered = 0;
            try (var stream = Files.list(root)) {
                List<Path> files = stream.filter(Files::isRegularFile).toList();
                for (Path file : files) {
                    String fileName = file.getFileName().toString();
                    if (directory.type().acceptsFileName(fileName)) {
                        names.add(fileName);
                        discovered++;
                    } else if (BuildEditFileType.isKnownBuildEditFile(fileName)) {
                        BuildEdit.LOGGER.debug("BuildEdit ignored {} because {} files belong in {}/",
                                file, fileName, expectedDirectory(fileName));
                    }
                }
                BuildEdit.LOGGER.debug("BuildEdit discovered {} {} files in {}", discovered,
                        directory.type().directoryName(), root);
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
                max.getX() - min.getX() + 1,
                max.getY() - min.getY() + 1,
                max.getZ() - min.getZ() + 1
        );
        validateDecodedDimensions(size, "WorldEdit clipboard");

        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        List<SchematicBlock> blocks = new ArrayList<>();
        IntCollector carveAirCells = new IntCollector();
        for (int y = min.getY(); y <= max.getY(); y++) {
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockVector3 worldEditPos = BlockVector3.at(x, y, z);
                    BaseBlock fullBlock = clipboard.getFullBlock(worldEditPos);
                    BlockState state = NeoForgeAdapter.adapt(fullBlock.toImmutableState());
                    int localX = x - min.getX();
                    int localY = y - min.getY();
                    int localZ = z - min.getZ();
                    if (state.is(Blocks.STRUCTURE_VOID)) {
                        continue;
                    }
                    if (state.isAir()) {
                        carveAirCells.add(packLinear(localX, localY, localZ, size));
                        continue;
                    }
                    CompoundTag blockEntityTag = null;
                    if (fullBlock.hasNbtData()) {
                        blockEntityTag = NBTConverter.toNative(fullBlock.getNbt());
                    }
                    blocks.add(new SchematicBlock(localX, localY, localZ, state, blockEntityTag));
                }
            }
        }

        if (blocks.isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
        }

        return new SchematicData(name, size, blocks, size.volume(), SchematicDebugInfo.EMPTY, carveAirCells.toArray());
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
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            return NbtIo.read(input, NbtAccounter.create(MAX_DECOMPRESSED_NBT_BYTES));
        } catch (IOException compressedFailed) {
            try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
                return NbtIo.read(input, NbtAccounter.create(MAX_DECOMPRESSED_NBT_BYTES));
            } catch (IOException | RuntimeException uncompressedFailed) {
                compressedFailed.addSuppressed(uncompressedFailed);
                throw compressedFailed;
            }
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
        CompoundTag schematic = root.contains("Schematic", Tag.TAG_COMPOUND)
                ? root.getCompound("Schematic")
                : root;
        int version = schematic.getInt("Version");
        if (version < 1 || version > 3) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }

        int width = readSpongeDimension(schematic, "Width");
        int height = readSpongeDimension(schematic, "Height");
        int length = readSpongeDimension(schematic, "Length");
        Dimensions size = new Dimensions(width, height, length);
        validateDecodedDimensions(size, "Sponge schematic");
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }
        if (size.volume() > Integer.MAX_VALUE) {
            throw new BuildEditException("Schematic is too large to decode safely.");
        }

        CompoundTag blockContainer = version >= 3 ? schematic.getCompound("Blocks") : schematic;
        String dataKey = version >= 3 ? "Data" : "BlockData";
        if (!blockContainer.contains("Palette", Tag.TAG_COMPOUND) || !blockContainer.contains(dataKey, Tag.TAG_BYTE_ARRAY)) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }

        Map<Integer, ParsedState> palette = readSpongePalette(server, name, blockContainer.getCompound("Palette"));
        Map<Long, CompoundTag> blockEntities = readSpongeBlockEntities(
                version >= 3 ? blockContainer : schematic, version >= 3, size);
        byte[] blockData = blockContainer.getByteArray(dataKey);
        List<SchematicBlock> blocks = new ArrayList<>();
        IntCollector carveAirCells = new IntCollector();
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

            ParsedState parsedState = palette.get(paletteIndex);
            if (parsedState == null) {
                throw new BuildEditException("Corrupt Sponge schematic: palette index " + paletteIndex
                        + " is not defined (block position " + decodedBlocks + ").");
            }

            int y = decodedBlocks / (size.x() * size.z());
            int remainder = decodedBlocks - (y * size.x() * size.z());
            int z = remainder / size.x();
            int x = remainder - z * size.x();
            if (parsedState.missingId() != null) {
                activeAudit.get().missing(parsedState.missingId());
            } else if (!parsedState.state().is(Blocks.STRUCTURE_VOID)) {
                BlockState state = parsedState.state();
                if (state.isAir()) {
                    carveAirCells.add(packLinear(x, y, z, size));
                } else {
                    CompoundTag blockEntity = blockEntities.get(packLocal(x, y, z));
                    validateBlockEntity(server, state, blockEntity, x, y, z);
                    blocks.add(new SchematicBlock(x, y, z, state, blockEntity));
                    nonAirBlocks++;
                }
            }
            decodedBlocks++;
        }

        if (decodedBlocks < expectedBlocks) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }
        if (cursor.hasNext()) {
            throw new BuildEditException("Corrupt Sponge schematic: block data contains more than "
                    + expectedBlocks + " positions.");
        }
        if (blocks.isEmpty() && activeAudit.get().missingBlocks().isEmpty()) {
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
        return new SchematicData(name, size, blocks, size.volume(), debugInfo, carveAirCells.toArray(),
                SchematicExternalData.readFrom(root));
    }

    private int readSpongeDimension(CompoundTag schematic, String key) {
        if (schematic.contains(key, Tag.TAG_SHORT)) {
            return schematic.getShort(key) & 0xFFFF;
        }
        return schematic.getInt(key);
    }

    private Map<Integer, ParsedState> readSpongePalette(MinecraftServer server, String name,
                                                       CompoundTag paletteTag) throws BuildEditException {
        Map<Integer, ParsedState> palette = new HashMap<>();
        for (String stateString : paletteTag.getAllKeys()) {
            int paletteIndex = paletteTag.getInt(stateString);
            if (paletteIndex < 0) {
                throw new BuildEditException("Corrupt Sponge schematic: negative palette index " + paletteIndex + ".");
            }
            if (palette.put(paletteIndex, readSchematicState(server, stateString,
                    "Invalid Sponge schematic file.")) != null) {
                throw new BuildEditException("Corrupt Sponge schematic: duplicate palette index " + paletteIndex + ".");
            }
        }
        if (palette.isEmpty()) {
            throw new BuildEditException("Invalid Sponge schematic file.");
        }
        return palette;
    }

    private Map<Long, CompoundTag> readSpongeBlockEntities(CompoundTag container, boolean nestedData,
                                                            Dimensions size) throws BuildEditException {
        Map<Long, CompoundTag> blockEntities = new HashMap<>();
        if (!container.contains("BlockEntities", Tag.TAG_LIST) && !container.contains("TileEntities", Tag.TAG_LIST)) {
            return blockEntities;
        }

        ListTag blockEntityTags = container.contains("BlockEntities", Tag.TAG_LIST)
                ? container.getList("BlockEntities", Tag.TAG_COMPOUND)
                : container.getList("TileEntities", Tag.TAG_COMPOUND);
        for (int index = 0; index < blockEntityTags.size(); index++) {
            CompoundTag tag = blockEntityTags.getCompound(index);
            int[] pos = tag.getIntArray("Pos");
            if (pos.length != 3) {
                throw new BuildEditException("Corrupt Sponge schematic: block entity " + index + " has no valid Pos.");
            }
            if (pos[0] < 0 || pos[1] < 0 || pos[2] < 0
                    || pos[0] >= size.x() || pos[1] >= size.y() || pos[2] >= size.z()) {
                throw new BuildEditException("Corrupt Sponge schematic: block entity " + index
                        + " is outside dimensions at [" + pos[0] + ", " + pos[1] + ", " + pos[2] + "].");
            }

            CompoundTag blockEntityTag = nestedData && tag.contains("Data", Tag.TAG_COMPOUND)
                    ? tag.getCompound("Data").copy()
                    : tag.copy();
            blockEntityTag.remove("Pos");
            blockEntityTag.remove("Id");
            String id = tag.getString("Id");
            if (!id.isBlank()) {
                blockEntityTag.putString("id", id);
            }
            blockEntityTag.putInt("x", pos[0]);
            blockEntityTag.putInt("y", pos[1]);
            blockEntityTag.putInt("z", pos[2]);
            if (blockEntities.put(packLocal(pos[0], pos[1], pos[2]), blockEntityTag) != null) {
                throw new BuildEditException("Corrupt Sponge schematic: duplicate block entity at ["
                        + pos[0] + ", " + pos[1] + ", " + pos[2] + "].");
            }
        }
        return blockEntities;
    }

    private ParsedState readSchematicState(MinecraftServer server, String stateString,
                                          String invalidMessage) throws BuildEditException {
        String name = blockNameFromStateString(stateString);
        ResourceLocation blockId = ResourceLocation.tryParse(name);
        if (blockId == null) {
            throw new BuildEditException(invalidMessage + " Invalid block ID '" + name + "'.");
        }
        if (!BuiltInRegistries.BLOCK.containsKey(blockId)) {
            return new ParsedState(Blocks.STRUCTURE_VOID.defaultBlockState(), blockId.toString());
        }
        try {
            return new ParsedState(BlockStateParser.parseForBlock(
                    server.registryAccess().lookupOrThrow(Registries.BLOCK), stateString, false).blockState(), null);
        } catch (Exception exception) {
            String compatibleState = removeLegacySkullPoweredProperty(blockId, stateString);
            if (!compatibleState.equals(stateString)) {
                try {
                    BlockState state = BlockStateParser.parseForBlock(
                            server.registryAccess().lookupOrThrow(Registries.BLOCK), compatibleState, false).blockState();
                    BuildEdit.LOGGER.warn("BuildEdit: ignored obsolete skull property while loading '{}' as '{}'.",
                            stateString, compatibleState);
                    return new ParsedState(state, null);
                } catch (Exception ignored) {
                    // Report the original state below if it is still invalid after the targeted compatibility fix.
                }
            }
            throw new BuildEditException(invalidMessage + " Invalid blockstate '" + stateString + "'.", exception);
        }
    }

    private static String removeLegacySkullPoweredProperty(ResourceLocation blockId, String stateString) {
        String path = blockId.getPath();
        if (!(path.endsWith("_skull") || path.endsWith("_head"))) {
            return stateString;
        }

        int propertiesStart = stateString.indexOf('[');
        if (propertiesStart < 0 || !stateString.endsWith("]")) {
            return stateString;
        }

        String[] properties = stateString.substring(propertiesStart + 1, stateString.length() - 1).split(",");
        List<String> retained = new ArrayList<>(properties.length);
        boolean removed = false;
        for (String property : properties) {
            String trimmed = property.trim();
            if (trimmed.equals("powered=false") || trimmed.equals("powered=true")) {
                removed = true;
            } else if (!trimmed.isEmpty()) {
                retained.add(trimmed);
            }
        }
        if (!removed) {
            return stateString;
        }
        return stateString.substring(0, propertiesStart)
                + (retained.isEmpty() ? "" : "[" + String.join(",", retained) + "]");
    }

    private static String blockNameFromStateString(String stateString) {
        int propertiesStart = stateString.indexOf('[');
        return propertiesStart >= 0 ? stateString.substring(0, propertiesStart) : stateString;
    }

    private SchematicData readMinecraftStructure(MinecraftServer server, String name, CompoundTag root) throws BuildEditException {
        if (!root.contains("size", Tag.TAG_LIST) || !root.contains("palette", Tag.TAG_LIST)
                || !root.contains("blocks", Tag.TAG_LIST)) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.");
        }

        ListTag sizeTag = root.getList("size", Tag.TAG_INT);
        if (sizeTag.size() < 3) {
            throw new BuildEditException("Invalid Minecraft structure NBT file.");
        }

        Dimensions size = new Dimensions(sizeTag.getInt(0), sizeTag.getInt(1), sizeTag.getInt(2));
        validateDecodedDimensions(size, "Minecraft structure");
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        List<ParsedState> palette = readStructurePalette(server, root.getList("palette", Tag.TAG_COMPOUND),
                "Invalid Minecraft structure NBT file.");
        ListTag blockTags = root.getList("blocks", Tag.TAG_COMPOUND);
        List<SchematicBlock> blocks = new ArrayList<>();
        IntCollector carveAirCells = new IntCollector();
        Set<Long> seenPositions = new HashSet<>();
        int rawBlockCount = blockTags.size();
        int nonAirBlockCount = 0;
        int duplicateBlockCount = 0;
        int skippedInvalidBlocks = 0;

        for (int index = 0; index < blockTags.size(); index++) {
            CompoundTag blockTag = blockTags.getCompound(index);
            if (!blockTag.contains("pos", Tag.TAG_LIST) || !blockTag.contains("state", Tag.TAG_INT)) {
                throw new BuildEditException("Corrupt Minecraft structure: block entry " + index
                        + " is missing pos or state.");
            }

            int stateIndex = blockTag.getInt("state");
            if (stateIndex < 0 || stateIndex >= palette.size()) {
                throw new BuildEditException("Corrupt Minecraft structure: block entry " + index
                        + " uses invalid palette index " + stateIndex + ".");
            }

            ListTag pos = blockTag.getList("pos", Tag.TAG_INT);
            if (pos.size() < 3) {
                throw new BuildEditException("Corrupt Minecraft structure: block entry " + index
                        + " has an incomplete position.");
            }

            int x = pos.getInt(0);
            int y = pos.getInt(1);
            int z = pos.getInt(2);
            if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
                throw new BuildEditException("Corrupt Minecraft structure: block entry " + index
                        + " is outside dimensions at [" + x + ", " + y + ", " + z + "].");
            }

            long packed = packLocal(x, y, z);
            if (!seenPositions.add(packed)) {
                throw new BuildEditException("Corrupt Minecraft structure: duplicate block position at ["
                        + x + ", " + y + ", " + z + "].");
            }

            ParsedState parsedState = palette.get(stateIndex);
            if (parsedState.missingId() != null) {
                activeAudit.get().missing(parsedState.missingId());
                continue;
            }
            BlockState state = parsedState.state();
            if (state.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            if (state.isAir()) {
                carveAirCells.add(packLinear(x, y, z, size));
                continue;
            }
            nonAirBlockCount++;

            CompoundTag blockEntityTag = blockTag.contains("nbt", Tag.TAG_COMPOUND)
                    ? blockTag.getCompound("nbt").copy()
                    : null;
            validateBlockEntity(server, state, blockEntityTag, x, y, z);
            blocks.add(new SchematicBlock(x, y, z, state, blockEntityTag));
        }

        if (blocks.isEmpty() && activeAudit.get().missingBlocks().isEmpty()) {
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
        return new SchematicData(name, size, blocks, size.volume(), debugInfo, carveAirCells.toArray());
    }

    private SchematicData readLitematic(MinecraftServer server, String name, CompoundTag root) throws BuildEditException {
        if (!root.contains("Regions", Tag.TAG_COMPOUND)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        CompoundTag regions = root.getCompound("Regions");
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

        for (String regionName : regions.getAllKeys()) {
            CompoundTag region = regions.getCompound(regionName);
            LitematicRegionBounds bounds = litematicRegionBounds(region, regionName);
            long regionVolume = (long) Math.abs(bounds.sizeX()) * Math.abs(bounds.sizeY()) * Math.abs(bounds.sizeZ());
            if (regionVolume > Integer.MAX_VALUE) {
                throw new BuildEditException("Schematic volume " + regionVolume
                        + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
            }
            rawBlockCount += (int) regionVolume;
            if (region.contains("BlockStatePalette", Tag.TAG_LIST)) {
                paletteCount += region.getList("BlockStatePalette", Tag.TAG_COMPOUND).size();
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
        validateDecodedDimensions(size, "Litematica schematic");
        if (size.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Schematic volume " + size.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        Set<Long> emitted = new HashSet<>(decodedBlocks.size() * 2);
        List<SchematicBlock> blocks = new ArrayList<>(decodedBlocks.size());
        IntCollector carveAirCells = new IntCollector();
        int duplicates = 0;
        for (DecodedLitematicBlock decoded : decodedBlocks) {
            int localX = decoded.getX() - minX;
            int localY = decoded.getY() - minY;
            int localZ = decoded.getZ() - minZ;
            long packed = packLocal(localX, localY, localZ);
            if (!emitted.add(packed)) {
                throw new BuildEditException("Corrupt Litematica schematic: overlapping block position at ["
                        + decoded.getX() + ", " + decoded.getY() + ", " + decoded.getZ() + "].");
            }
            if (decoded.missingId() != null) {
                activeAudit.get().missing(decoded.missingId());
                continue;
            }
            if (decoded.state().isAir()) {
                carveAirCells.add(packLinear(localX, localY, localZ, size));
            } else {
                validateBlockEntity(server, decoded.state(), decoded.blockEntityTag(), localX, localY, localZ);
                blocks.add(new SchematicBlock(localX, localY, localZ, decoded.state(), decoded.blockEntityTag()));
            }
        }

        if (blocks.isEmpty() && activeAudit.get().missingBlocks().isEmpty()) {
            throw new BuildEditException("Schematic contains no placeable blocks.");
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
        return new SchematicData(name, size, blocks, size.volume(), debugInfo, carveAirCells.toArray());
    }

    private List<DecodedLitematicBlock> readLitematicRegion(MinecraftServer server, String schematicName,
                                                            String regionName, CompoundTag region,
                                                            LitematicRegionBounds bounds) throws BuildEditException {
        if (!region.contains("BlockStatePalette", Tag.TAG_LIST)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        List<ParsedState> palette = readStructurePalette(server,
                region.getList("BlockStatePalette", Tag.TAG_COMPOUND), "Invalid Litematica schematic file.");
        int width = Math.abs(bounds.sizeX());
        int height = Math.abs(bounds.sizeY());
        int length = Math.abs(bounds.sizeZ());
        long volumeLong = (long) width * height * length;
        if (volumeLong > Integer.MAX_VALUE) {
            throw new BuildEditException("Schematic volume " + volumeLong
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }
        int volume = (int) volumeLong;
        long[] blockStates = region.contains("BlockStates", Tag.TAG_LONG_ARRAY)
                ? region.getLongArray("BlockStates")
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
                        throw new BuildEditException("Corrupt Litematica schematic: region '" + regionName
                                + "' uses invalid palette index " + paletteIndex + " at linear position " + index + ".");
                    }

                    ParsedState parsedState = palette.get(paletteIndex);
                    BlockState state = parsedState.state();
                    if (parsedState.missingId() == null && state.is(Blocks.STRUCTURE_VOID)) {
                        continue;
                    }

                    int regionX = bounds.sizeX() < 0 ? x + bounds.sizeX() + 1 : x;
                    int regionY = bounds.sizeY() < 0 ? y + bounds.sizeY() + 1 : y;
                    int regionZ = bounds.sizeZ() < 0 ? z + bounds.sizeZ() + 1 : z;
                    int schemX = bounds.originX() + regionX;
                    int schemY = bounds.originY() + regionY;
                    int schemZ = bounds.originZ() + regionZ;
                    CompoundTag blockEntityTag = blockEntities.get(packLocal(regionX, regionY, regionZ));
                    blocks.add(new DecodedLitematicBlock(schemX, schemY, schemZ, state,
                            parsedState.missingId(), blockEntityTag));
                }
            }
        }
        return blocks;
    }

    private Map<Long, CompoundTag> litematicBlockEntities(CompoundTag region, LitematicRegionBounds bounds) {
        Map<Long, CompoundTag> blockEntities = new HashMap<>();
        if (!region.contains("TileEntities", Tag.TAG_LIST)) {
            return blockEntities;
        }
        ListTag tileEntities = region.getList("TileEntities", Tag.TAG_COMPOUND);
        for (int index = 0; index < tileEntities.size(); index++) {
            CompoundTag tag = tileEntities.getCompound(index).copy();
            int x = tag.getInt("x");
            int y = tag.getInt("y");
            int z = tag.getInt("z");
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
        if (!region.contains("Position", Tag.TAG_COMPOUND) || !region.contains("Size", Tag.TAG_COMPOUND)) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        CompoundTag position = region.getCompound("Position");
        CompoundTag size = region.getCompound("Size");
        int sizeX = size.getInt("x");
        int sizeY = size.getInt("y");
        int sizeZ = size.getInt("z");
        if (sizeX == 0 || sizeY == 0 || sizeZ == 0) {
            throw new BuildEditException("Invalid Litematica schematic file.");
        }

        int originX = position.getInt("x");
        int originY = position.getInt("y");
        int originZ = position.getInt("z");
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

    private List<ParsedState> readStructurePalette(MinecraftServer server, ListTag paletteTag,
                                                   String invalidMessage) throws BuildEditException {
        if (paletteTag.isEmpty()) {
            throw new BuildEditException(invalidMessage);
        }

        List<ParsedState> palette = new ArrayList<>(paletteTag.size());
        for (int index = 0; index < paletteTag.size(); index++) {
            CompoundTag paletteEntry = paletteTag.getCompound(index);
            if (!paletteEntry.contains("Name", Tag.TAG_STRING)) {
                throw new BuildEditException(invalidMessage);
            }
            String stateString = structureStateString(paletteEntry);
            palette.add(readSchematicState(server, stateString, invalidMessage));
        }
        return palette;
    }

    private static String structureStateString(CompoundTag paletteEntry) {
        StringBuilder builder = new StringBuilder(paletteEntry.getString("Name"));
        if (paletteEntry.contains("Properties", Tag.TAG_COMPOUND)) {
            CompoundTag properties = paletteEntry.getCompound("Properties");
            if (!properties.isEmpty()) {
                builder.append('[');
                boolean first = true;
                for (String key : properties.getAllKeys().stream().sorted().toList()) {
                    if (!first) {
                        builder.append(',');
                    }
                    first = false;
                    builder.append(key).append('=').append(properties.getString(key));
                }
                builder.append(']');
            }
        }
        return builder.toString();
    }

    private static int packLinear(int x, int y, int z, Dimensions size) {
        return x + size.x() * (z + size.z() * y);
    }

    private static void validateDecodedDimensions(Dimensions size, String format) throws BuildEditException {
        if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0) {
            throw new BuildEditException(format + " has invalid dimensions "
                    + size.x() + "x" + size.y() + "x" + size.z() + ".");
        }
        if (size.x() > MAX_HORIZONTAL_DIMENSION || size.y() > MAX_HORIZONTAL_DIMENSION
                || size.z() > MAX_HORIZONTAL_DIMENSION) {
            throw new BuildEditException(format + " has unsafe dimensions "
                    + size.x() + "x" + size.y() + "x" + size.z()
                    + "; no dimension may exceed " + MAX_HORIZONTAL_DIMENSION + ".");
        }
    }

    private static final class IntCollector {
        private int[] values = new int[64];
        private int size;

        private void add(int value) {
            if (size == values.length) {
                int[] grown = new int[values.length * 2];
                System.arraycopy(values, 0, grown, 0, values.length);
                values = grown;
            }
            values[size++] = value;
        }

        private int[] toArray() {
            int[] result = new int[size];
            System.arraycopy(values, 0, result, 0, size);
            return result;
        }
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

    private void validateBlockEntity(MinecraftServer server, BlockState state, CompoundTag tag,
                                     int x, int y, int z) throws BuildEditException {
        if (tag == null) return;
        if (!state.hasBlockEntity()) {
            throw new BuildEditException("Invalid block entity data at [" + x + ", " + y + ", " + z
                    + "]: block " + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + " cannot store block entity data.");
        }
        String rawId = tag.getString("id");
        ResourceLocation id = ResourceLocation.tryParse(rawId);
        if (rawId.isBlank() || id == null || !BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(id)) {
            throw new BuildEditException("Invalid block entity data at [" + x + ", " + y + ", " + z
                    + "]: unknown or missing block entity ID '" + rawId + "'.");
        }
        BlockEntityType<?> type = BuiltInRegistries.BLOCK_ENTITY_TYPE.get(id);
        if (!isValidBlockEntityType(type, state)) {
            throw new BuildEditException("Invalid block entity data at [" + x + ", " + y + ", " + z
                    + "]: " + id + " does not match " + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + ".");
        }
    }

    private static boolean isValidBlockEntityType(BlockEntityType<?> type, BlockState state) {
        if (type.isValid(state)) return true;
        if (!(state.getBlock() instanceof EntityBlock entityBlock)) return false;

        BlockEntity created = null;
        try {
            // Some mod blocks deliberately reuse another mod's block entity type without adding
            // themselves to that type's static valid-block set. The block's own factory is the
            // authoritative compatibility check in that case.
            created = entityBlock.newBlockEntity(BlockPos.ZERO, state);
            return created != null && created.getType() == type;
        } catch (RuntimeException ignored) {
            return false;
        } finally {
            if (created != null) created.setRemoved();
        }
    }

    private record ParsedState(BlockState state, String missingId) {
    }

    private static final class ParseAudit {
        private final Map<String, Long> missingBlocks = new HashMap<>();

        private void missing(String id) {
            if (!missingBlocks.containsKey(id) && missingBlocks.size() >= 4096) {
                throw new IllegalStateException("Schematic contains more than 4096 unknown block IDs.");
            }
            missingBlocks.merge(id, 1L, Long::sum);
        }

        private Map<String, Long> missingBlocks() {
            return Map.copyOf(missingBlocks);
        }
    }

    private record DecodedLitematicBlock(int x, int y, int z, BlockState state, String missingId,
                                          CompoundTag blockEntityTag) {
        private DecodedLitematicBlock {
            blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
        }

        private int getX() {
            return x;
        }

        private int getY() {
            return y;
        }

        private int getZ() {
            return z;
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

    private Path findSchematic(List<BuildEditPaths.LibraryDirectory> directories, String requestedName)
            throws BuildEditException {
        String cleaned = requestedName.trim();
        if (!LibraryFileName.isSafeRequestedName(cleaned)) {
            throw new BuildEditException("Schematic not found or not accessible.");
        }

        for (BuildEditFileType type : BuildEditFileType.requestedTypes(cleaned)) {
            String fileName = type.acceptsFileName(cleaned) ? cleaned : null;
            for (BuildEditPaths.LibraryDirectory directory : BuildEditPaths.directoriesFor(directories, type)) {
                Path root = directory.path();
                for (String extension : fileName == null ? type.extensions() : List.of("")) {
                    Path candidate = root.resolve(fileName == null ? cleaned + extension : fileName).normalize();
                    if (candidate.startsWith(root) && Files.isRegularFile(candidate)) {
                        return candidate;
                    }
                }
            }
        }

        throw new BuildEditException("Schematic not found or not accessible.");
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

    private static String expectedDirectory(String fileName) {
        for (BuildEditFileType type : BuildEditFileType.values()) {
            if (type.acceptsFileName(fileName)) {
                return type.directoryName();
            }
        }
        return "a supported BuildEdit directory";
    }

}

