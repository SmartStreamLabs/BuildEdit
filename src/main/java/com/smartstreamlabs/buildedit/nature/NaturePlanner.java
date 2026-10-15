package com.smartstreamlabs.buildedit.nature;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.schematic.Dimensions;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Converts one cached surface analysis into a compact, deterministic BuildEdit change set.
 * Changes are deliberately hotspot-based so an aged build remains identifiable instead of
 * becoming a uniform cloud of random vegetation.
 */
final class NaturePlanner {
    private final NatureAnalyzer analyzer = new NatureAnalyzer();
    private final AgeVariantRegistry ageVariants = new AgeVariantRegistry();

    NaturePlan plan(ServerLevel level, ForestSelection selection, NatureSettings settings) throws BuildEditException {
        NatureAnalysis analysis = analyzer.analyze(level, selection);
        if (analysis.surfaces().isEmpty()) {
            throw new BuildEditException("Nature could not find exposed solid surfaces in this selection.");
        }
        AgeProfile profile = AgeProfile.from(settings);
        Map<BlockPos, BlockState> solidChanges = new HashMap<>();
        Set<BlockPos> airChanges = new HashSet<>();
        ChangeCounters counters = new ChangeCounters();
        Set<BlockPos> primaryTop = new HashSet<>();
        Set<BlockPos> primaryAll = new HashSet<>();
        for (NatureSurface surface : analysis.surfaces()) {
            if (!surface.structural() || surface.protectedBlock()) continue;
            primaryAll.add(surface.pos());
            if (surface.orientation() == NatureSurface.Orientation.TOP || surface.orientation() == NatureSurface.Orientation.EDGE) {
                primaryTop.add(surface.pos());
            }
        }
        StructureMask structure = new StructureMask(primaryTop, primaryAll);

        for (NatureSurface surface : analysis.surfaces()) {
            if (settings.protectFunctionalBlocks() && surface.protectedBlock()) continue;
            double cluster = clustered(settings.seed(), surface.pos().getX(), surface.pos().getY(), surface.pos().getZ(), 7);
            double detail = noise(settings.seed() ^ 0x6A09E667F3BCC909L, surface.pos());
            if (surface.structural() && surface.orientation() != NatureSurface.Orientation.UNDERSIDE) {
                counters.mossAttempts++;
            }
            if (surface.structural() && surface.orientation() != NatureSurface.Orientation.UNDERSIDE
                    && cluster < profile.mossThreshold(surface.shaded())) {
                BlockState aged = ageVariants.agedVariant(surface.state(), detail);
                if (!aged.equals(surface.state())) {
                    putSolid(solidChanges, airChanges, surface.pos(), aged, selection);
                    counters.moss++;
                    counters.mossAccepted++;
                } else if (surface.orientation() == NatureSurface.Orientation.TOP || surface.orientation() == NatureSurface.Orientation.EDGE) {
                    addMossCarpetPatch(level, selection, structure, surface.pos(), profile.patchRadius(settings.moss()),
                            solidChanges, airChanges, counters, settings.seed());
                }
            }

            if (surface.structural() && (surface.orientation() == NatureSurface.Orientation.TOP || surface.orientation() == NatureSurface.Orientation.EDGE)) {
                planTopGrowth(level, selection, structure, settings, profile, surface, cluster, detail, solidChanges, airChanges, counters);
            }
            if (surface.structural() && (surface.orientation() == NatureSurface.Orientation.SIDE || surface.orientation() == NatureSurface.Orientation.EDGE)) {
                counters.vineAttempts++;
                if (surface.exposedSide() != null && cluster < profile.vineThreshold(surface.shaded())) {
                    planVines(level, selection, settings, surface, cluster, solidChanges, airChanges, counters);
                } else {
                    counters.rejectedIntensity++;
                }
            }
        }

        ensureDamageHotspots(level, selection, structure, analysis.surfaces(), settings, profile,
                solidChanges, airChanges, counters);

        // Trees are a sparse second pass over the already-cached surfaces, never a second world scan.
        if (profile.treeChance > 0D) {
            for (NatureSurface surface : analysis.surfaces()) {
                if (surface.orientation() != NatureSurface.Orientation.TOP || !surface.structural()) continue;
                counters.treeAttempts++;
                if (noise(settings.seed() ^ 0xC6BC279692B5C323L, surface.pos()) < profile.treeChance
                        && clearForTree(level, selection, surface.pos(), solidChanges, airChanges)) {
                    addTree(level, selection, structure, surface.pos(), solidChanges, airChanges, counters, settings.seed());
                    counters.treeSuccesses++;
                } else {
                    counters.rejectedCollision++;
                }
            }
        }

        BlockPos origin = selection.min();
        List<SchematicBlock> blocks = new ArrayList<>(solidChanges.size());
        for (Map.Entry<BlockPos, BlockState> entry : solidChanges.entrySet()) {
            BlockPos pos = entry.getKey();
            blocks.add(new SchematicBlock(pos.getX() - origin.getX(), pos.getY() - origin.getY(),
                    pos.getZ() - origin.getZ(), entry.getValue(), null));
        }
        int[] carveAir = new int[airChanges.size()];
        int index = 0;
        for (BlockPos pos : airChanges) {
            carveAir[index++] = pack(pos, origin, selection.width(), selection.depth());
        }
        SchematicData schematic = new SchematicData("Nature Takeover - " + displayName(settings.preset()),
                new Dimensions(selection.width(), selection.height(), selection.depth()), blocks, selection.volume(), null, carveAir);
        NatureDebugInfo debug = new NatureDebugInfo((int) Math.min(Integer.MAX_VALUE, selection.volume()), analysis.nonAirBlocks(),
                analysis.topSurfaces(), analysis.sideSurfaces(), analysis.edgeSurfaces(), analysis.protectedBlocks(), analysis.surfaces().size(),
                counters.mossAttempts, counters.mossAccepted, counters.plantAttempts, counters.vegetation,
                counters.vineAttempts, counters.vines, counters.treeAttempts, counters.treeSuccesses,
                counters.damageAttempts, counters.damage, counters.rubbleAttempts, counters.rubble,
                counters.rejectedNoAir, counters.rejectedUnsupported, counters.rejectedOutside, counters.rejectedCollision, counters.rejectedIntensity);
        return new NaturePlan(schematic, origin, analysis.scanned(), analysis.surfaces().size(), analysis.protectedBlocks(),
                counters.vegetation, counters.moss, counters.soil, counters.bushes, counters.vines, counters.treeFeatures,
                counters.trees, counters.damage, counters.rubble, debug);
    }

