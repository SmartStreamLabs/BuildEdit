package com.smartstreamlabs.buildedit.entity;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.undo.SavedBlock;
import com.smartstreamlabs.buildedit.util.BlockEntityNbt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityDataRegistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Persistent server-authoritative compound fragment. It only disappears after its blocks are stored in the world. */
public final class CollapseFragmentEntity extends Entity {
    private static final EntityDataSerializer<CompoundTag> COMPOUND_TAG_SERIALIZER = new EntityDataSerializer<>() {
        @Override public StreamCodec<? super RegistryFriendlyByteBuf, CompoundTag> codec() {
            return ByteBufCodecs.COMPOUND_TAG;
        }
        @Override public CompoundTag copy(CompoundTag value) { return value.copy(); }
    };
    static { FabricEntityDataRegistry.register(BuildEdit.id("collapse_fragment_data"), COMPOUND_TAG_SERIALIZER); }
    /** Forces Fabric's serializer registration during mod initialization, before any entity is spawned. */
    public static void registerDataSerializer() {
        // Class initialization performs the registration exactly once.
    }
    private static final EntityDataAccessor<Float> ROLL = SynchedEntityData.defineId(CollapseFragmentEntity.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<CompoundTag> FRAGMENT_DATA = SynchedEntityData.defineId(
            CollapseFragmentEntity.class, COMPOUND_TAG_SERIALIZER);
    private UUID collapseId = new UUID(0, 0);
    private final List<FragmentBlock> blocks = new ArrayList<>();
    private float spinYaw, spinPitch, spinRoll;
    private float collisionWidth = 1F, collisionHeight = 1F;
    private int groundTicks;
    private boolean impactSent;
    private boolean toppling;
    private double pivotX, pivotY, pivotZ, anchorStartX, anchorStartY, anchorStartZ;
    private int toppleDirX, toppleDirZ;
    private float toppleAngle, angularVelocity;
    private int settleAttempts, settleRetryCooldown;
    private boolean completionReported;
    private boolean preferRubble;

    public CollapseFragmentEntity(EntityType<? extends CollapseFragmentEntity> type, Level level) { super(type, level); }

    public CollapseFragmentEntity(ServerLevel level, UUID collapseId, BlockPos anchor,
                                  List<FragmentBlock> blocks, Vec3 velocity) {
        this(BuildEditEntities.COLLAPSE_FRAGMENT.get(), level);
        this.collapseId = collapseId;
        this.blocks.addAll(blocks);
        updateCollisionSize();
        syncFragmentData();
        setPos(anchor.getX() + .5D, anchor.getY(), anchor.getZ() + .5D);
        setDeltaMovement(velocity);
        // Structural bodies rotate slowly. The old multi-degree-per-tick spin turned floors into
        // a radial fan before they had fallen a single storey.
        long fragmentSeed = collapseId.getMostSignificantBits() ^ collapseId.getLeastSignificantBits() ^ anchor.asLong();
        java.util.Random deterministic = new java.util.Random(fragmentSeed);
        spinYaw = (deterministic.nextFloat() - .5F) * 2.4F;
        spinPitch = signedSpin(deterministic, 1.25F, 2.65F);
        spinRoll = signedSpin(deterministic, 1.15F, 2.45F);
        // Most structural cells break into a low material pile on first impact. The remainder retain
        // their complete rotated lattice, leaving recognisable floor and facade pieces in the ruin.
        preferRubble = Math.floorMod(fragmentSeed, 100L) < 62L;
    }

    public static CollapseFragmentEntity toppling(ServerLevel level, UUID collapseId, BlockPos anchor,
                                                   List<FragmentBlock> blocks, Vec3 pivot,
                                                   int directionX, int directionZ) {
        CollapseFragmentEntity entity = new CollapseFragmentEntity(level, collapseId, anchor, blocks, Vec3.ZERO);
        entity.toppling = true;
        entity.pivotX = pivot.x; entity.pivotY = pivot.y; entity.pivotZ = pivot.z;
        entity.anchorStartX = entity.getX(); entity.anchorStartY = entity.getY(); entity.anchorStartZ = entity.getZ();
        entity.toppleDirX = directionX; entity.toppleDirZ = directionZ;
        entity.toppleAngle = 0F; entity.angularVelocity = .08F;
        entity.spinYaw = entity.spinPitch = entity.spinRoll = 0F;
        return entity;
    }

    public List<FragmentBlock> fragmentBlocks() { return List.copyOf(blocks); }
    public float roll() { return entityData.get(ROLL); }
    public UUID collapseId() { return collapseId; }

    public static int discardLoaded(ServerLevel level, UUID collapseId) {
        int removed = 0;
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CollapseFragmentEntity fragment && fragment.collapseId.equals(collapseId)) {
                fragment.discard();
                removed++;
            }
        }
        return removed;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ROLL, 0F);
        builder.define(FRAGMENT_DATA, new CompoundTag());
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (FRAGMENT_DATA.equals(accessor) && level().isClientSide()) {
            CompoundTag data = entityData.get(FRAGMENT_DATA);
            if (com.smartstreamlabs.buildedit.util.NbtCompat.hasUUID(data, "CollapseId")) collapseId = com.smartstreamlabs.buildedit.util.NbtCompat.getUUID(data, "CollapseId");
            readBlocks(data.getListOrEmpty("Blocks"));
        }
    }
    @Override public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(collisionWidth, collisionHeight);
    }
    @Override public boolean isPickable() { return true; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide()) return;
        if (blocks.isEmpty()) { reportSettled(List.of()); discard(); return; }
        if (toppling) { tickTopple(); return; }
        if (settleRetryCooldown > 0) settleRetryCooldown--;
        Vec3 motion = getDeltaMovement().add(0, -.045D, 0).scale(.992D);
        setDeltaMovement(motion);
        // CollapseJob removes the complete source geometry before spawning bodies, so disabling
        // collision here only lets the lowest fragments tunnel into the foundation.
        noPhysics = false;
        move(MoverType.SELF, motion);
        setYRot(getYRot() + spinYaw);
        setXRot(getXRot() + spinPitch);
        entityData.set(ROLL, entityData.get(ROLL) + spinRoll);
        if (onGround()) {
            groundTicks++;
            if (!impactSent && Math.abs(motion.y) > .18D) {
                impactSent = true;
                BuildEdit.SCHEDULER.onCollapseFragmentImpact(collapseId, blockPosition().below(), blocks.size());
            }
            setDeltaMovement(motion.x * .62D, Math.abs(motion.y) > .12D && groundTicks < 3 ? -motion.y * .22D : 0,
                    motion.z * .62D);
            spinYaw *= .76F; spinPitch *= .76F; spinRoll *= .76F;
        } else groundTicks = 0;
        if (groundTicks >= 20 && getDeltaMovement().lengthSqr() < .018D && settleRetryCooldown <= 0) settle();
        if (tickCount > 2_400 && settleRetryCooldown <= 0) {
            settleAttempts = Math.max(settleAttempts, 16);
            settle();
        }
        if (getY() < level().getMinY() - 32) setPos(getX(), level().getMinY() + 2, getZ());
    }

    private void tickTopple() {
        noPhysics = true;
        angularVelocity = Math.min(2.6F, angularVelocity + .045F);
        toppleAngle = Math.min(84F, toppleAngle + angularVelocity);
        double radians = Math.toRadians(toppleAngle);
        double relX = anchorStartX - pivotX, relY = anchorStartY - pivotY, relZ = anchorStartZ - pivotZ;
        double horizontal = relX * toppleDirX + relZ * toppleDirZ;
        double side = relX * -toppleDirZ + relZ * toppleDirX;
        double fallenHorizontal = horizontal * Math.cos(radians) + relY * Math.sin(radians);
        double fallenY = relY * Math.cos(radians) - horizontal * Math.sin(radians);
        setPos(pivotX + toppleDirX * fallenHorizontal - toppleDirZ * side,
                pivotY + fallenY, pivotZ + toppleDirZ * fallenHorizontal + toppleDirX * side);
        setXRot(toppleDirZ * toppleAngle);
        setYRot(0F);
        entityData.set(ROLL, -toppleDirX * toppleAngle);
        if (toppleAngle >= 84F) {
            toppling = false;
            noPhysics = false;
            setDeltaMovement(toppleDirX * .34D, -.22D, toppleDirZ * .34D);
            spinPitch = toppleDirZ * .7F;
            spinRoll = -toppleDirX * .7F;
        }
    }

    private void settle() {
        if (!(level() instanceof ServerLevel server)) return;
        settleAttempts++;
        int yaw = Math.floorMod(Math.round(getYRot() / 90F), 4);
        int pitch = Math.floorMod(Math.round(getXRot() / 90F), 4);
        int roll = Math.floorMod(Math.round(roll() / 90F), 4);
        List<FragmentBlock> rotatedBlocks = new ArrayList<>(blocks.size());
        for (FragmentBlock fragment : blocks) {
            rotatedBlocks.add(new FragmentBlock(rotateLattice(fragment.offset, yaw, pitch, roll), fragment.state));
        }
        if (preferRubble) {
            settleAsRubble(server, rotatedBlocks);
            return;
        }
        int minimumY = rotatedBlocks.stream().mapToInt(block -> block.offset.getY()).min().orElse(0);
        BlockPos nominalBase = blockPosition().below(minimumY);
        BlockPos base = findFragmentBase(server, nominalBase, rotatedBlocks, settleAttempts);
        if (base == null && settleAttempts >= 6) {
            settleAsRubble(server, rotatedBlocks);
            return;
        }
        if (base == null) {
            // Keep the material-bearing entity alive and try another contact point later.
            groundTicks = 0;
            setPos(getX() + (random.nextDouble() - .5D) * .35D, getY() + .3D,
                    getZ() + (random.nextDouble() - .5D) * .35D);
            setDeltaMovement((random.nextDouble() - .5D) * .08D, .04D, (random.nextDouble() - .5D) * .08D);
            settleRetryCooldown = 20;
            return;
        }
        List<Placement> placements = new ArrayList<>(rotatedBlocks.size());
        for (FragmentBlock fragment : rotatedBlocks) placements.add(new Placement(base.offset(fragment.offset), fragment.state));
        List<SavedBlock> undo = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            BlockState previous = server.getBlockState(placement.pos);
            undo.add(new SavedBlock(placement.pos, previous, server.getFluidState(placement.pos),
                    BlockEntityNbt.save(server, placement.pos), previous.isAir(), placement.state));
            server.setBlock(placement.pos, placement.state, Block.UPDATE_ALL);
        }
        reportSettled(undo);
        discard();
    }

    /**
     * A rotated facade cannot always be restored as one collision-free lattice (especially after
     * lower floors have already landed). Break only at that point and compact every material block
     * into a low, irregular, persistent pile around the real impact position.
     */
    private void settleAsRubble(ServerLevel server, List<FragmentBlock> rotatedBlocks) {
        BlockPos center = blockPosition();
        int radius = Mth.clamp((int)Math.ceil(Math.sqrt(rotatedBlocks.size()) / 1.8D), 2, 12);
        int diameter = radius * 2 + 1;
        Map<Long, Integer> columnTops = new HashMap<>();
        List<SavedBlock> undo = new ArrayList<>(rotatedBlocks.size());
        Set<BlockPos> used = new HashSet<>(rotatedBlocks.size() * 2);
        for (int index = 0; index < rotatedBlocks.size(); index++) {
            FragmentBlock fragment = rotatedBlocks.get(index);
            double angle = index * 2.399963229728653D;
            double distance = radius * Math.sqrt((index + .5D) / rotatedBlocks.size());
            int dx = Mth.clamp((int)Math.round(Math.cos(angle) * distance), -radius, radius);
            int dz = Mth.clamp((int)Math.round(Math.sin(angle) * distance), -radius, radius);
            int x = center.getX() + dx;
            int z = center.getZ() + dz;
            long column = BlockPos.asLong(x, 0, z);
            int surface = server.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int y = Math.max(surface, columnTops.getOrDefault(column, surface));
            BlockPos target = new BlockPos(x, y, z);
            int probes = 0;
            while (probes++ < diameter * 2 && (!server.getBlockState(target).canBeReplaced() || used.contains(target))) {
                target = target.above();
            }
            if (server.isOutsideBuildHeight(target)) continue;
            used.add(target);
            columnTops.put(column, target.getY() + 1);
            BlockState previous = server.getBlockState(target);
            undo.add(new SavedBlock(target, previous, server.getFluidState(target),
                    BlockEntityNbt.save(server, target), previous.isAir(), fragment.state));
            server.setBlock(target, fragment.state, Block.UPDATE_ALL);
        }
        reportSettled(undo);
        discard();
    }

    private static BlockPos findFragmentBase(ServerLevel level, BlockPos nominal, List<FragmentBlock> blocks,
                                             int attempts) {
        int maxRadius = attempts < 4 ? 10 : attempts < 8 ? 18 : 28;
        int maxUp = attempts < 8 ? 10 : 20;
        for (int score = 0; score <= maxRadius + maxUp * 2; score++) {
            for (int up = 0; up <= maxUp; up++) {
                int radius = score - up * 2;
                if (radius < 0 || radius > maxRadius) continue;
                for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                    if (radius > 0 && Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                    BlockPos candidate = nominal.offset(dx, up, dz);
                    if (canPlaceWholeFragment(level, candidate, blocks)) return candidate;
                }
            }
        }
        return null;
    }

    private static BlockPos findEmergencyBase(ServerLevel level, BlockPos nominal, List<FragmentBlock> blocks) {
        for (int radius = 0; radius <= 32; radius++) {
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (radius > 0 && Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                int requiredBaseY = level.getMinY();
                for (FragmentBlock fragment : blocks) {
                    int x = nominal.getX() + dx + fragment.offset.getX();
                    int z = nominal.getZ() + dz + fragment.offset.getZ();
                    requiredBaseY = Math.max(requiredBaseY,
                            level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - fragment.offset.getY());
                }
                BlockPos candidate = new BlockPos(nominal.getX() + dx, requiredBaseY, nominal.getZ() + dz);
                if (canPlaceWholeFragment(level, candidate, blocks)) return candidate;
            }
        }
        return null;
    }

    private void reportSettled(List<SavedBlock> undo) {
        if (completionReported) return;
        completionReported = true;
        BuildEdit.SCHEDULER.onCollapseFragmentSettled(collapseId, undo);
    }

    private static boolean canPlaceWholeFragment(ServerLevel level, BlockPos base, List<FragmentBlock> blocks) {
        Set<BlockPos> targets = new HashSet<>(blocks.size() * 2);
        for (FragmentBlock fragment : blocks) {
            BlockPos pos = base.offset(fragment.offset);
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
            BlockState occupied = level.getBlockState(pos);
            if (!occupied.isAir() && !occupied.canBeReplaced()) return false;
            targets.add(pos);
        }
        int contacts = 0;
        int requiredContacts = Math.max(1, Math.min(8, blocks.size() / 32));
        for (BlockPos pos : targets) {
            BlockPos below = pos.below();
            if (targets.contains(below)) continue;
            BlockState support = level.getBlockState(below);
            if (!support.isAir() && !support.getCollisionShape(level, below).isEmpty()
                    && ++contacts >= requiredContacts) return true;
        }
        return false;
    }

    private static BlockPos rotateLattice(BlockPos source, int yaw, int pitch, int roll) {
        BlockPos result = source;
        for (int turn = 0; turn < yaw; turn++) result = new BlockPos(-result.getZ(), result.getY(), result.getX());
        for (int turn = 0; turn < pitch; turn++) result = new BlockPos(result.getX(), -result.getZ(), result.getY());
        for (int turn = 0; turn < roll; turn++) result = new BlockPos(-result.getY(), result.getX(), result.getZ());
        return result;
    }

    @Override protected void addAdditionalSaveData(ValueOutput output) {
        CompoundTag tag = new CompoundTag();
        com.smartstreamlabs.buildedit.util.NbtCompat.putUUID(tag, "CollapseId", collapseId); tag.putFloat("SpinYaw", spinYaw);
        tag.putFloat("SpinPitch", spinPitch); tag.putFloat("SpinRoll", spinRoll);
        tag.putFloat("Roll", roll()); tag.put("Blocks", writeBlocks());
        tag.putBoolean("Toppling", toppling); tag.putDouble("PivotX", pivotX); tag.putDouble("PivotY", pivotY);
        tag.putDouble("PivotZ", pivotZ); tag.putDouble("AnchorX", anchorStartX); tag.putDouble("AnchorY", anchorStartY);
        tag.putDouble("AnchorZ", anchorStartZ); tag.putInt("ToppleDirX", toppleDirX); tag.putInt("ToppleDirZ", toppleDirZ);
        tag.putFloat("ToppleAngle", toppleAngle); tag.putFloat("AngularVelocity", angularVelocity);
        tag.putInt("SettleAttempts", settleAttempts);
        tag.putBoolean("PreferRubble", preferRubble);
        output.store("BuildEditFragment", CompoundTag.CODEC, tag);
    }

    @Override protected void readAdditionalSaveData(ValueInput input) {
        CompoundTag tag = input.read("BuildEditFragment", CompoundTag.CODEC).orElseGet(CompoundTag::new);
        if (com.smartstreamlabs.buildedit.util.NbtCompat.hasUUID(tag, "CollapseId")) collapseId = com.smartstreamlabs.buildedit.util.NbtCompat.getUUID(tag, "CollapseId");
        spinYaw = tag.getFloatOr("SpinYaw", 0.0F); spinPitch = tag.getFloatOr("SpinPitch", 0.0F); spinRoll = tag.getFloatOr("SpinRoll", 0.0F);
        entityData.set(ROLL, tag.getFloatOr("Roll", 0.0F)); readBlocks(tag.getListOrEmpty("Blocks"));
        toppling = tag.getBooleanOr("Toppling", false); pivotX = tag.getDoubleOr("PivotX", 0.0D); pivotY = tag.getDoubleOr("PivotY", 0.0D);
        pivotZ = tag.getDoubleOr("PivotZ", 0.0D); anchorStartX = tag.getDoubleOr("AnchorX", 0.0D); anchorStartY = tag.getDoubleOr("AnchorY", 0.0D);
        anchorStartZ = tag.getDoubleOr("AnchorZ", 0.0D); toppleDirX = tag.getIntOr("ToppleDirX", 0); toppleDirZ = tag.getIntOr("ToppleDirZ", 0);
        toppleAngle = tag.getFloatOr("ToppleAngle", 0.0F); angularVelocity = tag.getFloatOr("AngularVelocity", 0.0F);
        settleAttempts = tag.getIntOr("SettleAttempts", 0);
        preferRubble = tag.getBooleanOr("PreferRubble", false);
    }

    private ListTag writeBlocks() {
        ListTag list = new ListTag();
        for (FragmentBlock block : blocks) {
            CompoundTag tag = new CompoundTag(); tag.putInt("X", block.offset.getX()); tag.putInt("Y", block.offset.getY());
            tag.putInt("Z", block.offset.getZ()); tag.put("State", NbtUtils.writeBlockState(block.state)); list.add(tag);
        }
        return list;
    }

    private void readBlocks(ListTag list) {
        blocks.clear();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompoundOrEmpty(i);
            BlockState state = NbtUtils.readBlockState(level().holderLookup(Registries.BLOCK), tag.getCompoundOrEmpty("State"));
            if (!state.isAir()) blocks.add(new FragmentBlock(new BlockPos(tag.getIntOr("X", 0), tag.getIntOr("Y", 0), tag.getIntOr("Z", 0)), state));
        }
        updateCollisionSize();
    }

    private void syncFragmentData() {
        CompoundTag data = new CompoundTag();
        com.smartstreamlabs.buildedit.util.NbtCompat.putUUID(data, "CollapseId", collapseId);
        data.put("Blocks", writeBlocks());
        entityData.set(FRAGMENT_DATA, data);
    }

    private void updateCollisionSize() {
        int horizontal = 0, top = 0;
        for (FragmentBlock block : blocks) {
            horizontal = Math.max(horizontal, Math.max(Math.abs(block.offset.getX()), Math.abs(block.offset.getZ())));
            top = Math.max(top, block.offset.getY());
        }
        collisionWidth = Mth.clamp(horizontal * 2F + .9F, .8F, 24F);
        collisionHeight = Mth.clamp(top + .95F, .8F, 24F);
        refreshDimensions();
    }

    private static float signedSpin(java.util.Random random, float minimum, float maximum) {
        float value = minimum + random.nextFloat() * (maximum - minimum);
        return random.nextBoolean() ? value : -value;
    }

    public record FragmentBlock(BlockPos offset, BlockState state) {}
    private record Placement(BlockPos pos, BlockState state) {}
}
