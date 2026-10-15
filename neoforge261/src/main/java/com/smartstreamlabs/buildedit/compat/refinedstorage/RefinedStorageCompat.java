package com.smartstreamlabs.buildedit.compat.refinedstorage;

import com.refinedmods.refinedstorage.common.api.RefinedStorageApi;
import com.refinedmods.refinedstorage.common.api.storage.SerializableStorage;
import com.refinedmods.refinedstorage.common.api.storage.StorageContainerItem;
import com.refinedmods.refinedstorage.common.api.storage.StorageRepository;
import com.refinedmods.refinedstorage.common.api.storage.StorageType;
import com.refinedmods.refinedstorage.common.content.DataComponents;
import com.refinedmods.refinedstorage.common.storage.diskdrive.AbstractDiskDriveBlockEntity;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.neoforge.NeoForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility.CaptureResult;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility.RestoreResult;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.SimpleContainer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Loaded only by {@link RefinedStorageCompatibility} after the Refined Storage mod check. */
final class RefinedStorageCompat {
    private RefinedStorageCompat() {
    }

    static CaptureResult capture(ServerPlayer player, Clipboard clipboard) {
        Region selection = selection(player);
        Region clipboardRegion = clipboard.getRegion();
        if (!sameDimensions(selection, clipboardRegion)) {
            return new CaptureResult(SchematicExternalData.EMPTY,
                    List.of("Refined Storage disks were skipped because the current selection no longer matches the copied clipboard."));
        }

        RefinedStorageApi api = RefinedStorageApi.INSTANCE;
        ServerLevel level = player.level();
        StorageRepository repository = api.getStorageRepository(level);
        BlockVector3 sourceMin = selection.getMinimumPoint();
        BlockVector3 clipboardMin = clipboardRegion.getMinimumPoint();
        List<SchematicExternalData.RefinedStorageDisk> disks = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<BlockPos> checked = new HashSet<>();

        for (BlockVector3 clipboardPos : clipboardRegion) {
            int localX = clipboardPos.getX() - clipboardMin.getX();
            int localY = clipboardPos.getY() - clipboardMin.getY();
            int localZ = clipboardPos.getZ() - clipboardMin.getZ();
            BlockPos sourcePos = new BlockPos(sourceMin.getX() + localX, sourceMin.getY() + localY,
                    sourceMin.getZ() + localZ);
            if (!checked.add(sourcePos)) {
                continue;
            }
            BlockEntity blockEntity = level.getBlockEntity(sourcePos);
            if (!(blockEntity instanceof AbstractDiskDriveBlockEntity drive)) {
                continue;
            }

            SimpleContainer inventory = drive.getDiskInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (!(stack.getItem() instanceof StorageContainerItem provider)) {
                    continue;
                }
                SerializableStorage storage = provider.resolve(repository, stack).orElse(null);
                if (storage == null) {
                    warnings.add("Refined Storage disk at " + sourcePos + " slot " + slot
                            + " has no backing storage entry and was skipped.");
                    continue;
                }
                Identifier storageTypeId = storageTypeId(api.getStorageTypeRegistry(), storage.getType());
                if (storageTypeId == null) {
                    warnings.add("Refined Storage disk at " + sourcePos + " slot " + slot
                            + " uses an unregistered storage type and was skipped.");
                    continue;
                }
                try {
                    var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                    var encoded = storage.getType().getMapCodec(() -> { }).codec()
                            .encodeStart(ops, storage).getOrThrow();
                    if (!(encoded instanceof net.minecraft.nbt.CompoundTag storageTag)) {
                        throw new IllegalStateException("storage codec did not produce a compound tag");
                    }
                    UUID sourceDiskId = stack.get(DataComponents.INSTANCE.getStorageReference());
                    disks.add(new SchematicExternalData.RefinedStorageDisk(localX, localY, localZ, slot,
                            storageTypeId, sourceDiskId == null ? UUID.randomUUID() : sourceDiskId,
                            storageTag, Math.max(0L, storage.getStored())));
                } catch (RuntimeException exception) {
                    warnings.add("Refined Storage disk at " + sourcePos + " slot " + slot
                            + " could not be serialized and was skipped: " + exception.getMessage());
                    BuildEdit.LOGGER.warn("BuildEdit: Failed to serialize Refined Storage 2 disk at {} slot {}",
                            sourcePos, slot, exception);
                }
            }
        }
        return new CaptureResult(disks.isEmpty() ? SchematicExternalData.EMPTY
                : new SchematicExternalData(SchematicExternalData.CURRENT_VERSION, disks), warnings);
    }

    static RestoreResult restore(ServerLevel level, BlockPos anchor, SchematicExternalData data) {
        RefinedStorageApi api = RefinedStorageApi.INSTANCE;
        StorageRepository repository = api.getStorageRepository(level);
        int restoredDisks = 0;
        long restoredItems = 0L;
        List<String> warnings = new ArrayList<>();

        for (SchematicExternalData.RefinedStorageDisk entry : data.refinedStorageDisks()) {
            BlockPos target = anchor.offset(entry.x(), entry.y(), entry.z());
            BlockEntity blockEntity = level.getBlockEntity(target);
            if (!(blockEntity instanceof AbstractDiskDriveBlockEntity drive)) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " could not be restored because no Disk Drive was placed there.");
                continue;
            }
            SimpleContainer inventory = drive.getDiskInventory();
            if (entry.slot() < 0 || entry.slot() >= inventory.getContainerSize()) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " could not be restored because the Disk Drive inventory is unavailable.");
                continue;
            }

            StorageType storageType = storageType(api.getStorageTypeRegistry(), entry.factoryId());
            if (storageType == null) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " uses missing storage type " + entry.factoryId() + ".");
                continue;
            }

            UUID newId = newDiskId(repository);
            try {
                var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                SerializableStorage restored = storageType.getMapCodec(repository::markAsChanged).codec()
                        .parse(ops, entry.diskData().copy()).getOrThrow();
                ItemStack diskItem = inventory.getItem(entry.slot()).copy();
                if (diskItem.isEmpty() || !(diskItem.getItem() instanceof StorageContainerItem)) {
                    throw new IllegalStateException("the placed Disk Drive does not contain a compatible disk item");
                }
                repository.set(newId, restored);
                try {
                    diskItem.set(DataComponents.INSTANCE.getStorageReference(), newId);
                    diskItem.remove(DataComponents.INSTANCE.getStorageReferenceToBeTransferred());
                    inventory.setItem(entry.slot(), diskItem);
                } catch (Exception exception) {
                    repository.remove(newId);
                    throw exception;
                }
                blockEntity.setChanged();
                level.sendBlockUpdated(target, blockEntity.getBlockState(), blockEntity.getBlockState(), Block.UPDATE_ALL);
                restoredDisks++;
                restoredItems = saturatingAdd(restoredItems, entry.storedItems());
            } catch (Exception exception) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " could not be restored: " + exception.getMessage());
                BuildEdit.LOGGER.warn("BuildEdit: Failed to restore Refined Storage disk at {} slot {}",
                        target, entry.slot(), exception);
            }
        }
        if (restoredDisks > 0) {
            repository.markAsChanged();
        }
        return new RestoreResult(data.refinedStorageDisks().size(), restoredDisks, data.storedItemCount(),
                restoredItems, warnings);
    }

    private static Region selection(ServerPlayer player) {
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(NeoForgeAdapter.get().fromNativePlayer(player));
            return session.getSelection(NeoForgeAdapter.get().fromNativeWorld(player.level()));
        } catch (IncompleteRegionException exception) {
            throw new IllegalStateException("Set a complete WorldEdit selection before saving.", exception);
        }
    }

    private static boolean sameDimensions(Region left, Region right) {
        BlockVector3 leftMin = left.getMinimumPoint();
        BlockVector3 leftMax = left.getMaximumPoint();
        BlockVector3 rightMin = right.getMinimumPoint();
        BlockVector3 rightMax = right.getMaximumPoint();
        return leftMax.getX() - leftMin.getX() == rightMax.getX() - rightMin.getX()
                && leftMax.getY() - leftMin.getY() == rightMax.getY() - rightMin.getY()
                && leftMax.getZ() - leftMin.getZ() == rightMax.getZ() - rightMin.getZ();
    }

    private static UUID newDiskId(StorageRepository repository) {
        UUID id;
        do {
            id = UUID.randomUUID();
        } while (repository.get(id).isPresent());
        return id;
    }

    private static Identifier storageTypeId(Object registry, Object storageType) {
        try {
            for (var method : registry.getClass().getMethods()) {
                if (!method.getName().equals("getId") || method.getParameterCount() != 1) continue;
                Object result = method.invoke(registry, storageType);
                Object value = result instanceof java.util.Optional<?> optional ? optional.orElse(null) : result;
                return value == null ? null : Identifier.tryParse(value.toString());
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static StorageType storageType(Object registry, Identifier id) {
        try {
            for (var method : registry.getClass().getMethods()) {
                if (!method.getName().equals("get") || method.getParameterCount() != 1) continue;
                Class<?> parameter = method.getParameterTypes()[0];
                Object key = parameter.isInstance(id) ? id : identifierFor(parameter, id.toString());
                if (key == null) continue;
                Object result = method.invoke(registry, key);
                Object value = result instanceof java.util.Optional<?> optional ? optional.orElse(null) : result;
                if (value instanceof StorageType type) return type;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static Object identifierFor(Class<?> type, String value) {
        for (String methodName : List.of("parse", "tryParse")) {
            try {
                return type.getMethod(methodName, String.class).invoke(null, value);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return null;
    }

    private static long saturatingAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }
}