    private void planTopGrowth(ServerLevel level, ForestSelection selection, StructureMask structure, NatureSettings settings, AgeProfile profile,
                               NatureSurface surface, double cluster, double detail, Map<BlockPos, BlockState> solids,
                               Set<BlockPos> air, ChangeCounters counters) {
        BlockPos soil = surface.pos();
        BlockPos plant = soil.above();
        counters.plantAttempts++;
        if (!selection.contains(plant)) {
            counters.rejectedOutside++;
            return;
        }
        if (!level.getBlockState(plant).isAir() || solids.containsKey(plant) || air.contains(plant)) {
            counters.rejectedNoAir++;
            return;
        }
        counters.damageAttempts += surface.structural() ? 1 : 0;
        boolean damageZone = surface.structural() && profile.damageChance > 0D && cluster < profile.damageChance
                && isSafeDamageTarget(level, surface.pos(), selection, solids);
        if (damageZone) {
            air.add(surface.pos());
            solids.remove(surface.pos());
            counters.damage++;
            if (settings.rubble() > 0) addRubble(level, selection, surface.pos(), solids, air, counters,
                    settings.seed(), settings.rubble());
            return;
        }
        boolean hotspot = cluster < profile.soilThreshold;
        if (hotspot) {
            BlockState soilState = detail < .35D ? Blocks.COARSE_DIRT.defaultBlockState()
                    : detail < .7D ? Blocks.ROOTED_DIRT.defaultBlockState() : Blocks.MOSS_BLOCK.defaultBlockState();
            putSolid(solids, air, soil, soilState, selection);
            counters.soil++;
            counters.moss += soilState.is(Blocks.MOSS_BLOCK) ? 1 : 0;
        }
        if (!hotspot || detail >= profile.vegetationChance) {
            counters.rejectedIntensity++;
            return;
        }
        BlockState plantState = choosePlant(detail, settings.seed(), soil);
        putSolid(solids, air, plant, plantState, selection);
        counters.vegetation++;
        addGrowthPatch(level, selection, structure, soil, profile.patchRadius(settings.vegetation()), solids, air, counters, settings.seed());

    }

