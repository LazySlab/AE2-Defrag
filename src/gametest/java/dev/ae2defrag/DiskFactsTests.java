package dev.ae2defrag;

import static appeng.api.config.Actionable.MODULATE;
import static appeng.api.config.Actionable.SIMULATE;
import static dev.ae2defrag.DiskFixtures.*;

import java.util.Arrays;
import java.util.Random;

import appeng.api.AEApi;
import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.me.storage.CellInventory;
import appeng.me.storage.CellInventoryHandler;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import com.gtnewhorizons.horizonqa.api.GameTestHelper;
import com.gtnewhorizons.horizonqa.api.annotation.GameTest;
import com.gtnewhorizons.horizonqa.api.annotation.GameTestHolder;
import dev.ae2defrag.plan.Disk;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

/** The assumptions about AE2 that make moving stacks directly between mounted cells safe. */
@GameTestHolder(AE2Defrag.ID)
public final class DiskFactsTests {
    private static long saved(TileDrive drive) {
        var tag = new NBTTagCompound();
        drive.writeToNBT(tag);
        var stack = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("inv").getCompoundTag("item0"));
        return stored(stack, cobble());
    }

    @GameTest(timeoutTicks = 200)
    public static void movingAWholeKindLeavesTheNetworkAsItWas(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        power(h);
        var small = drive(h, 1, filled(cell(items.cell1k()), cobble(), 1000));
        var big = drive(h, 3, filled(cell(items.cell64k()), cobble(), 5000));
        h.startSequence().thenWaitUntil("both disks online", 150, () -> {
            var monitor = network(h, small);
            h.assertEquals(6000, extract(monitor, cobble(), Long.MAX_VALUE, SIMULATE), "Accessible total");
            h.assertEquals(6000, size(monitor.getStorageList().findPrecise(cobble())), "Initial terminal count");
        }).thenExecute("move one kind within a tick", () -> {
            long taken = extract(small.getCellInvBySlot(0), cobble(), Long.MAX_VALUE, MODULATE);
            h.assertEquals(1000, taken, "Whole source stack");
            h.assertEquals(taken, insert(big.getCellInvBySlot(0), cobble(), taken, MODULATE), "Moved stack");
            h.assertEquals(6000, extract(network(h, small), cobble(), Long.MAX_VALUE, SIMULATE), "Network total");
        }).thenIdle(5).thenExecute("check terminal and both saves", () -> {
            h.assertEquals(6000, size(network(h, small).getStorageList().findPrecise(cobble())), "Terminal count");
            h.assertEquals(0, saved(small), "Saved source");
            h.assertEquals(6000, saved(big), "Saved destination");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 200)
    public static void everyBlockThatHoldsDisksIsFound(GameTestHelper h) {
        power(h);
        var drive = drive(h, 1);
        h.setBlock(3, 2, 2, AEApi.instance().definitions().blocks().chest().maybeBlock().get());
        h.startSequence().thenWaitUntil("drive and chest join the grid", 150, () -> {
            network(h, drive);
            var grid = drive.getProxy().getNode().getGrid();
            int found = 0;
            for (var type : grid.getMachinesClasses()) if (IChestOrDrive.class.isAssignableFrom(type)) found += grid.getMachines(type).size();
            h.assertEquals(2, found, "All disk hosts");
            h.assertEquals(1, grid.getMachines(TileDrive.class).size(), "Only drives participate in defrag");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 200)
    public static void aThingOfOursFitsIntoADiskSlot(GameTestHelper h) {
        var stack = new ItemStack(AE2Defrag.SECONDARY_CELL);
        power(h);
        var drive = drive(h, 1, filled(cell(AEApi.instance().definitions().items().cell1k()), cobble(), 1000));
        h.assertTrue(!drive.isItemValidForSlot(1, new ItemStack(Items.stick)), "Drive takes ordinary items");
        h.assertTrue(drive.isItemValidForSlot(1, stack), "Drive rejects secondary cell");
        drive.setInventorySlotContents(1, stack);
        h.startSequence().thenWaitUntil("mounted next to a storage cell", 150, () -> {
            h.assertEquals(1000, extract(network(h, drive), cobble(), Long.MAX_VALUE, SIMULATE), "Other slot still works");
            var way = drive.getCellInvBySlot(1);
            h.assertTrue(way != null && way.getInternal() instanceof DefragCell.Inserted, "Missing secondary cell");
            var inserted = (DefragCell.Inserted) way.getInternal();
            inserted.show(new DefragCell.Status("idle", null, 0, DefragCell.ORANGE, 0));
            h.assertEquals(DefragCell.ORANGE, drive.getCellStatus(1), "Drive ignored cell light");
            h.assertEquals(0, insert(way, cobble(), 1, SIMULATE), "Secondary cell claims storage space");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 200)
    public static void aDriveRebuildsItsCells(GameTestHelper h) {
        var def = AEApi.instance().definitions().items().cell1k();
        power(h);
        var drive = drive(h, 1, filled(cell(def), cobble(), 5));
        h.startSequence().thenWaitUntil("first disk online", 150, () ->
                h.assertEquals(5, extract(network(h, drive), cobble(), 10, SIMULATE), "Initial disk"))
                .thenExecute("replace disk and change priority", () -> {
                    var old = drive.getCellInvBySlot(0).getInternal();
                    drive.setInventorySlotContents(0, null);
                    h.assertTrue(drive.getCellInvBySlot(0) == null, "Removed disk still mounted");
                    drive.setInventorySlotContents(0, filled(cell(def), cobble(), 17));
                    var replacement = drive.getCellInvBySlot(0).getInternal();
                    h.assertTrue(replacement != old, "Kept the removed inventory");
                    h.assertEquals(17, mounted(drive, 0, cobble()), "Replacement contents");
                    drive.setPriority(1);
                    h.assertTrue(drive.getCellInvBySlot(0).getInternal() != replacement, "Priority change kept the inventory");
                    h.assertEquals(17, mounted(drive, 0, cobble()), "Contents after priority change");
                }).thenSucceed();
    }

    @GameTest
    public static void aVoidCardMakesAFullDiskSayYes(GameTestHelper h) {
        var defs = AEApi.instance().definitions();
        var stack = cell(defs.items().cell1k());
        upgrade(stack, defs.materials().cardVoidOverflow());
        var disk = open(stack, cobble());
        h.assertEquals(1_000_000, insert(disk, cobble(), 1_000_000, MODULATE), "Reported acceptance");
        h.assertEquals(8128, stored(stack, cobble()), "Actually saved");
        h.assertEquals(1000, insert(disk, cobble(), 1000, SIMULATE), "Simulated acceptance when full");
        h.succeed();
    }

    @GameTest
    public static void aRestrictedDiskHasLessRoomThanItsBytesSuggest(GameTestHelper h) {
        var stack = cell(AEApi.instance().definitions().items().cell1k());
        stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound().setLong("cellRestrictionAmount", 123);
        var disk = open(stack, cobble());
        h.assertEquals(123, insert(disk, cobble(), 8128, SIMULATE), "Restricted room");
        h.assertEquals(123, insert(disk, cobble(), 8128, MODULATE), "Restricted insertion");
        h.assertEquals(123, stored(stack, cobble()), "Saved restricted amount");
        h.succeed();
    }

    @GameTest(timeoutTicks = 200)
    public static void typeLimitTakesPrecedenceOverDistributionPartition(GameTestHelper h) {
        var defs = AEApi.instance().definitions();
        var target = cell(defs.items().cell1k());
        partition(target, cobble());
        upgrade(target, defs.materials().cardDistribution());
        target.getTagCompound().setByte("cellRestrictionTypes", (byte) 4);
        long each = (1024 / 4 - 8) * 8;
        h.assertEquals(each, insert(open(target, cobble()), cobble(), Long.MAX_VALUE, SIMULATE), "Real per-kind limit");
        power(h);
        var one = drive(h, 1, target, new ItemStack(AE2Defrag.CELL));
        one.setPriority(1);
        var two = drive(h, 3, filled(cell(defs.items().cell4k()), cobble(), each + 700), new ItemStack(AE2Defrag.SECONDARY_CELL));
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(each + 700, mounted(one, 0, cobble()) + mounted(two, 0, cobble()), "Total");
            h.assertEquals(each, mounted(one, 0, cobble()), "The partitioned disk is full with that");
            CellFixtures.status(h, one, 1, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    @GameTest
    public static void weCountBytesTheWayTheDisksDo(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        var random = new Random(1);
        var kinds = new IAEItemStack[90];
        for (int i = 0; i < kinds.length; i++) {
            var paper = new ItemStack(Items.paper);
            paper.setStackDisplayName("Kind " + i);
            kinds[i] = AEItemStack.create(paper);
        }
        for (int round = 0; round < 60; round++) {
            var stack = cell(round % 3 == 0 ? items.cell1k() : round % 3 == 1 ? items.cell4k() : items.cell64k());
            compare(h, stack, kinds, round % 4 == 1, round % 5 == 2 ? 10 : 0, random, round);
        }
        h.succeed();
    }

    private static void compare(GameTestHelper h, ItemStack stack, IAEStack<?>[] kinds, boolean even, int listed, Random random, int round) {
        if (even) upgrade(stack, AEApi.instance().definitions().materials().cardDistribution());
        if (listed > 0) partition(stack, Arrays.copyOf(kinds, listed));
        var handler = (CellInventoryHandler<?>) open(stack, kinds[0]);
        var disk = (CellInventory<?>) handler.getCellInv();
        int perByte = disk.getStackType().getAmountPerByte();
        int max = (int) disk.getTotalItemTypes();
        // AE2 divides whole bytes, not individual items, between the listed kinds.
        long each = even ? (disk.getTotalBytes() / (listed == 0 ? max : listed) - disk.getBytesPerType()) * perByte : Long.MAX_VALUE;
        var size = new Disk.Size(disk.getTotalBytes(), disk.getBytesPerType(), max, perByte, each);
        var ours = new Disk<Integer>(size, 0, 0, listed > 0, i -> listed == 0 || i < listed);
        for (int i = 0; i < 400; i++) {
            int key = random.nextInt(listed == 0 ? kinds.length : Math.min(kinds.length, listed + 5));
            var kind = kinds[key];
            long room = ours.takes(key) ? ours.room(key) : 0;
            String where = "Round " + round + ", step " + i + ", kind " + key;
            h.assertEquals(room, insert(handler, kind, Long.MAX_VALUE, SIMULATE), where + ": room");
            long after = ours.amount(key);
            if (random.nextInt(4) == 0) {
                long request = 1 + random.nextInt(5000);
                long taken = Math.min(request, after);
                h.assertEquals(taken, extract(handler, kind, request, MODULATE), where + ": extraction");
                after -= taken;
            } else if (room > 0) {
                long put = random.nextInt(10) == 0 ? room : 1 + (long) (random.nextDouble() * random.nextDouble() * room / 8);
                h.assertEquals(put, insert(handler, kind, put, MODULATE), where + ": insertion");
                after += put;
            }
            ours.set(key, after);
            h.assertEquals(after, extract(handler, kind, Long.MAX_VALUE, SIMULATE), where + ": stored");
            h.assertEquals(ours.usedBytes(), disk.getUsedBytes(), where + ": used bytes");
        }
    }

    @GameTest
    public static void extremeCellsPreserveLongCounts(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        for (var def : new appeng.api.definitions.IItemDefinition[] {items.cellSingularity(), items.cellUniverse()}) {
            var stack = cell(def);
            longRoundTrip(h, stack, cobble());
        }
        var universe = cell(items.cellUniverse());
        upgrade(universe, AEApi.instance().definitions().materials().cardDistribution());
        var disk = open(universe, cobble());
        long each = (Long.MAX_VALUE / 16 / 63 - 16384) * 8;
        h.assertEquals(each, insert(disk, cobble(), Long.MAX_VALUE, SIMULATE), "Universe per-kind limit");
        h.assertEquals(each, insert(disk, cobble(), Long.MAX_VALUE, MODULATE), "Universe accepted amount");
        h.assertEquals(each, stored(universe, cobble()), "Universe saved amount");
        h.succeed();
    }

    @GameTest(timeoutTicks = 250)
    public static void singularityKeepsOneKindAndUniverseTakesMore(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        var paper = AEItemStack.create(new ItemStack(Items.paper));
        long pile = (1L << 52) + 17;
        var single = filled(cell(items.cellSingularity()), cobble(), pile);
        h.assertEquals(0, insert(open(single, paper), paper, 1, SIMULATE), "Singularity took a second kind");
        var universe = filled(cell(items.cellUniverse()), paper, pile);
        h.assertEquals(1, insert(open(universe, cobble()), cobble(), 1, SIMULATE), "Universe refused another kind");
        power(h);
        var small = filled(filled(cell(items.cell1k()), cobble(), 211), paper, 199);
        var one = drive(h, 1, single, new ItemStack(AE2Defrag.CELL));
        one.setPriority(1);
        var two = drive(h, 3, universe, small, new ItemStack(AE2Defrag.SECONDARY_CELL));
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(pile + 211, mounted(one, 0, cobble()), "Singularity total");
            h.assertEquals(0, mounted(one, 0, paper), "Singularity contents");
            h.assertEquals(pile + 199, mounted(two, 0, paper), "Universe total");
            h.assertEquals(0, mounted(two, 0, cobble()), "Lower priority duplicate");
            h.assertEquals(0, mounted(two, 1, cobble()) + mounted(two, 1, paper), "Small disk");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 200)
    public static void totalsTooLargeForThePlannerAreLeftAlone(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        long pile = 1L << 61;
        power(h);
        var d = drive(h, 1, filled(cell(items.cellSingularity()), cobble(), pile),
                filled(cell(items.cellUniverse()), cobble(), pile), new ItemStack(AE2Defrag.CELL));
        h.startSequence().thenWaitUntil(() -> CellFixtures.status(h, d, 2, DefragCell.RED, "unsafe_amount"))
                .thenIdle(40).thenExecute(() -> {
                    h.assertEquals(pile, mounted(d, 0, cobble()), "Singularity changed");
                    h.assertEquals(pile, mounted(d, 1, cobble()), "Universe changed");
                }).thenSucceed();
    }

    private static void longRoundTrip(GameTestHelper h, ItemStack stack, IAEStack<?> kind) {
        long amount = (1L << 52) + 17;
        filled(stack, kind, amount);
        h.assertEquals(amount, stored(stack, kind), "Long amount after reload");
        var disk = open(stack, kind);
        h.assertEquals(amount - 1, extract(disk, kind, amount - 1, MODULATE), "Long extraction");
        h.assertEquals(1, stored(stack, kind), "Last unit after reload");
        h.assertEquals(1, extract(disk, kind, Long.MAX_VALUE, MODULATE), "Last unit extracted");
        h.assertEquals(0, stored(stack, kind), "Empty after reload");
    }

    @GameTestHolder(value = AE2Defrag.ID, requiredMods = "ae2fc")
    public static final class FluidDiskFactsTests {
        @GameTest
        public static void fluidCellsCountMillibucketsAndWholeBytes(GameTestHelper h) {
            h.assertEquals(2048, water().getStackType().getAmountPerByte(), "mB per byte");
            h.assertEquals(1000, water().getStackType().getAmountPerUnit(), "mB per IO operation");
            var kinds = new IAEStack<?>[] {water(), AEFluidStack.create(new FluidStack(FluidRegistry.LAVA, 1))};
            compare(h, fluidCell(), kinds, false, 0, new Random(2), 0);
            compare(h, fluidCell("CELL64KM"), kinds, true, 2, new Random(3), 1);
            longRoundTrip(h, fluidCell("ARTIFICIAL_UNIVERSE_CELL"), water());
            h.succeed();
        }
    }
}
