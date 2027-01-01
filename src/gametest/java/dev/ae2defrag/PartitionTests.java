package dev.ae2defrag;

import java.util.List;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.ae2defrag.CellTests.cell;
import static dev.ae2defrag.CellTests.fill;
import static dev.ae2defrag.CellTests.in;
import static dev.ae2defrag.CellTests.secondary;

/** Partitioned disks are filled first, from bulk cells too. And bulk cells that are not set to anything get a partition from us. */
@GameTestHolder(AE2Defrag.ID)
@PrefixGameTestTemplate(false)
public final class PartitionTests {
    private static final IActionSource US = IActionSource.empty();
    private static final AEItemKey COBBLE = AEItemKey.of(Items.COBBLESTONE), DIRT = AEItemKey.of(Items.DIRT), SAND = AEItemKey.of(Items.SAND),
            NUGGET = AEItemKey.of(Items.GOLD_NUGGET), INGOT = AEItemKey.of(Items.GOLD_INGOT);

    /** Nothing if its mod is not there. */
    static ItemStack other(String id) { return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).map(ItemStack::new).orElse(ItemStack.EMPTY); }

    static ItemStack partitioned(ItemStack disk, AEKey... kinds) {
        var list = ((ICellWorkbenchItem) disk.getItem()).getConfigInventory(disk);
        for (int i = 0; i < kinds.length; i++) list.setStack(i, new GenericStack(kinds[i], 0));
        return disk;
    }

    private static List<AEKey> partition(DriveBlockEntity drive, int slot) {
        var disk = drive.getInternalInventory().getStackInSlot(slot);
        return List.copyOf(((ICellWorkbenchItem) disk.getItem()).getConfigInventory(disk).keySet());
    }

    private static long out(DriveBlockEntity drive, int slot, AEKey kind) { return drive.getOriginalCellInventory(slot).extract(kind, Long.MAX_VALUE, Actionable.SIMULATE, US); }

    /** The reason for all of this: a matter cannon in a drive gets its ammunition, and again whenever some is gone. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void aCannonIsLoaded(GameTestHelper h) {
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 1000, NUGGET, 10000),
                partitioned(AEItems.MATTER_CANNON.stack(), NUGGET), cell(0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, NUGGET) == 4032 && in(drive, 0, NUGGET) == 5968, "Not loaded yet"))
                .thenWaitUntil(() -> h.assertTrue(drive.getCellStatus(2) == CellState.EMPTY, "It is not content with that"))
                .thenExecute(() -> drive.getCellInventory(1).extract(NUGGET, 4000, Actionable.MODULATE, US))
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, NUGGET) == 4032 && in(drive, 0, NUGGET) == 1968 && in(drive, 0, COBBLE) == 1000, "Not loaded again"))
                .thenSucceed();
    }

    /** Partitioned disks first, then the bulk cell. What is in there already counts, too. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void aBulkCellGivesToPartitionedDisks(GameTestHelper h) {
        if (other("megacells:bulk_item_cell").isEmpty()) {
            h.succeed();
            return;
        }
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 1000, NUGGET, 500),
                partitioned(AEItems.MATTER_CANNON.stack(), NUGGET), fill(partitioned(other("megacells:bulk_item_cell"), NUGGET), NUGGET, 10000), cell(0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, NUGGET) == 4032 && in(drive, 0, NUGGET) == 0, "Not loaded yet"))
                .thenIdle(40)
                .thenExecute(() -> h.assertTrue(in(drive, 1, NUGGET) == 4032 && in(drive, 2, NUGGET) == 6468 && in(drive, 0, COBBLE) == 1000, "The rest is not in the bulk cell"))
                .thenSucceed();
    }

    /** A cannon does not take doors, whatever its partition says. The disk they are on does not take them back either, so they must not get out at all. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void whatNobodyTakesStaysWhereItIs(GameTestHelper h) {
        var door = AEItemKey.of(Items.OAK_DOOR);
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), partitioned(fill(AEItems.ITEM_CELL_1K.stack(), door, 5000), COBBLE),
                partitioned(AEItems.MATTER_CANNON.stack(), door, NUGGET), cell(0));
        h.onEachTick(() -> {
            long doors = in(drive, 0, door) + Math.max(0, in(drive, 3, door));
            h.assertTrue(drive.getOriginalCellInventory(0) == null || doors == 5000, "Only " + doors + " doors left");
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(drive.isPowered(), "The network is not up yet"))
                .thenIdle(60)
                .thenExecute(() -> drive.getInternalInventory().setItemDirect(3, fill(AEItems.ITEM_CELL_1K.stack(), NUGGET, 100)))
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, NUGGET) == 100, "It gave up on the cannon"))
                .thenSucceed();
    }

    /** With a compression card nuggets, ingots and blocks are all the same to a bulk cell. That must not add up to more than there is. */
    @GameTest(template = "empty", timeoutTicks = 900)
    public static void itBreaksUpIngotsForThem(GameTestHelper h) { breakUp(h, 20000, 0); }

    /** Whoever comes first gets it then. */
    @GameTest(template = "empty", timeoutTicks = 900)
    public static void asLongAsThereAreAny(GameTestHelper h) { breakUp(h, 1000, 0); }

    /** A disk that gives ingots to the bulk cell must not get them back as nuggets, make space for these, and so on. */
    @GameTest(template = "empty", timeoutTicks = 900)
    public static void nothingGoesRoundInCircles(GameTestHelper h) { breakUp(h, 230, 8128); }

    private static void breakUp(GameTestHelper h, long ingots, long there) {
        ItemStack bulk = other("megacells:bulk_item_cell"), card = other("megacells:compression_card");
        if (card.isEmpty()) {
            h.succeed();
            return;
        }
        ((ICellWorkbenchItem) bulk.getItem()).getUpgrades(bulk).addItems(card);
        fill(partitioned(bulk, INGOT), INGOT, ingots, NUGGET, 5);
        var middle = DiskFactsTests.power(h);
        var full = partitioned(AEItems.ITEM_CELL_1K.stack(), NUGGET, INGOT);
        var drive = there == 0 ? DiskFactsTests.drive(h.getLevel(), middle.west(), AEItems.ITEM_CELL_64K.stack(), full, bulk, partitioned(AEItems.MATTER_CANNON.stack(), NUGGET), cell(1))
                : DiskFactsTests.drive(h.getLevel(), middle.west(), AEItems.ITEM_CELL_64K.stack(), fill(full, INGOT, there), bulk, ItemStack.EMPTY, cell(1));
        h.onEachTick(() -> {
            if (drive.getOriginalCellInventory(2) == null) return;
            long nuggets = out(drive, 2, NUGGET);
            for (int slot : new int[] {0, 1, 3}) if (there == 0 || slot < 3) nuggets += in(drive, slot, NUGGET) + 9 * in(drive, slot, INGOT);
            h.assertTrue(nuggets == 9 * (ingots + there) + 5, "Worth " + nuggets + " nuggets");
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, NUGGET) > 0, "Not at work yet"))
                .thenWaitUntil(() -> h.assertTrue(drive.getCellStatus(4) == CellState.EMPTY, "Not done yet"))
                .thenIdle(60)
                .thenExecute(() -> {
                    h.assertTrue(drive.getCellStatus(4) == CellState.EMPTY, "It goes on forever");
                    h.assertTrue(there > 0 || in(drive, 3, NUGGET) == 4032, "The cannon has " + in(drive, 3, NUGGET));
                    h.assertTrue(ingots != 1000 || out(drive, 2, NUGGET) == 0, "There is something left");
                })
                .thenSucceed();
    }

    /** What an infinity cell gives comes from nowhere. Nobody asked us to fill disks with that. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void anInfinityCellGivesNothing(GameTestHelper h) {
        var infinity = other("extendedae:infinity_cobblestone_cell");
        if (infinity.isEmpty()) {
            h.succeed();
            return;
        }
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 1000, SAND, 10), partitioned(AEItems.ITEM_CELL_1K.stack(), COBBLE), infinity, cell(0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, COBBLE) == 1000 && in(drive, 0, COBBLE) == 0, "The cobblestone has not moved yet"))
                .thenIdle(60)
                .thenExecute(() -> h.assertTrue(in(drive, 1, COBBLE) == 1000, "There are " + in(drive, 1, COBBLE) + " now"))
                .thenSucceed();
    }

    /**
     * An empty bulk cell gets what there is most of, but not what another bulk cell or an infinity cell takes, wherever that is, nor what a partitioned disk
     * has space for. Then it is the turn of the next. Without a defrag cell in its drive nothing happens to it.
     */
    private static void bulkCells(GameTestHelper h, DriveBlockEntity drive, int slot) {
        var blank = other("megacells:bulk_item_cell");
        var infinity = other("extendedae:infinity_cobblestone_cell");
        var far = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).east(), partitioned(blank.copy(), DIRT), blank.copy(), infinity.copy());
        var inside = drive.getInternalInventory();
        inside.setItemDirect(0, fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 3000, DIRT, 6000, SAND, 4000, NUGGET, 5500));
        inside.setItemDirect(1, partitioned(AEItems.MATTER_CANNON.stack(), NUGGET));
        inside.setItemDirect(2, cell(1));
        inside.setItemDirect(slot, blank.copy());
        inside.setItemDirect(slot + 1, blank.copy());
        var second = infinity.isEmpty() ? COBBLE : NUGGET;
        long[] start = {0};
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(drive.isPowered() && drive.getOriginalCellInventory(slot) != null, "The network is not up yet"))
                .thenExecute(() -> start[0] = h.getTick())
                .thenWaitUntil(() -> h.assertTrue(!partition(drive, slot).isEmpty(), "Not set up yet"))
                .thenExecute(() -> {
                    h.assertTrue(h.getTick() - start[0] > 80, "It should wait for the rest to be put in, not just " + (h.getTick() - start[0]));
                    h.assertTrue(partition(drive, slot).equals(List.of(SAND)) && partition(drive, slot + 1).isEmpty(), "It is set to " + partition(drive, slot));
                })
                .thenWaitUntil(() -> h.assertTrue(in(drive, slot, SAND) == 4000 && in(drive, 0, SAND) == 0, "The sand is not there yet"))
                .thenWaitUntil(() -> h.assertTrue(!partition(drive, slot + 1).isEmpty(), "The other is not set up yet"))
                .thenExecute(() -> h.assertTrue(partition(drive, slot + 1).equals(List.of(second)), "The other is set to " + partition(drive, slot + 1)))
                .thenWaitUntil(() -> h.assertTrue(in(drive, slot + 1, second) == (infinity.isEmpty() ? 3000 : 1468) && in(drive, 0, second) == 0, "It is not there yet"))
                .thenExecute(() -> {
                    h.assertTrue(in(drive, 1, NUGGET) == 4032 && in(drive, 0, DIRT) == 6000, "The cannon has " + in(drive, 1, NUGGET));
                    h.assertTrue(partition(far, 1).isEmpty(), "It set up one that is none of our business");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 900)
    public static void emptyBulkCellsAreSetUp(GameTestHelper h) {
        if (other("megacells:bulk_item_cell").isEmpty()) h.succeed();
        else bulkCells(h, DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west()), 5);
    }

    @GameTest(template = "empty", timeoutTicks = 900)
    public static void soTheyAreInABiggerDrive(GameTestHelper h) {
        var big = other("extendedae:ex_drive");
        if (other("megacells:bulk_item_cell").isEmpty() || big.isEmpty()) {
            h.succeed();
            return;
        }
        var pos = DiskFactsTests.power(h).west();
        h.getLevel().setBlockAndUpdate(pos, Block.byItem(big.getItem()).defaultBlockState());
        bulkCells(h, (DriveBlockEntity) h.getLevel().getBlockEntity(pos), 17);
    }

    /** While it is busy with something else its plan gets old. What there was most of then may be gone by the time it chooses. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void itChoosesFromWhatIsThere(GameTestHelper h) {
        var blank = other("megacells:bulk_item_cell");
        if (blank.isEmpty()) {
            h.succeed();
            return;
        }
        // Putting the dirt together takes half a minute, and it is not for this one: there is another for it, without a defrag cell.
        DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).east(), partitioned(blank.copy(), DIRT));
        var drive = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west(), fill(AEItems.ITEM_CELL_256K.stack(), COBBLE, 200000, SAND, 50000),
                fill(AEItems.ITEM_CELL_256K.stack(), DIRT, 180000), fill(AEItems.ITEM_CELL_256K.stack(), DIRT, 180000), blank, cell(0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(drive.getCellStatus(4) == CellState.TYPES_FULL, "Not at work yet"))
                .thenExecute(() -> drive.getCellInventory(0).extract(COBBLE, 200000, Actionable.MODULATE, US))
                .thenWaitUntil(() -> h.assertTrue(!partition(drive, 3).isEmpty(), "Not set up yet"))
                .thenExecute(() -> h.assertTrue(partition(drive, 3).equals(List.of(SAND)), "It is set to " + partition(drive, 3)))
                .thenSucceed();
    }

    /** One that has something in it, or is set to something, is not ours to change. Nor is any if the server says so. What is in one is not for another either. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "no_partitions")
    public static void theOwnerHasTheLastWord(GameTestHelper h) {
        var blank = other("megacells:bulk_item_cell");
        if (blank.isEmpty()) {
            h.succeed();
            return;
        }
        var left = fill(partitioned(blank.copy(), DIRT), DIRT, 7);
        ((ICellWorkbenchItem) left.getItem()).getConfigInventory(left).clear();
        var drive = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west(), fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 3000, SAND, 4000, DIRT, 5000),
                left, partitioned(blank.copy(), SAND), secondary(), cell(0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(drive, 2, SAND) == 4000, "Not there yet"))
                .thenIdle(160)
                .thenExecute(() -> {
                    h.assertTrue(partition(drive, 1).isEmpty() && in(drive, 1, DIRT) == 7 && partition(drive, 2).equals(List.of(SAND)), "It changed one that is in use");
                    AE2Defrag.PARTITION.set(false);
                    drive.getInternalInventory().setItemDirect(5, blank.copy());
                })
                .thenIdle(160)
                .thenExecute(() -> {
                    boolean untouched = partition(drive, 5).isEmpty();
                    AE2Defrag.PARTITION.set(true);
                    h.assertTrue(untouched, "It does not care about the config");
                })
                .thenWaitUntil(() -> h.assertTrue(partition(drive, 5).equals(List.of(COBBLE)), "Not set up after all"))
                .thenSucceed();
    }
}
