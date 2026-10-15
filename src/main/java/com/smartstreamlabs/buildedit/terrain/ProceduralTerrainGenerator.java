package com.smartstreamlabs.buildedit.terrain;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ProceduralTerrainGenerator {
    private ProceduralTerrainGenerator() {
    }

    public static SchematicData generate(ServerPlayer player, TerrainType type, TerrainSettings settings)
            throws BuildEditException {
        validate(settings);
        TerrainNoise noise = new TerrainNoise(settings.seed());
        TerrainBlocks blocks = TerrainBlocks.forPlayer(player, settings.variant());
        TerrainCanvas canvas = new TerrainCanvas(settings.width(), settings.height(), settings.depth());

        switch (type) {
            case MOUNTAIN -> generateMountain(canvas, noise, blocks, settings, settings.variant());
            case VOLCANO -> generateMountain(canvas, noise, blocks, settings, "volcano");
            case CAVE -> generateCave(canvas, noise, blocks, settings);
            case CLIFF -> generateCliff(canvas, noise, blocks, settings);
            case CRATER -> generateCrater(canvas, noise, blocks, settings);
            case ISLAND -> generateIsland(canvas, noise, blocks, settings);
            case CANYON -> generateCanyon(canvas, noise, blocks, settings);
            case RIVER -> generateRiver(canvas, noise, blocks, settings);
        }

        List<SchematicBlock> schematicBlocks = canvas.blocks();
        if (schematicBlocks.isEmpty()) {
            throw new BuildEditException("Generated terrain contains no placeable blocks.");
        }

        String name = "terrain/" + type.commandName() + "/" + settings.variant().toLowerCase(Locale.ROOT)
                + "/" + settings.seed();
        return new SchematicData(name,
                new Dimensions(settings.width(), settings.height(), settings.depth()),
                schematicBlocks,
                (long) settings.width() * settings.height() * settings.depth());
    }

    private static void validate(TerrainSettings settings) throws BuildEditException {
        if (settings.width() < 8 || settings.height() < 6 || settings.depth() < 8) {
            throw new BuildEditException("Terrain size is too small.");
        }
        long volume = (long) settings.width() * settings.height() * settings.depth();
        if (volume > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Terrain volume " + volume
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }
    }

    private static void generateMountain(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                         TerrainSettings settings, String variant) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        double centerX = (width - 1) * 0.5D;
        double centerZ = (depth - 1) * 0.5D;
        double radiusX = width * 0.48D;
        double radiusZ = depth * 0.48D;
        boolean volcano = variant.equals("volcano") || variant.equals("active") || variant.equals("dormant");
        boolean snowy = variant.equals("snowy");
        boolean rocky = variant.equals("rocky");
        int[] tops = new int[width * depth];

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double dx = (x - centerX) / radiusX;
                double dz = (z - centerZ) / radiusZ;
                double distance = Math.sqrt(dx * dx + dz * dz);
                double falloff = clamp01(1.0D - distance);
                double ridge = noise.ridged(x * 0.055D, z * 0.055D, 4);
                double rolling = noise.fractalPerlin(x * 0.035D, z * 0.035D, 4);
                double simplex = noise.fractalSimplex(x * 0.025D, z * 0.025D, 3);
                double shaped = Math.pow(falloff, volcano ? 1.25D : 1.65D);
                double column = 2.0D + height * 0.86D * shaped
                        * (0.72D + ridge * 0.34D + rolling * settings.roughness() * 0.22D)
                        + simplex * settings.roughness() * 5.0D;

                if (volcano && distance < 0.28D) {
                    double crater = clamp01((0.28D - distance) / 0.28D);
                    column -= crater * crater * height * 0.42D;
                }

                int top = clamp((int) Math.round(column), 1, height - 2);
                tops[x * depth + z] = top;
                int lavaLevel = clamp((int) (height * 0.54D), 2, height - 4);

                for (int y = 0; y <= top; y++) {
                    if (!volcano && y < top - 4 && shouldCarveCave(noise, settings, x, y, z)) {
                        continue;
                    }
                    if (volcano && distance < 0.17D && y > lavaLevel) {
                        continue;
                    }
                    BlockState state = mountainState(blocks, y, top, settings.snowHeight(), snowy, rocky, volcano);
                    canvas.set(x, y, z, state);
                }

                if (volcano && distance < 0.17D) {
                    canvas.set(x, lavaLevel, z, blocks.lava);
                    if (noise.random01(x, lavaLevel, z) > 0.72D) {
                        canvas.set(x, lavaLevel + 1, z, blocks.magma);
                    }
                }
            }
        }

        if (!volcano && settings.treeDensity() > 0.0D) {
            for (int x = 3; x < width - 3; x++) {
                for (int z = 3; z < depth - 3; z++) {
                    int top = tops[x * depth + z];
                    if (top <= 3 || top >= height - 8 || top > settings.snowHeight() + 3) {
                        continue;
                    }
                    double chance = settings.treeDensity() * (snowy ? 0.45D : 1.0D);
                    if (noise.random01(x, top, z) < chance) {
                        placeTree(canvas, blocks, noise, x, top + 1, z, snowy || top > settings.snowHeight());
                    }
                }
            }
        }
    }

    private static BlockState mountainState(TerrainBlocks blocks, int y, int top, int snowHeight,
                                            boolean snowy, boolean rocky, boolean volcano) {
        int depth = top - y;
        if (volcano) {
            if (depth == 0) {
                return y > snowHeight ? blocks.darkRock : blocks.basalt;
            }
            if (depth < 4) {
                return blocks.blackstone;
            }
            return y < 8 ? blocks.deepslate : blocks.stone;
        }
        if ((snowy || top >= snowHeight) && depth == 0) {
            return blocks.snow;
        }
        if (!rocky && depth == 0 && top < snowHeight) {
            return blocks.top;
        }
        if (!rocky && depth <= 3 && top < snowHeight) {
            return blocks.soil;
        }
        if (y < 10) {
            return blocks.deepslate;
        }
        return depth % 5 == 0 ? blocks.secondaryStone : blocks.stone;
    }

    private static void generateCave(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                     TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        boolean giant = settings.variant().equals("giant");
        boolean lush = settings.variant().equals("lush");
        boolean deep = settings.variant().equals("deep");
        double inner = giant ? 0.28D : 0.42D;
        double centerX = (width - 1) * 0.5D;
        double centerY = (height - 1) * 0.52D;
        double centerZ = (depth - 1) * 0.5D;

        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) {
                    double dx = (x - centerX) / (width * 0.49D);
                    double dy = (y - centerY) / (height * 0.43D);
                    double dz = (z - centerZ) / (depth * 0.49D);
                    double ellipsoid = dx * dx + dy * dy + dz * dz;
                    if (ellipsoid > 1.0D) {
                        continue;
                    }
                    double wallNoise = noise.fractalSimplex(x * 0.07D, z * 0.07D + y * 0.021D, 4) * 0.1D;
                    double ribs = noise.ridged(x * 0.11D + y * 0.01D, z * 0.11D, 3);
                    boolean wall = ellipsoid > inner + wallNoise || ribs > 0.88D && ellipsoid > inner * 0.72D;
                    boolean floor = y < height * 0.18D && ellipsoid < 0.95D;
                    if (!wall && !floor) {
                        continue;
                    }

                    BlockState state;
                    if (lush && floor && y > 1 && noise.random01(x, y, z) < 0.32D) {
                        state = blocks.moss;
                    } else if (deep || y < height * 0.22D) {
                        state = blocks.deepslate;
                    } else {
                        state = noise.random01(x, y, z) < 0.18D ? blocks.secondaryStone : blocks.stone;
                    }
                    if (isOrePocket(noise, x, y, z, settings)) {
                        state = oreState(blocks, noise, x, y, z);
                    }
                    canvas.set(x, y, z, state);
                }
            }
        }

        int poolY = Math.max(1, (int) (height * 0.12D));
        for (int x = width / 3; x < width * 2 / 3; x++) {
            for (int z = depth / 3; z < depth * 2 / 3; z++) {
                if (noise.random01(x, poolY, z) < (lush ? 0.78D : 0.28D)) {
                    canvas.set(x, poolY, z, lush ? blocks.water : blocks.lava);
                }
            }
        }
    }

    private static void generateCliff(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                      TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        boolean snowy = settings.variant().equals("snowy");

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double face = width * (0.38D + noise.fractalSimplex(z * 0.035D, 4.0D, 3) * 0.13D);
                double edge = clamp01((face - x) / Math.max(1.0D, width * 0.18D));
                double rough = noise.ridged(x * 0.07D, z * 0.07D, 4);
                int top = clamp((int) (height * (0.18D + edge * 0.72D) + rough * 7.0D), 1, height - 2);
                for (int y = 0; y <= top; y++) {
                    int depthFromTop = top - y;
                    BlockState state = depthFromTop == 0 && edge > 0.75D
                            ? (snowy ? blocks.snow : blocks.top)
                            : y < 8 ? blocks.deepslate : blocks.stone;
                    if (depthFromTop > 0 && depthFromTop < 4 && edge > 0.8D && !snowy) {
                        state = blocks.soil;
                    }
                    canvas.set(x, y, z, state);
                }
            }
        }
    }

    private static void generateCrater(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                       TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        double centerX = (width - 1) * 0.5D;
        double centerZ = (depth - 1) * 0.5D;
        double radius = Math.min(width, depth) * 0.46D;
        boolean lava = settings.variant().equals("lava");
        boolean water = settings.variant().equals("water");
        int poolY = Math.max(1, height / 8);

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double distance = Math.sqrt(square((x - centerX) / radius) + square((z - centerZ) / radius));
                if (distance > 1.12D) {
                    continue;
                }
                double rim = Math.exp(-square((distance - 0.72D) * 5.0D));
                double bowl = clamp01(1.0D - distance / 0.75D);
                double rough = noise.fractalPerlin(x * 0.07D, z * 0.07D, 3) * settings.roughness();
                int top = clamp((int) (height * 0.12D + rim * height * 0.38D - bowl * height * 0.18D + rough * 4.0D),
                        1, height - 2);
                for (int y = 0; y <= top; y++) {
                    BlockState state = y == top && distance > 0.76D ? blocks.top : blocks.stone;
                    if (y < 5) {
                        state = blocks.deepslate;
                    }
                    canvas.set(x, y, z, state);
                }
                if (distance < 0.42D && (lava || water)) {
                    canvas.set(x, poolY, z, lava ? blocks.lava : blocks.water);
                }
            }
        }
    }

    private static void generateIsland(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                       TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        double centerX = (width - 1) * 0.5D;
        double centerZ = (depth - 1) * 0.5D;
        int baseY = Math.max(4, height / 3);
        boolean snowy = settings.variant().equals("snowy");

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double dx = (x - centerX) / (width * 0.48D);
                double dz = (z - centerZ) / (depth * 0.48D);
                double distance = Math.sqrt(dx * dx + dz * dz);
                double falloff = clamp01(1.0D - distance);
                if (falloff <= 0.0D) {
                    continue;
                }
                double ridge = noise.ridged(x * 0.055D, z * 0.055D, 4);
                int top = clamp((int) (baseY + height * 0.3D * Math.pow(falloff, 1.8D) + ridge * 5.0D), baseY, height - 6);
                int bottom = clamp((int) (baseY - height * 0.5D * Math.pow(falloff, 0.7D)), 0, top);
                for (int y = bottom; y <= top; y++) {
                    int depthFromTop = top - y;
                    BlockState state = depthFromTop == 0 ? (snowy ? blocks.snow : blocks.top)
                            : depthFromTop < 4 ? blocks.soil : blocks.stone;
                    canvas.set(x, y, z, state);
                }
                if (!snowy && noise.random01(x, top, z) < settings.treeDensity() * 1.4D && top < height - 8) {
                    placeTree(canvas, blocks, noise, x, top + 1, z, false);
                }
            }
        }
    }

    private static void generateCanyon(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                       TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        boolean river = settings.variant().equals("river");

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double center = width * (0.5D + noise.fractalSimplex(z * 0.028D, 12.0D, 3) * 0.18D);
                double dist = Math.abs(x - center) / Math.max(1.0D, width * 0.5D);
                double walls = clamp01((dist - 0.16D) / 0.62D);
                double strata = Math.sin(z * 0.13D + x * 0.04D) * 2.0D;
                int top = clamp((int) (height * (0.12D + walls * 0.68D) + strata
                        + noise.ridged(x * 0.06D, z * 0.06D, 3) * 5.0D), 1, height - 2);
                for (int y = 0; y <= top; y++) {
                    BlockState state = canyonState(blocks, y);
                    canvas.set(x, y, z, state);
                }
                if (river && Math.abs(x - center) < width * 0.08D) {
                    canvas.set(x, Math.max(1, height / 12), z, blocks.water);
                }
            }
        }
    }

    private static void generateRiver(TerrainCanvas canvas, TerrainNoise noise, TerrainBlocks blocks,
                                      TerrainSettings settings) {
        int width = canvas.width;
        int height = canvas.height;
        int depth = canvas.depth;
        int base = Math.max(2, height / 8);
        double riverWidth = settings.variant().equals("wide") ? width * 0.18D : width * 0.11D;

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double center = width * (0.5D + noise.fractalSimplex(z * 0.025D, 8.0D, 4) * 0.24D);
                double distance = Math.abs(x - center);
                int top = base + (int) Math.round(noise.fractalPerlin(x * 0.08D, z * 0.08D, 3) * 2.0D);
                boolean channel = distance < riverWidth;
                boolean bank = distance < riverWidth + 4.0D;
                int groundTop = channel ? Math.max(1, top - 2) : top;
                for (int y = 0; y <= groundTop; y++) {
                    canvas.set(x, y, z, channel || bank ? blocks.sand : blocks.top);
                }
                if (channel) {
                    canvas.set(x, groundTop + 1, z, blocks.water);
                    canvas.set(x, groundTop + 2, z, blocks.water);
                } else if (settings.variant().equals("lush")
                        && noise.random01(x, top, z) < settings.treeDensity() * 0.65D
                        && top < height - 8) {
                    placeTree(canvas, blocks, noise, x, top + 1, z, false);
                }
            }
        }
    }

    private static BlockState canyonState(TerrainBlocks blocks, int y) {
        int layer = Math.floorMod(y / 3, 5);
        return switch (layer) {
            case 0 -> blocks.redSand;
            case 1 -> blocks.terracotta;
            case 2 -> blocks.sand;
            case 3 -> blocks.secondaryStone;
            default -> blocks.stone;
        };
    }

    private static boolean shouldCarveCave(TerrainNoise noise, TerrainSettings settings, int x, int y, int z) {
        double value = noise.fractalSimplex(x * 0.075D + y * 0.013D, z * 0.075D, 3);
        return value > 0.62D - settings.caveDensity() * 0.18D;
    }

    private static boolean isOrePocket(TerrainNoise noise, int x, int y, int z, TerrainSettings settings) {
        if (y > settings.height() * 0.55D) {
            return false;
        }
        double ore = noise.ridged(x * 0.19D + y * 0.035D, z * 0.19D, 2);
        return ore > 0.94D && noise.random01(x, y, z) < 0.16D;
    }

    private static BlockState oreState(TerrainBlocks blocks, TerrainNoise noise, int x, int y, int z) {
        double pick = noise.random01(x + 17, y, z - 11);
        if (pick < 0.32D) {
            return blocks.coalOre;
        }
        if (pick < 0.66D) {
            return blocks.ironOre;
        }
        return blocks.copperOre;
    }

    private static void placeTree(TerrainCanvas canvas, TerrainBlocks blocks, TerrainNoise noise,
                                  int x, int y, int z, boolean spruce) {
        int trunkHeight = spruce ? 5 + (int) (noise.random01(x, y, z) * 3.0D) : 4 + (int) (noise.random01(x, y, z) * 2.0D);
        if (y + trunkHeight + 2 >= canvas.height) {
            return;
        }
        BlockState log = spruce ? blocks.spruceLog : blocks.oakLog;
        BlockState leaves = spruce ? blocks.spruceLeaves : blocks.oakLeaves;
        for (int dy = 0; dy < trunkHeight; dy++) {
            canvas.set(x, y + dy, z, log);
        }
        int crownBase = y + trunkHeight - 2;
        for (int dy = 0; dy <= 3; dy++) {
            int radius = spruce ? Math.max(1, 3 - dy) : dy == 3 ? 1 : 2;
            for (int ox = -radius; ox <= radius; ox++) {
                for (int oz = -radius; oz <= radius; oz++) {
                    if (Math.abs(ox) + Math.abs(oz) > radius + 1) {
                        continue;
                    }
                    if (noise.random01(x + ox, crownBase + dy, z + oz) < 0.08D) {
                        continue;
                    }
                    canvas.set(x + ox, crownBase + dy, z + oz, leaves);
                }
            }
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp01(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    private static double square(double value) {
        return value * value;
    }

    private static final class TerrainCanvas {
        private final int width;
        private final int height;
        private final int depth;
        private final Map<Long, SchematicBlock> blocks = new LinkedHashMap<>();

        private TerrainCanvas(int width, int height, int depth) {
            this.width = width;
            this.height = height;
            this.depth = depth;
        }

        private void set(int x, int y, int z, BlockState state) {
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= depth || state.isAir()) {
                return;
            }
            blocks.put(pack(x, y, z), new SchematicBlock(x, y, z, state, null));
        }

        private List<SchematicBlock> blocks() {
            return new ArrayList<>(blocks.values());
        }

        private static long pack(int x, int y, int z) {
            return ((long) x & 0x3FFFFFFL) << 38
                    | ((long) z & 0x3FFFFFFL) << 12
                    | (long) (y & 0xFFFL);
        }
    }

    private record TerrainBlocks(
            BlockState top,
            BlockState soil,
            BlockState stone,
            BlockState secondaryStone,
            BlockState deepslate,
            BlockState snow,
            BlockState water,
            BlockState lava,
            BlockState magma,
            BlockState basalt,
            BlockState blackstone,
            BlockState darkRock,
            BlockState moss,
            BlockState sand,
            BlockState redSand,
            BlockState terracotta,
            BlockState oakLog,
            BlockState oakLeaves,
            BlockState spruceLog,
            BlockState spruceLeaves,
            BlockState coalOre,
            BlockState ironOre,
            BlockState copperOre
    ) {
        private static TerrainBlocks forPlayer(ServerPlayer player, String variant) {
            String biome = player.level().getBiome(BlockPos.containing(player.position()))
                    .unwrapKey()
                    .map(key -> key.location().getPath())
                    .orElse("");
            boolean dry = biome.contains("desert") || biome.contains("badlands") || biome.contains("savanna");
            boolean cold = biome.contains("snow") || biome.contains("ice") || biome.contains("frozen")
                    || biome.contains("jagged") || biome.contains("grove");
            List<BlockState> configured = configuredPalette();

            BlockState top = configured.size() > 0 ? configured.get(0)
                    : dry ? Blocks.SAND.defaultBlockState()
                    : Blocks.GRASS_BLOCK.defaultBlockState();
            BlockState soil = configured.size() > 1 ? configured.get(1)
                    : dry ? Blocks.SANDSTONE.defaultBlockState()
                    : Blocks.DIRT.defaultBlockState();
            BlockState stone = configured.size() > 2 ? configured.get(2)
                    : Blocks.STONE.defaultBlockState();

            if (variant.equals("snowy") || cold) {
                top = Blocks.SNOW_BLOCK.defaultBlockState();
            }
            if (variant.equals("lush")) {
                top = Blocks.MOSS_BLOCK.defaultBlockState();
            }

            return new TerrainBlocks(
                    top,
                    soil,
                    stone,
                    Blocks.ANDESITE.defaultBlockState(),
                    Blocks.DEEPSLATE.defaultBlockState(),
                    Blocks.SNOW_BLOCK.defaultBlockState(),
                    Blocks.WATER.defaultBlockState(),
                    Blocks.LAVA.defaultBlockState(),
                    Blocks.MAGMA_BLOCK.defaultBlockState(),
                    Blocks.BASALT.defaultBlockState(),
                    Blocks.BLACKSTONE.defaultBlockState(),
                    Blocks.OBSIDIAN.defaultBlockState(),
                    Blocks.MOSS_BLOCK.defaultBlockState(),
                    Blocks.SAND.defaultBlockState(),
                    Blocks.RED_SAND.defaultBlockState(),
                    Blocks.TERRACOTTA.defaultBlockState(),
                    Blocks.OAK_LOG.defaultBlockState(),
                    Blocks.OAK_LEAVES.defaultBlockState(),
                    Blocks.SPRUCE_LOG.defaultBlockState(),
                    Blocks.SPRUCE_LEAVES.defaultBlockState(),
                    Blocks.COAL_ORE.defaultBlockState(),
                    Blocks.IRON_ORE.defaultBlockState(),
                    Blocks.COPPER_ORE.defaultBlockState()
            );
        }

        private static List<BlockState> configuredPalette() {
            String configured = BuildEditConfig.terrainBlockPalette();
            if (configured.isBlank()) {
                return List.of();
            }

            List<BlockState> states = new ArrayList<>();
            for (String token : configured.split(",")) {
                String id = token.trim();
                if (id.isEmpty()) {
                    continue;
                }
                try {
                    Block block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                    if (block != null && block != Blocks.AIR) {
                        states.add(block.defaultBlockState());
                    }
                } catch (Exception ignored) {
                }
            }
            return states;
        }
    }
}