    private void planVines(ServerLevel level, ForestSelection selection, NatureSettings settings, NatureSurface surface,
                           double cluster, Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters) {
        Direction wallDirection = surface.exposedSide().getOpposite();
        int length = 2 + settings.vines() + (int) Math.floor(noise(settings.seed() ^ 0x9E3779B97F4A7C15L, surface.pos()) * (2 + settings.vines()));
        for (int down = 0; down < length; down++) {
            BlockPos vinePos = surface.pos().relative(surface.exposedSide()).below(down);
            BlockPos support = vinePos.relative(wallDirection);
            if (!selection.contains(vinePos) || !selection.contains(support)) { counters.rejectedOutside++; break; }
            if (!level.getBlockState(vinePos).isAir()) { counters.rejectedNoAir++; break; }
            BlockState supportState = solids.getOrDefault(support, level.getBlockState(support));
            if (!supportState.isSolidRender(level, support)) { counters.rejectedUnsupported++; break; }
            putSolid(solids, air, vinePos, attachedVine(wallDirection), selection);
            counters.vines++;
        }
    }

    private static BlockState attachedVine(Direction side) {
        BooleanProperty property = switch (side) {
            case NORTH -> VineBlock.NORTH;
            case EAST -> VineBlock.EAST;
            case SOUTH -> VineBlock.SOUTH;
            case WEST -> VineBlock.WEST;
            default -> VineBlock.UP;
        };
        return Blocks.VINE.defaultBlockState().setValue(property, true);
    }

    /** Guarantees a small number of coherent age-appropriate damage zones when Damage is enabled. */
    private static void ensureDamageHotspots(ServerLevel level, ForestSelection selection, StructureMask structure,
                                             List<NatureSurface> surfaces, NatureSettings settings, AgeProfile profile,
                                             Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters) {
        if (settings.damage() == 0 || settings.years() < 20 || structure.isEmpty()) return;
        double age = Math.min(1D, settings.years() / 100D);
        int requestedZones = Math.max(1, (int) Math.ceil(structure.topCount() * settings.damage() * age / 1_500D));
        List<NatureSurface> candidates = surfaces.stream()
                .filter(surface -> surface.structural() && (surface.orientation() == NatureSurface.Orientation.TOP || surface.orientation() == NatureSurface.Orientation.EDGE))
                .sorted(Comparator.comparingDouble(surface -> noise(settings.seed() ^ 0x8CB92BA72F3D8DD7L, surface.pos())))
                .toList();
        int zones = 0;
        for (NatureSurface candidate : candidates) {
            if (zones >= requestedZones) break;
            if (distanceToExistingAir(candidate.pos(), air) < 5) continue;
            int removed = applyDamageZone(level, selection, structure, candidate.pos(), settings.damage(), solids, air);
            if (removed == 0) continue;
            counters.damage += removed;
            counters.damageAttempts++;
            zones++;
            if (settings.rubble() > 0) addRubble(level, selection, candidate.pos(), solids, air, counters,
                    settings.seed() ^ candidate.pos().asLong(), settings.rubble());
        }
    }

