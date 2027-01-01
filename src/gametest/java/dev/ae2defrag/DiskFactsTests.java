package dev.ae2defrag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.me.cells.BasicCellInventory;
import dev.ae2defrag.plan.Disk;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** What the design takes for granted about AE2's disks. If one of these goes red after an update of AE2, look at the design first. */
@GameTestHolder(AE2Defrag.ID)
@PrefixGameTestTemplate(false)
public final class DiskFactsTests {
    private static final AEItemKey COBBLE = AEItemKey.of(Items.COBBLESTONE);
    private static final IActionSource US = IActionSource.empty();

    static void assertTrue(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    /** Taking a whole kind off one disk and putting it onto another within a tick: the network does not notice, and both disks save it. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void movingAWholeKindLeavesTheNetworkAsItWas(GameTestHelper h) {
        var level = h.getLevel();
        var middle = power(h);
        var small = drive(level, middle.west(), disk(AEItems.ITEM_CELL_1K.stack(), 1000));
        var big = drive(level, middle.east(), disk(AEItems.ITEM_CELL_64K.stack(), 5000));
        h.startSequence()
                .thenWaitUntil(() -> assertTrue(total(small) == 6000, "The network is not up yet"))
                .thenExecute(() -> {
                    long taken = DriveCells.mounted(small)[0].extract(COBBLE, Long.MAX_VALUE, Actionable.MODULATE, US);
                    assertTrue(taken == 1000, "Took " + taken);
                    assertTrue(DriveCells.mounted(big)[0].insert(COBBLE, taken, Actionable.MODULATE, US) == taken, "It does not all fit");
                    assertTrue(total(small) == 6000, "The network lost sight of some");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    long seen = small.getMainNode().getGrid().getStorageService().getCachedInventory().get(COBBLE);
                    assertTrue(seen == 6000, "Terminals would show " + seen);
                    assertTrue(saved(small) == 0 && saved(big) == 6000, "Saved " + saved(small) + " and " + saved(big));
                    var old = original(small, 0);
                    small.getInternalInventory().setItemDirect(0, disk(AEItems.ITEM_CELL_1K.stack(), 17));
                    var replacement = original(small, 0);
                    assertTrue(replacement != old && replacement.getAvailableStacks().get(COBBLE) == 17, "Kept a stale cell after replacement");
                    small.setPriority(1);
                    assertTrue(original(small, 0) != replacement, "Kept a stale cell after a priority change");
                })
                .thenSucceed();
    }

    /** Asking for DriveBlockEntity gets that very class only. Ask for the interface, or the drives of other mods stay untidy. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void everyBlockThatHoldsDisksIsFound(GameTestHelper h) {
        var level = h.getLevel();
        var middle = power(h);
        var drive = drive(level, middle.west(), disk(AEItems.ITEM_CELL_1K.stack(), 1));
        level.setBlockAndUpdate(middle.above(), AEBlocks.CHEST.block().defaultBlockState());
        int placed = 2;
        if (ModList.get().isLoaded("expatternprovider")) {
            var ex = Registry.BLOCK.getOptional(new ResourceLocation("expatternprovider:ex_drive")).orElseThrow();
            level.setBlockAndUpdate(middle.east(), ex.defaultBlockState());
            placed++;
        }
        int expected = placed;
        h.succeedWhen(() -> {
            assertTrue(drive.getMainNode().isOnline(), "The network is not up yet");
            var grid = drive.getMainNode().getGrid();
            int found = 0;
            for (var type : grid.getMachineClasses()) if (IChestOrDrive.class.isAssignableFrom(type)) found += grid.getMachines(type).size();
            assertTrue(found == expected, "Found " + found + " of " + expected);
            assertTrue(grid.getMachines(DriveBlockEntity.class).size() == 1, "getMachines now takes subclasses, too");
        });
    }

    /** With an overflow destruction card a full disk takes everything, even when only asked. Trusting its answer destroys items. */
    @GameTest(template = "empty")
    public static void aVoidCardMakesAFullDiskSayYes(GameTestHelper h) {
        var stack = AEItems.ITEM_CELL_1K.stack();
        ((ICellWorkbenchItem) stack.getItem()).getUpgrades(stack).addItems(AEItems.VOID_CARD.stack());
        var disk = StorageCells.getCellInventory(stack, null);
        assertTrue(disk.insert(COBBLE, 1_000_000, Actionable.MODULATE, US) == 1_000_000, "It said no");
        long kept = disk.getAvailableStacks().get(COBBLE);
        assertTrue(kept == (1024 - 8) * 8, "Kept " + kept);
        assertTrue(disk.insert(COBBLE, 1000, Actionable.SIMULATE, US) == 1000, "It owned up to being full");
        h.succeed();
    }

    /** A drive takes whatever a cell handler answers for. So a thing of ours fits into a disk slot of every mod's drive, and the light there is ours to set. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aThingOfOursFitsIntoADiskSlot(GameTestHelper h) {
        StorageCells.addCellHandler(new PaperCell());
        var level = h.getLevel();
        var middle = power(h);
        var drives = new ArrayList<>(List.of(drive(level, middle.west(), disk(AEItems.ITEM_CELL_1K.stack(), 1000))));
        if (ModList.get().isLoaded("expatternprovider")) {
            var ex = Registry.BLOCK.getOptional(new ResourceLocation("expatternprovider:ex_drive")).orElseThrow();
            level.setBlockAndUpdate(middle.east(), ex.defaultBlockState());
            drives.add((DriveBlockEntity) level.getBlockEntity(middle.east()));
        }
        for (var drive : drives) {
            assertTrue(!drive.getInternalInventory().addItems(new ItemStack(Items.STICK)).isEmpty(), "Drives take anything now");
            assertTrue(drive.getInternalInventory().addItems(new ItemStack(Items.PAPER)).isEmpty(), "The drive does not take ours");
        }
        h.succeedWhen(() -> {
            assertTrue(total(drives.get(0)) == 1000, "The network is not up yet, or ours is in its way");
            for (var drive : drives) {
                int ours = 0;
                for (int i = 0; i < drive.getCellCount(); i++) {
                    if (!(DiskFactsTests.original(drive, i) instanceof PaperCell.Inside)) continue;
                    ours++;
                    assertTrue(drive.getCellStatus(i) == CellState.TYPES_FULL, "The light shows " + drive.getCellStatus(i));
                }
                assertTrue(ours == 1, "Found " + ours + " of ours in " + drive);
            }
        });
    }

    /** The planner counts bytes on its own. It has to come to the very same number as AE2, or it plans for space that is not there. */
    @GameTest(template = "empty")
    public static void weCountBytesTheWayTheDisksDo(GameTestHelper h) {
        var random = new Random(1);
        var kinds = Registry.ITEM.stream().filter(item -> item != Items.AIR && StorageCells.getCellInventory(new ItemStack(item), null) == null).limit(90).map(AEItemKey::of).toList();
        for (int round = 0; round < 60; round++) {
            var stack = (round % 3 == 0 ? AEItems.ITEM_CELL_1K : round % 3 == 1 ? AEItems.ITEM_CELL_4K : AEItems.ITEM_CELL_64K).stack();
            var item = (ICellWorkbenchItem) stack.getItem();
            boolean even = round % 4 == 1, listed = round % 5 == 2;
            if (even) item.getUpgrades(stack).addItems(AEItems.EQUAL_DISTRIBUTION_CARD.stack());
            if (listed) for (int i = 0; i < 10; i++) item.getConfigInventory(stack).setStack(i, new GenericStack(kinds.get(i), 0));
            var disk = (BasicCellInventory) StorageCells.getCellInventory(stack, null);
            int most = listed ? 10 : (int) disk.getTotalItemTypes();
            long each = even ? Disk.ceilDiv((disk.getTotalBytes() - (long) disk.getBytesPerType() * most) * 8, most) : Long.MAX_VALUE;
            var ours = new Disk<AEKey>(new Disk.Size(disk.getTotalBytes(), disk.getBytesPerType(), (int) disk.getTotalItemTypes(), 8, each), 0, 0, listed, key -> !listed || kinds.indexOf(key) < 10);
            for (int i = 0; i < 400; i++) {
                var kind = kinds.get(random.nextInt(listed ? 15 : kinds.size()));
                long room = ours.takes(kind) ? ours.room(kind) : 0;
                long theirs = disk.insert(kind, Long.MAX_VALUE / 4, Actionable.SIMULATE, US);
                assertTrue(room == theirs, "Round " + round + ": we say " + room + ", AE2 says " + theirs + " for " + disk.getUsedBytes() + " of " + disk.getTotalBytes() + " bytes");
                if (random.nextInt(4) == 0) disk.extract(kind, 1 + random.nextInt(5000), Actionable.MODULATE, US);
                else if (room > 0) disk.insert(kind, random.nextInt(10) == 0 ? room : 1 + (long) (random.nextDouble() * random.nextDouble() * room / 8), Actionable.MODULATE, US);
                ours.set(kind, disk.getAvailableStacks().get(kind));
                assertTrue(ours.usedBytes() == disk.getUsedBytes(), "We count " + ours.usedBytes() + " bytes, AE2 " + disk.getUsedBytes());
            }
        }
        h.succeed();
    }

    /** MEGA's bulk cell: nothing without a partition, any amount of the one thing with it. */
    @GameTest(template = "empty")
    public static void aBulkCellTakesTheOneThingItIsSetTo(GameTestHelper h) {
        var item = Registry.ITEM.getOptional(new ResourceLocation("megacells:bulk_item_cell"));
        assertTrue(item.isPresent() == ModList.get().isLoaded("megacells"), "Missing bulk cell");
        if (item.isPresent()) {
            var stack = new ItemStack(item.get());
            assertTrue(StorageCells.isCellHandled(stack), "Drives do not take it");
            assertTrue(StorageCells.getCellInventory(stack, null).insert(COBBLE, 10, Actionable.MODULATE, US) == 0, "It takes things without a partition");
            ((ICellWorkbenchItem) stack.getItem()).getConfigInventory(stack).setStack(0, new GenericStack(COBBLE, 0));
            var disk = StorageCells.getCellInventory(stack, null);
            assertTrue(disk.insert(AEItemKey.of(Items.DIRT), 10, Actionable.MODULATE, US) == 0, "It takes something else");
            assertTrue(disk.insert(COBBLE, 1L << 40, Actionable.MODULATE, US) == 1L << 40, "It is not bottomless");
            assertTrue(disk.extract(COBBLE, Long.MAX_VALUE, Actionable.SIMULATE, US) == 1L << 40, "It lost some");
        }
        h.succeed();
    }

    /** ExtendedAE's infinity cell: takes its one thing and forgets it, but never runs out. */
    @GameTest(template = "empty")
    public static void anInfinityCellSwallowsItsOneThing(GameTestHelper h) {
        var cell = infinityCell(COBBLE);
        assertTrue(!cell.isEmpty() == ModList.get().isLoaded("expatternprovider"), "Missing infinity cell");
        if (!cell.isEmpty()) {
            var disk = StorageCells.getCellInventory(cell, null);
            long before = disk.getAvailableStacks().get(COBBLE);
            assertTrue(disk.insert(COBBLE, 1_000_000, Actionable.MODULATE, US) == 1_000_000, "It does not take it");
            assertTrue(disk.getAvailableStacks().get(COBBLE) == before, "It keeps count after all");
            assertTrue(disk.extract(COBBLE, 1L << 40, Actionable.MODULATE, US) == 1L << 40, "It ran out");
            assertTrue(disk.insert(AEItemKey.of(Items.DIRT), 10, Actionable.MODULATE, US) == 0, "It takes something else");
        }
        h.succeed();
    }

    /** Stands in for the defrag cell. */
    private static final class PaperCell implements ICellHandler {
        @Override public boolean isCell(ItemStack stack) { return stack.is(Items.PAPER); }
        @Override public StorageCell getCellInventory(ItemStack stack, ISaveProvider host) { return isCell(stack) ? new Inside() : null; }

        private static final class Inside implements StorageCell {
            @Override public CellState getStatus() { return CellState.TYPES_FULL; }
            @Override public double getIdleDrain() { return 0; }
            @Override public void persist() {}
            @Override public Component getDescription() { return Component.literal("paper"); }
        }
    }

    /** Nothing without ExtendedAE. */
    static ItemStack infinityCell(AEKey kind) {
        var cell = Registry.ITEM.getOptional(new ResourceLocation("expatternprovider:infinity_cell")).map(ItemStack::new).orElse(ItemStack.EMPTY);
        if (!cell.isEmpty()) {
            cell.addTagElement("record", kind.toTagGeneric());
            // This version accepts its own item only with a void card.
            ((ICellWorkbenchItem) cell.getItem()).getUpgrades(cell).addItems(AEItems.VOID_CARD.stack());
        }
        return cell;
    }

    static StorageCell original(DriveBlockEntity drive, int index) {
        var slots = DriveCells.mounted(drive);
        return slots == null ? null : DriveCells.original(slots[index]);
    }

    static BlockPos power(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        h.getLevel().setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        return pos;
    }

    static DriveBlockEntity drive(ServerLevel level, BlockPos pos, ItemStack... disks) {
        level.setBlockAndUpdate(pos, AEBlocks.DRIVE.block().defaultBlockState());
        var drive = (DriveBlockEntity) level.getBlockEntity(pos);
        for (int i = 0; i < disks.length; i++) drive.getInternalInventory().setItemDirect(i, disks[i]);
        return drive;
    }

    static ItemStack disk(ItemStack disk, long cobble) {
        StorageCells.getCellInventory(disk, null).insert(COBBLE, cobble, Actionable.MODULATE, US);
        return disk;
    }

    private static long total(DriveBlockEntity drive) {
        var grid = drive.getMainNode().getGrid();
        return grid == null ? 0 : grid.getStorageService().getInventory().getAvailableStacks().get(COBBLE);
    }

    /** What is written to the world for the disk in its first slot. */
    private static long saved(DriveBlockEntity drive) {
        drive.saveWithFullMetadata();
        var disk = drive.getInternalInventory().getStackInSlot(0);
        return disk.hasTag() ? Arrays.stream(disk.getTag().getLongArray("amts")).sum() : 0;
    }
}
