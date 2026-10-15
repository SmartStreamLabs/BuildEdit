package com.smartstreamlabs.buildedit.path;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import com.smartstreamlabs.buildedit.terrain.TerrainClassifier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Generates a lightweight, terrain-following walking trail rather than an engineered road. */
public final class PathPlanner {
    private static final int DEFAULT_WIDTH = 3;
    private static final int MAX_FILL_DEPTH = 3;
    private static final int MAX_CUT_DEPTH = 2;
    private static final int SURFACE_SEARCH = 32;
    private static final int DETOUR_RADIUS = 4;
    private final TerrainClassifier classifier = new TerrainClassifier();

    public PathPlan plan(ServerLevel level, BlockPos start, BlockPos end) throws BuildEditException {
        double distance = Math.sqrt(start.distSqr(end));
        if (distance < 2.0D) throw new BuildEditException("Path endpoints are too close together.");
        if (distance > 2_048.0D) throw new BuildEditException("Path endpoints are too far apart for a safe preview.");
        long seed = mix(level.getSeed(), start.asLong(), end.asLong());
        int samples = Math.max(2, (int) Math.ceil(distance) + 1);
        Map<Long, Surface> surfaceCache = new HashMap<>();
        List<PathNode> nodes = new ArrayList<>(samples);
        int avoided = 0;
        int skippedWater = 0;
        for (int index = 0; index < samples; index++) {
            double t = index / (double) (samples - 1);
            Vec point = curvePoint(start, end, seed, t);
            Vec tangent = curveTangent(start, end, seed, t);
            Candidate candidate = chooseCandidate(level, surfaceCache, point, tangent, index, samples);
            if (candidate == null) {
                skippedWater++;
                continue;
            }
            if (candidate.offset != 0) avoided++;
            nodes.add(new PathNode(candidate.x, candidate.z, candidate.surface, tangent));
        }
        if (nodes.size() < 2) throw new BuildEditException("Path route is blocked by water or structures.");

        int[] profile = smoothProfile(nodes);
        Map<BlockPos, BlockState> desired = new LinkedHashMap<>();
        for (int index = 0; index < nodes.size(); index++) {
            PathNode node = nodes.get(index);
            int profileY = profile[index];
            applyFootprint(level, surfaceCache, desired, node, profileY, seed, index);
        }
        if (desired.isEmpty()) throw new BuildEditException("Path already matches the natural terrain at this route.");

        int minX = desired.keySet().stream().mapToInt(BlockPos::getX).min().orElse(start.getX());
        int minY = desired.keySet().stream().mapToInt(BlockPos::getY).min().orElse(start.getY());
        int minZ = desired.keySet().stream().mapToInt(BlockPos::getZ).min().orElse(start.getZ());
        int maxX = desired.keySet().stream().mapToInt(BlockPos::getX).max().orElse(minX);
        int maxY = desired.keySet().stream().mapToInt(BlockPos::getY).max().orElse(minY);
        int maxZ = desired.keySet().stream().mapToInt(BlockPos::getZ).max().orElse(minZ);
        BlockPos anchor = new BlockPos(minX, minY, minZ);
        Dimensions size = new Dimensions(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        List<SchematicBlock> solids = new ArrayList<>();
        IntCollector air = new IntCollector();
        for (Map.Entry<BlockPos, BlockState> entry : desired.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            int x = pos.getX() - minX;
            int y = pos.getY() - minY;
            int z = pos.getZ() - minZ;
            if (state.isAir()) air.add(packLinear(x, y, z, size));
            else solids.add(new SchematicBlock(x, y, z, state, null));
        }
        SchematicData schematic = new SchematicData("path/natural/" + seed, size, solids, size.volume(), null, air.toArray());
        return new PathPlan(schematic, anchor, seed, nodes.size(), surfaceCache.size(), desired.size(), avoided, skippedWater);
    }

    private Candidate chooseCandidate(ServerLevel level, Map<Long, Surface> cache, Vec point, Vec tangent,
                                      int sample, int totalSamples) {
        double length = Math.max(0.001D, Math.sqrt(tangent.x * tangent.x + tangent.z * tangent.z));
        double normalX = -tangent.z / length;
        double normalZ = tangent.x / length;
        Candidate best = null;
        for (int offset = -DETOUR_RADIUS; offset <= DETOUR_RADIUS; offset++) {
            int x = (int) Math.round(point.x + normalX * offset);
            int z = (int) Math.round(point.z + normalZ * offset);
            Surface surface = surface(level, cache, x, z);
            if (surface.kind == SurfaceKind.WATER || surface.kind == SurfaceKind.BLOCKED) continue;
            int cost = Math.abs(offset) * 3 + (surface.tree ? 8 : 0);
            if (sample > 0 && sample < totalSamples - 1) cost += Math.abs(surface.y - (best == null ? surface.y : best.surface.y));
            if (best == null || cost < best.cost) best = new Candidate(x, z, offset, cost, surface);
        }
        return best;
    }

    private int[] smoothProfile(List<PathNode> nodes) {
        int[] profile = new int[nodes.size()];
        for (int i = 0; i < profile.length; i++) profile[i] = nodes.get(i).surface.y;
        for (int pass = 0; pass < 2; pass++) {
            int[] next = profile.clone();
            for (int i = 1; i < profile.length - 1; i++) {
                int average = Math.round((profile[i - 1] + profile[i] * 2.0F + profile[i + 1]) / 4.0F);
                next[i] = profile[i] + clamp(average - profile[i], -2, 2);
            }
            profile = next;
        }
        for (int i = 1; i < profile.length; i++) profile[i] = profile[i - 1] + clamp(profile[i] - profile[i - 1], -1, 1);
        for (int i = profile.length - 2; i >= 0; i--) profile[i] = profile[i + 1] + clamp(profile[i] - profile[i + 1], -1, 1);
        return profile;
    }

    private void applyFootprint(ServerLevel level, Map<Long, Surface> cache, Map<BlockPos, BlockState> desired,
                                PathNode node, int profileY, long seed, int sample) {
        double length = Math.max(0.001D, Math.sqrt(node.tangent.x * node.tangent.x + node.tangent.z * node.tangent.z));
        double normalX = -node.tangent.z / length;
        double normalZ = node.tangent.x / length;
        int halfWidth = DEFAULT_WIDTH / 2;
        if (noise(seed, sample / 5, 17) > 0.88D) halfWidth++;
        for (int lateral = -halfWidth; lateral <= halfWidth; lateral++) {
            int x = (int) Math.round(node.x + normalX * lateral);
            int z = (int) Math.round(node.z + normalZ * lateral);
            Surface surface = surface(level, cache, x, z);
            if (surface.kind != SurfaceKind.NATURAL || surface.tree) continue;
            int targetY = profileY;
            int difference = targetY - surface.y;
            if (difference > MAX_FILL_DEPTH || difference < -MAX_CUT_DEPTH) continue;
            if (difference > 0) {
                for (int y = surface.y + 1; y < targetY; y++) put(level, desired, new BlockPos(x, y, z), surface.filler);
            } else if (difference < 0) {
                for (int y = targetY + 1; y <= surface.y; y++) put(level, desired, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
            clearVegetation(level, desired, x, Math.max(surface.y, targetY) + 1, z);
            boolean edge = Math.abs(lateral) == halfWidth;
            put(level, desired, new BlockPos(x, targetY, z), material(seed, x, z, edge));
        }
    }

    private static void clearVegetation(ServerLevel level, Map<BlockPos, BlockState> desired, int x, int fromY, int z) {
        for (int y = fromY; y <= fromY + 2; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.canBeReplaced() && !state.isAir()) put(level, desired, pos, Blocks.AIR.defaultBlockState());
        }
    }

    private Surface surface(ServerLevel level, Map<Long, Surface> cache, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        Surface cached = cache.get(key);
        if (cached != null) return cached;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        boolean tree = false;
        for (int y = top, min = Math.max(level.getMinBuildHeight(), top - SURFACE_SEARCH); y >= min; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            TerrainClassifier.Kind kind = classifier.classify(level, pos, state);
            if (kind == TerrainClassifier.Kind.VEGETATION) continue;
            if (kind == TerrainClassifier.Kind.TREE) { tree = true; continue; }
            Surface result;
            if (kind == TerrainClassifier.Kind.WATER) result = new Surface(y, state, state, false, SurfaceKind.WATER);
            else if (kind == TerrainClassifier.Kind.NATURAL) result = new Surface(y, state, filler(level, pos, state), tree, SurfaceKind.NATURAL);
            else result = new Surface(y, state, state, tree, SurfaceKind.BLOCKED);
            cache.put(key, result);
            return result;
        }
        Surface result = new Surface(top, Blocks.AIR.defaultBlockState(), Blocks.DIRT.defaultBlockState(), tree, SurfaceKind.BLOCKED);
        cache.put(key, result);
        return result;
    }

    private BlockState filler(ServerLevel level, BlockPos surface, BlockState fallback) {
        for (int depth = 1; depth <= 4; depth++) {
            BlockPos below = surface.below(depth);
            BlockState state = level.getBlockState(below);
            if (classifier.isNatural(level, below, state)) return state;
        }
        return fallback;
    }

    private static BlockState material(long seed, int x, int z, boolean edge) {
        double value = noise(seed, Math.floorDiv(x, 4), Math.floorDiv(z, 4));
        if (edge) return value < 0.52D ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.DIRT_PATH.defaultBlockState();
        if (value < 0.56D) return Blocks.DIRT_PATH.defaultBlockState();
        if (value < 0.77D) return Blocks.COARSE_DIRT.defaultBlockState();
        if (value < 0.96D) return Blocks.GRAVEL.defaultBlockState();
        return Blocks.ANDESITE.defaultBlockState();
    }

    private static Vec curvePoint(BlockPos start, BlockPos end, long seed, double t) {
        double dx = end.getX() - start.getX(); double dz = end.getZ() - start.getZ();
        double distance = Math.max(1.0D, Math.sqrt(dx * dx + dz * dz));
        double curve = (noise(seed, 1, 2) - 0.5D) * Math.min(10.0D, distance * 0.14D);
        double controlX = (start.getX() + end.getX()) * 0.5D - dz / distance * curve;
        double controlZ = (start.getZ() + end.getZ()) * 0.5D + dx / distance * curve;
        double one = 1.0D - t;
        return new Vec(one * one * start.getX() + 2 * one * t * controlX + t * t * end.getX(),
                one * one * start.getZ() + 2 * one * t * controlZ + t * t * end.getZ());
    }

    private static Vec curveTangent(BlockPos start, BlockPos end, long seed, double t) {
        Vec before = curvePoint(start, end, seed, Math.max(0.0D, t - 0.01D));
        Vec after = curvePoint(start, end, seed, Math.min(1.0D, t + 0.01D));
        return new Vec(after.x - before.x, after.z - before.z);
    }

    private static void put(ServerLevel level, Map<BlockPos, BlockState> desired, BlockPos pos, BlockState state) { if (!level.getBlockState(pos).equals(state)) desired.put(pos, state); }
    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private static int packLinear(int x, int y, int z, Dimensions size) { return x + size.x() * (z + size.z() * y); }
    private static long mix(long a, long b, long c) { long value = a ^ Long.rotateLeft(b, 19) ^ Long.rotateLeft(c, 41); value ^= value >>> 33; value *= 0xff51afd7ed558ccdL; return value ^ value >>> 33; }
    private static double noise(long seed, int x, int z) { long value = mix(seed, ((long) x << 32) ^ (z & 0xFFFFFFFFL), 0x9E3779B97F4A7C15L); return (value >>> 11) * 0x1.0p-53; }

    private enum SurfaceKind { NATURAL, WATER, BLOCKED }
    private record Vec(double x, double z) { }
    private record Surface(int y, BlockState top, BlockState filler, boolean tree, SurfaceKind kind) { }
    private record Candidate(int x, int z, int offset, int cost, Surface surface) { }
    private record PathNode(int x, int z, Surface surface, Vec tangent) { }
    private static final class IntCollector { private int[] values = new int[128]; private int size; private void add(int value) { if (size == values.length) { int[] grown = new int[values.length * 2]; System.arraycopy(values, 0, grown, 0, values.length); values = grown; } values[size++] = value; } private int[] toArray() { int[] out = new int[size]; System.arraycopy(values, 0, out, 0, size); return out; } }
}
