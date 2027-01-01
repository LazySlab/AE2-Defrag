package dev.ae2defrag;

import java.lang.reflect.Field;

import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.storage.cells.StorageCell;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.DriveWatcher;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** This AE2 has no public access to the cells mounted by a drive. Never open a second copy. */
final class DriveCells {
    private static final Field SLOTS = field(DriveBlockEntity.class, "invBySlot");
    private static final Field READY = field(DriveBlockEntity.class, "isCached");
    private static final Field CELL = field(DelegatingMEInventory.class, "delegate");

    private DriveCells() {}

    private static @Nullable Field field(Class<?> type, String name) {
        try {
            var field = type.getDeclaredField(name);
            return field.trySetAccessible() ? field : null;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LogUtils.getLogger().error("This version of AE2 has no {} in {}, so no drive can be kept in order", name, type.getName(), ex);
            return null;
        }
    }

    static @Nullable DriveWatcher[] mounted(IChestOrDrive drive) {
        if (!(drive instanceof DriveBlockEntity block) || SLOTS == null || READY == null || CELL == null) return null;
        try {
            // Loading invalidates the cache before AE2 rebuilds the watchers in onReady.
            if (block.isRemoved() || !(block.getLevel() instanceof ServerLevel level) || !level.hasChunkAt(block.getBlockPos())
                    || !READY.getBoolean(block) || !(SLOTS.get(block) instanceof DriveWatcher[] slots) || slots.length != drive.getCellCount()) return null;
            return slots;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    static @Nullable StorageCell original(@Nullable DriveWatcher watcher) {
        try {
            return watcher != null && CELL != null && CELL.get(watcher) instanceof StorageCell cell ? cell : null;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }
}
