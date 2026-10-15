package com.smartstreamlabs.buildedit.cityroad;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds urban road geometry as a normal BuildEdit delta; it never edits the world directly. */
public final class CityRoadPlanner {
    private static final int MAX_LENGTH = 4_096;
    private static final int MAX_BLOCKS = 600_000;

    public CityRoadPlan plan(ServerLevel level, ForestSelectionManager.Endpoints endpoints, CityRoadSettings settings)
            throws BuildEditException {
        settings.validate();
        if (endpoints == null || endpoints.pos1() == null || endpoints.pos2() == null) throw new BuildEditException("Set Pos1 and Pos2 with the BuildEdit Selection Axe first.");
        double distance = horizontalDistance(endpoints.pos1(), endpoints.pos2());
        if (distance < 4 || distance > MAX_LENGTH) throw new BuildEditException("CityRoad endpoint distance must be from 4 to " + MAX_LENGTH + " blocks.");
        Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
        List<Sample> route = route(level, endpoints.pos1(), endpoints.pos2(), settings);
        if (settings.intersection() == CityRoadIntersection.ROUNDABOUT) {
            addRoundabout(level, changes, endpoints, settings);
        } else {
            addSegment(level, changes, route, settings);
        }
        if (changes.isEmpty()) throw new BuildEditException("CityRoad produced no changes at the selected route.");
        if (changes.size() > MAX_BLOCKS) throw new BuildEditException("CityRoad preview exceeds the " + MAX_BLOCKS + " block safety limit.");
        BlockPos min = min(changes.keySet()); BlockPos max = max(changes.keySet());
        Dimensions dimensions = new Dimensions(max.getX() - min.getX() + 1, max.getY() - min.getY() + 1, max.getZ() - min.getZ() + 1);
        List<SchematicBlock> blocks = changes.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()).thenComparingInt(e -> e.getKey().getX()).thenComparingInt(e -> e.getKey().getZ()))
                .map(e -> new SchematicBlock(e.getKey().getX() - min.getX(), e.getKey().getY() - min.getY(), e.getKey().getZ() - min.getZ(), e.getValue(), null)).toList();
        return new CityRoadPlan(new SchematicData("cityroad/" + settings.preset().name().toLowerCase() + "/" + settings.seed(), dimensions, blocks, dimensions.volume()), min, blocks.size(), route.size(), settings.intersection() == CityRoadIntersection.ROUNDABOUT);
    }

    private static List<Sample> route(ServerLevel level, BlockPos start, BlockPos end, CityRoadSettings settings) {
        int steps = Math.max(2, (int) Math.ceil(horizontalDistance(start, end)) + 1);
        List<Sample> out = new ArrayList<>(steps);
        double dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        double horizontal = Math.max(1D, Math.sqrt(dx * dx + dz * dz));
        double curve = settings.curved() ? ((mix(settings.seed()) & 1) == 0 ? 1 : -1) * Math.min(10D, horizontal * .10D) : 0D;
        for (int i = 0; i < steps; i++) {
            double t = i / (double) (steps - 1), one = 1 - t;
            double controlX = (start.getX() + end.getX()) / 2D - dz / horizontal * curve;
            double controlZ = (start.getZ() + end.getZ()) / 2D + dx / horizontal * curve;
            int x = (int) Math.round(one * one * start.getX() + 2 * one * t * controlX + t * t * end.getX());
            int z = (int) Math.round(one * one * start.getZ() + 2 * one * t * controlZ + t * t * end.getZ());
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            out.add(new Sample(x, y, z, dx / horizontal, dz / horizontal, i));
        }
        smoothHeights(out);
        return out;
    }

    private static void smoothHeights(List<Sample> samples) {
        for (int pass = 0; pass < 2; pass++) for (int i = 1; i < samples.size() - 1; i++) samples.get(i).y = Math.round((samples.get(i - 1).y + samples.get(i).y * 2F + samples.get(i + 1).y) / 4F);
        for (int i = 1; i < samples.size(); i++) samples.get(i).y = samples.get(i - 1).y + clamp(samples.get(i).y - samples.get(i - 1).y, -1, 1);
    }

    private static void addSegment(ServerLevel level, Map<BlockPos, BlockState> changes, List<Sample> route, CityRoadSettings s) {
        int halfRoad = s.lanes() * s.laneWidth() / 2;
        BlockState road = state(s.roadBlockId()), sidewalk = state(s.sidewalkBlockId()), bike = state(s.bikeBlockId()), curb = state(s.curbBlockId()), marking = state(s.markingBlockId()), median = state(s.medianBlockId());
        for (Sample sample : route) {
            double nx = -sample.dz, nz = sample.dx;
            for (int lateral = -halfRoad; lateral <= halfRoad; lateral++) {
                BlockPos p = offset(sample, nx, nz, lateral);
                put(changes, p, lateral == 0 && s.median() ? median : road);
                if (s.lanes() > 1 && lateral != 0 && Math.floorMod(lateral, s.laneWidth()) == 0 && Math.floorMod(sample.index, 7) < 3) put(changes, p.above(), marking);
            }
            int edge = halfRoad + 1;
            for (int side : new int[]{-1, 1}) {
                if (s.sidewalks()) for (int n = 0; n < 2; n++) put(changes, offset(sample, nx, nz, side * (edge + n)), sidewalk);
                if (s.bikeLanes()) for (int n = 0; n < 2; n++) put(changes, offset(sample, nx, nz, side * (edge + 2 + n)), bike);
                put(changes, offset(sample, nx, nz, side * edge), curb);
                if (s.streetlights() && sample.index % 16 == 0) lamp(changes, offset(sample, nx, nz, side * (edge + 4)));
                if (s.roadsideTrees() && sample.index % 24 == 4) tree(changes, offset(sample, nx, nz, side * (edge + 7)));
            }
        }
    }

    private static void addRoundabout(ServerLevel level, Map<BlockPos, BlockState> changes, ForestSelectionManager.Endpoints endpoints, CityRoadSettings s) {
        BlockPos center = new BlockPos((endpoints.pos1().getX() + endpoints.pos2().getX()) / 2, 0, (endpoints.pos1().getZ() + endpoints.pos2().getZ()) / 2);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ()) - 1;
        center = center.atY(y);
        int outer = s.roundaboutDiameter() / 2, inner = Math.max(3, outer - Math.max(3, s.laneWidth() + 1));
        BlockState road = state(s.roadBlockId()), island = state(s.medianBlockId()), curb = state(s.curbBlockId()), sidewalk = state(s.sidewalkBlockId());
        for (int x = -outer - 3; x <= outer + 3; x++) for (int z = -outer - 3; z <= outer + 3; z++) {
            double d = Math.sqrt(x * x + z * z); BlockPos p = center.offset(x, 0, z);
            if (d <= inner - 1) put(changes, p, island);
            else if (d <= inner || d >= outer - 1 && d <= outer) put(changes, p, curb);
            else if (d < outer - 1) put(changes, p, road);
            else if (d <= outer + 2) put(changes, p, sidewalk);
        }
        // Two selected endpoints become clear approach roads that stop at the ring rather than cutting through it.
        addApproach(level, changes, endpoints.pos1(), center, outer, s); addApproach(level, changes, endpoints.pos2(), center, outer, s);
        if (s.streetlights()) for (int degrees = 0; degrees < 360; degrees += 45) lamp(changes, center.offset((int) Math.round((outer + 3) * Math.cos(Math.toRadians(degrees))), 0, (int) Math.round((outer + 3) * Math.sin(Math.toRadians(degrees)))));
        if (s.roadsideTrees()) tree(changes, center);
    }

    private static void addApproach(ServerLevel level, Map<BlockPos, BlockState> changes, BlockPos from, BlockPos center, int radius, CityRoadSettings s) {
        double dx = center.getX() - from.getX(), dz = center.getZ() - from.getZ(), length = Math.max(1, Math.sqrt(dx * dx + dz * dz));
        int stop = Math.max(0, (int) length - radius + 2), half = s.lanes() * s.laneWidth() / 2;
        for (int i = 0; i < stop; i++) { double t = i / length, nx = -dz / length, nz = dx / length; int x = (int) Math.round(from.getX() + dx * t), z = (int) Math.round(from.getZ() + dz * t), y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1; for (int side = -half; side <= half; side++) put(changes, new BlockPos((int) Math.round(x + nx * side), y, (int) Math.round(z + nz * side)), state(s.roadBlockId())); }
    }

    private static void lamp(Map<BlockPos, BlockState> c, BlockPos base) { for (int y = 1; y <= 4; y++) put(c, base.above(y), Blocks.IRON_BARS.defaultBlockState()); put(c, base.above(5), Blocks.SEA_LANTERN.defaultBlockState()); }
    private static void tree(Map<BlockPos, BlockState> c, BlockPos base) { for (int y = 1; y <= 3; y++) put(c, base.above(y), Blocks.OAK_LOG.defaultBlockState()); for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) put(c, base.offset(x, 4, z), Blocks.OAK_LEAVES.defaultBlockState()); }
    private static BlockPos offset(Sample s, double nx, double nz, int lateral) { return new BlockPos((int) Math.round(s.x + nx * lateral), s.y, (int) Math.round(s.z + nz * lateral)); }
    private static BlockState state(net.minecraft.resources.ResourceLocation id) { return BuiltInRegistries.BLOCK.get(id).defaultBlockState(); }
    private static void put(Map<BlockPos, BlockState> c, BlockPos p, BlockState s) { c.put(p.immutable(), s); }
    private static int clamp(int v, int a, int b) { return Math.max(a, Math.min(b, v)); }
    private static double horizontalDistance(BlockPos a, BlockPos b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
    private static long mix(long a) { a ^= a >>> 33; a *= 0xff51afd7ed558ccdL; return a ^ a >>> 33; }
    private static BlockPos min(Iterable<BlockPos> values) { int x=Integer.MAX_VALUE,y=Integer.MAX_VALUE,z=Integer.MAX_VALUE; for(BlockPos p:values){x=Math.min(x,p.getX());y=Math.min(y,p.getY());z=Math.min(z,p.getZ());} return new BlockPos(x,y,z); }
    private static BlockPos max(Iterable<BlockPos> values) { int x=Integer.MIN_VALUE,y=Integer.MIN_VALUE,z=Integer.MIN_VALUE; for(BlockPos p:values){x=Math.max(x,p.getX());y=Math.max(y,p.getY());z=Math.max(z,p.getZ());} return new BlockPos(x,y,z); }
    private static final class Sample { final int x,z,index; int y; final double dx,dz; Sample(int x,int y,int z,double dx,double dz,int i){this.x=x;this.y=y;this.z=z;this.dx=dx;this.dz=dz;this.index=i;} }
}