    private static int applyDamageZone(ServerLevel level, ForestSelection selection, StructureMask structure, BlockPos center,
                                       int intensity, Map<BlockPos, BlockState> solids, Set<BlockPos> air) {
        int radius = intensity >= 3 ? 1 : 0;
        int removed = 0;
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (dx * dx + dz * dz > radius * radius) continue;
            BlockPos position = center.offset(dx, 0, dz);
            if (!structure.isTopSurface(position) || !isSafeDamageTarget(level, position, selection, solids)) continue;
            solids.remove(position);
            air.add(position);
            removed++;
        }
        return removed;
    }

    private static int distanceToExistingAir(BlockPos candidate, Set<BlockPos> air) {
        int nearest = Integer.MAX_VALUE;
        for (BlockPos existing : air) {
            nearest = Math.min(nearest, Math.abs(candidate.getX() - existing.getX()) + Math.abs(candidate.getZ() - existing.getZ()));
        }
        return nearest;
    }

    /** Expands one accepted growth point into an irregular supported soil-and-plant patch. */
    private static void addGrowthPatch(ServerLevel level, ForestSelection selection, StructureMask structure, BlockPos center, int radius,
                                       Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters, long seed) {
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (dx == 0 && dz == 0 || dx * dx + dz * dz > radius * radius + 1) continue;
            BlockPos soil = center.offset(dx, 0, dz);
            BlockPos plant = soil.above();
            if (!selection.contains(soil) || !selection.contains(plant)) { counters.rejectedOutside++; continue; }
            if (!structure.isTopSurface(soil)) { counters.rejectedUnsupported++; continue; }
            if (!level.getBlockState(soil).isSolidRender(level, soil) || !level.getBlockState(plant).isAir()) {
                counters.rejectedUnsupported++;
                continue;
            }
            double detail = noise(seed ^ 0xA24BAED4963EE407L, soil);
            putSolid(solids, air, soil, detail < .5D ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.ROOTED_DIRT.defaultBlockState(), selection);
            counters.soil++;
            if (detail < .75D) {
                putSolid(solids, air, plant, choosePlant(detail, seed, soil), selection);
                counters.vegetation++;
                addBush(level, selection, structure, soil, solids, air, counters, seed);
            }
        }
    }

    /** Moss carpet gives concrete, asphalt and modded blocks a visible ageing result without replacing their material. */
    private static void addMossCarpetPatch(ServerLevel level, ForestSelection selection, StructureMask structure, BlockPos center, int radius,
                                           Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters, long seed) {
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (dx * dx + dz * dz > radius * radius || noise(seed, center.offset(dx, 0, dz)) > .82D) continue;
            BlockPos floor = center.offset(dx, 0, dz);
            BlockPos carpet = floor.above();
            if (!structure.isTopSurface(floor)) continue;
            if (!selection.contains(carpet) || !level.getBlockState(floor).isSolidRender(level, floor)
                    || !level.getBlockState(carpet).isAir()) continue;
            putSolid(solids, air, carpet, Blocks.MOSS_CARPET.defaultBlockState(), selection);
            counters.moss++;
            counters.mossAccepted++;
        }
    }

    private static BlockState choosePlant(double detail, long seed, BlockPos pos) {
        double selector = noise(seed ^ 0xD1B54A32D192ED03L, pos);
        if (selector < .18D) return Blocks.FERN.defaultBlockState();
        if (selector < .32D) return Blocks.DANDELION.defaultBlockState();
        if (selector < .43D) return Blocks.POPPY.defaultBlockState();
        if (detail > .78D) return Blocks.MOSS_CARPET.defaultBlockState();
        return Blocks.SHORT_GRASS.defaultBlockState();
    }

    /** Dense growth is intentionally rooted in an already-created structure soil patch. */
    private static void addBush(ServerLevel level, ForestSelection selection, StructureMask structure, BlockPos soil,
                                Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters, long seed) {
        if (noise(seed ^ 0xE7037ED1A0B428DBL, soil) > .16D) return;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (Math.abs(dx) + Math.abs(dz) > 1) continue;
            BlockPos base = soil.offset(dx, 0, dz);
            BlockPos leaf = base.above(2);
            if (!structure.isTopSurface(base) || !selection.contains(leaf)
                    || !level.getBlockState(base.above()).isAir() || !level.getBlockState(leaf).isAir()) continue;
            putSolid(solids, air, base, Blocks.ROOTED_DIRT.defaultBlockState(), selection);
            putSolid(solids, air, leaf, Blocks.OAK_LEAVES.defaultBlockState(), selection);
            counters.soil++;
            counters.bushes++;
        }
    }

    private static boolean isSafeDamageTarget(ServerLevel level, BlockPos pos, ForestSelection selection,
                                              Map<BlockPos, BlockState> changes) {
        if (pos.getY() <= selection.min().getY() + 1) return false;
        BlockPos below = pos.below();
        BlockState belowState = changes.getOrDefault(below, level.getBlockState(below));
        return belowState.isSolidRender(level, below);
    }

    private static void addRubble(ServerLevel level, ForestSelection selection, BlockPos damage,
                                  Map<BlockPos, BlockState> solids, Set<BlockPos> air, ChangeCounters counters,
                                  long seed, int intensity) {
        BlockPos floor = damage.below();
        while (floor.getY() > selection.min().getY() && level.getBlockState(floor).isAir()) floor = floor.below();
        int placed = 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            counters.rubbleAttempts++;
            if (placed >= intensity + 1) break;
            BlockPos debris = floor.relative(direction);
            BlockPos support = debris.below();
            if (!selection.contains(debris) || !selection.contains(support)) { counters.rejectedOutside++; continue; }
            if (!level.getBlockState(debris).isAir()) { counters.rejectedNoAir++; continue; }
            if (!level.getBlockState(support).isSolidRender(level, support)) { counters.rejectedUnsupported++; continue; }
            BlockState state = noise(seed ^ 0x94D049BB133111EBL, debris) < .5D
                    ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            putSolid(solids, air, debris, state, selection);
            counters.rubble++;
            placed++;
        }
    }

    private static boolean clearForTree(ServerLevel level, ForestSelection selection, BlockPos base,
                                        Map<BlockPos, BlockState> solids, Set<BlockPos> air) {
        if (base.getY() + 5 > selection.max().getY()) return false;
        for (int y = 1; y <= 5; y++) {
            BlockPos pos = base.above(y);
            if (!selection.contains(pos) || (!level.getBlockState(pos).isAir() && !solids.containsKey(pos))) return false;
        }
        return true;
    }

    private static void addTree(ServerLevel level, ForestSelection selection, StructureMask structure, BlockPos base, Map<BlockPos, BlockState> solids,
                                Set<BlockPos> air, ChangeCounters counters, long seed) {
        if (!structure.isTopSurface(base)) return;
        counters.treeFeatures++;
        // The trunk always begins with a local structural breakthrough: soil replaces the deck
        // surface and the surrounding patch is cracked/dirty instead of a tree on pristine concrete.
        putSolid(solids, air, base, Blocks.ROOTED_DIRT.defaultBlockState(), selection);
        counters.soil++;
        for (int y = 1; y <= 4; y++) {
            putSolid(solids, air, base.above(y), Blocks.OAK_LOG.defaultBlockState(), selection);
            counters.trees++;
        }
        BlockPos crown = base.above(4);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 1; dy++) {
            if (Math.abs(dx) + Math.abs(dz) + Math.abs(dy) > 3) continue;
            BlockPos leaf = crown.offset(dx, dy, dz);
            if (!selection.contains(leaf) || (!level.getBlockState(leaf).isAir() && !solids.containsKey(leaf))) continue;
            putSolid(solids, air, leaf, Blocks.OAK_LEAVES.defaultBlockState(), selection);
            counters.trees++;
        }
    }

    private static void putSolid(Map<BlockPos, BlockState> solids, Set<BlockPos> air, BlockPos pos, BlockState state,
                                 ForestSelection selection) {
        if (!selection.contains(pos)) return;
        air.remove(pos);
        solids.put(pos.immutable(), state);
    }

    private static int pack(BlockPos pos, BlockPos origin, int width, int depth) {
        int x = pos.getX() - origin.getX();
        int y = pos.getY() - origin.getY();
        int z = pos.getZ() - origin.getZ();
        return x + z * width + y * width * depth;
    }

    private static double noise(long seed, BlockPos pos) {
        return noise(seed, pos.getX(), pos.getY(), pos.getZ());
    }

    private static double clustered(long seed, int x, int y, int z, int scale) {
        return noise(seed, Math.floorDiv(x, scale), Math.floorDiv(y, Math.max(2, scale / 2)), Math.floorDiv(z, scale)) * .82D
                + noise(seed ^ 0xBF58476D1CE4E5B9L, x, y, z) * .18D;
    }

    private static double noise(long seed, int x, int y, int z) {
        long value = seed ^ ((long) x * 0x9E3779B97F4A7C15L) ^ ((long) y * 0xC2B2AE3D27D4EB4FL) ^ ((long) z * 0x165667B19E3779F9L);
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        value ^= value >>> 31;
        return (value >>> 11) * 0x1.0p-53;
    }

    private static String displayName(NaturePreset preset) {
        return preset.name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
    }

    private static final class ChangeCounters {
        int vegetation;
        int soil;
        int bushes;
        int moss;
        int vines;
        int trees;
        int damage;
        int rubble;
        int mossAttempts;
        int mossAccepted;
        int plantAttempts;
        int vineAttempts;
        int treeAttempts;
        int treeSuccesses;
        int treeFeatures;
        int damageAttempts;
        int rubbleAttempts;
        int rejectedNoAir;
        int rejectedUnsupported;
        int rejectedOutside;
        int rejectedCollision;
        int rejectedIntensity;
    }

    private record AgeProfile(double vegetationChance, double soilThreshold, double treeChance, double damageChance,
                              double mossBase, double vineBase) {
        static AgeProfile from(NatureSettings settings) {
            double years = Math.min(1D, settings.years() / 250D);
            double preset = switch (settings.preset()) {
                case LIGHT_GROWTH -> .35D;
                case RECLAIMING -> .58D;
                case ABANDONED -> .72D;
                case HEAVY_DECAY -> .86D;
                case POST_APOCALYPTIC, ANCIENT_RUIN -> 1D;
                case CUSTOM -> .6D;
            };
            double growth = (.25D + years * .75D) * preset;
            return new AgeProfile(.18D + settings.vegetation() * .17D * growth,
                    .08D + settings.vegetation() * .15D * growth,
                    settings.trees() == 0 ? 0D : .003D * settings.trees() * growth,
                    // Damage uses the same spatial field as the other effects. Its threshold needs to
                    // cover more than a single coarse-noise cell or a 100-year low profile can produce none.
                    .060D * settings.damage() * growth,
                    .04D + settings.moss() * .14D * growth,
                    .015D + settings.vines() * .07D * growth);
        }

        int patchRadius(int intensity) { return Math.max(1, 1 + intensity / 2); }
        double mossThreshold(boolean shaded) { return Math.min(.82D, mossBase + (shaded ? .12D : 0D)); }
        double vineThreshold(boolean shaded) { return Math.min(.48D, vineBase + (shaded ? .08D : 0D)); }
    }
}
