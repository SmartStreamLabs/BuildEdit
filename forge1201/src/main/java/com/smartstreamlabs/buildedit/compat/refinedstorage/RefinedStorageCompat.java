package com.smartstreamlabs.buildedit.compat.refinedstorage;

import com.refinedmods.refinedstorage.api.IRSAPI;
import com.refinedmods.refinedstorage.api.storage.disk.IStorageDisk;
import com.refinedmods.refinedstorage.api.storage.disk.IStorageDiskFactory;
import com.refinedmods.refinedstorage.api.storage.disk.IStorageDiskManager;
import com.refinedmods.refinedstorage.api.storage.disk.IStorageDiskProvider;
import com.refinedmods.refinedstorage.apiimpl.API;
import com.refinedmods.refinedstorage.blockentity.DiskDriveBlockEntity;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.forge.ForgeAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility.CaptureResult;
import com.smartstreamlabs.buildedit.compat.refinedstorage.RefinedStorageCompatibility.RestoreResult;
import com.smartstreamlabs.buildedit.schematic.SchematicExternalData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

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

        IRSAPI api = API.instance();
        ServerLevel level = player.serverLevel();
        IStorageDiskManager manager = api.getStorageDiskManager(level);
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
            if (!(blockEntity instanceof DiskDriveBlockEntity drive)) {
                continue;
            }

            IItemHandler handler = drive.getNode().getDisks();
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (!(stack.getItem() instanceof IStorageDiskProvider provider) || !provider.isValid(stack)) {
                    continue;
                }
                UUID sourceDiskId = provider.getId(stack);
                IStorageDisk<?> disk = manager.get(sourceDiskId);
                if (disk == null) {
                    warnings.add("Refined Storage disk at " + sourcePos + " slot " + slot
                            + " has no backing storage entry and was skipped.");
                    continue;
                }
                ResourceLocation factoryId = disk.getFactoryId();
                if (api.getStorageDiskRegistry().get(factoryId) == null) {
                    warnings.add("Refined Storage disk at " + sourcePos + " slot " + slot
                            + " uses an unavailable factory " + factoryId + ".");
                    continue;
                }
                disks.add(new SchematicExternalData.RefinedStorageDisk(localX, localY, localZ, slot, factoryId,
                        sourceDiskId, disk.writeToNbt(), Math.max(0L, disk.getStored())));
            }
        }
        return new CaptureResult(disks.isEmpty() ? SchematicExternalData.EMPTY
                : new SchematicExternalData(SchematicExternalData.CURRENT_VERSION, disks), warnings);
    }

    static RestoreResult restore(ServerLevel level, BlockPos anchor, SchematicExternalData data) {
        IRSAPI api = API.instance();
        IStorageDiskManager manager = api.getStorageDiskManager(level);
        int restoredDisks = 0;
        long restoredItems = 0L;
        List<String> warnings = new ArrayList<>();

        for (SchematicExternalData.RefinedStorageDisk entry : data.refinedStorageDisks()) {
            BlockPos target = anchor.offset(entry.x(), entry.y(), entry.z());
            BlockEntity blockEntity = level.getBlockEntity(target);
            if (!(blockEntity instanceof DiskDriveBlockEntity drive)) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " could not be restored because no Disk Drive was placed there.");
                continue;
            }
            IItemHandler handler = drive.getNode().getDisks();
            if (!(handler instanceof IItemHandlerModifiable modifiable) || entry.slot() >= handler.getSlots()) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " could not be restored because the Disk Drive inventory is unavailable.");
                continue;
            }

            @SuppressWarnings({"rawtypes", "unchecked"})
            IStorageDiskFactory factory = api.getStorageDiskRegistry().get(entry.factoryId());
            if (factory == null) {
                warnings.add("Refined Storage disk at " + target + " slot " + entry.slot()
                        + " uses missing factory " + entry.factoryId() + ".");
                continue;
            }

            UUID newId = newDiskId(manager);
            try {
                @SuppressWarnings("rawtypes")
                IStorageDisk restored = factory.createFromNbt(level, entry.diskData().copy());
                if (restored == null) {
                    throw new IllegalStateException("the disk factory returned no storage");
                }
                ItemStack diskItem = factory.createDiskItem(restored, newId);
                if (diskItem.isEmpty()) {
                    throw new IllegalStateException("the disk factory returned an empty disk item");
                }
                // Register first: Disk Drive's inventory listener resolves the item ID immediately.
                manager.set(newId, restored);
                try {
                    modifiable.setStackInSlot(entry.slot(), diskItem);
                } catch (Exception exception) {
                    manager.remove(newId);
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
            manager.markForSaving();
        }
        return new RestoreResult(data.refinedStorageDisks().size(), restoredDisks, data.storedItemCount(),
                restoredItems, warnings);
    }

    private static Region selection(ServerPlayer player) {
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(ForgeAdapter.adaptPlayer(player));
            return session.getSelection(ForgeAdapter.adapt(player.serverLevel()));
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

    private static UUID newDiskId(IStorageDiskManager manager) {
        UUID id;
        do {
            id = UUID.randomUUID();
        } while (manager.get(id) != null);
        return id;
    }

    private static long saturatingAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }
}
