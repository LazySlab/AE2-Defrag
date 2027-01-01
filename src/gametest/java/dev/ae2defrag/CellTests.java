package dev.ae2defrag;

import static dev.ae2defrag.CellFixtures.*;
import static dev.ae2defrag.DiskFixtures.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

import com.gtnewhorizons.horizonqa.api.GameTestHelper;
import com.gtnewhorizons.horizonqa.api.annotation.GameTest;
import com.gtnewhorizons.horizonqa.api.annotation.GameTestHolder;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.ICellWorkbenchItem;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.me.GridAccessException;
import appeng.me.cache.NetworkMonitor;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagLong;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

@GameTestHolder(AE2Defrag.ID)
public class CellTests {
    @GameTest
    public static void itCanBeCrafted(GameTestHelper h) {
        var defs = AEApi.instance().definitions();
        var m = defs.materials();
        var one = craft(h, defs.blocks().iOPort(), m.emptyStorageCell(), m.engProcessor(), m.cell1kPart());
        var two = craft(h, m.emptyStorageCell(), m.engProcessor());
        h.assertTrue(one != null && one.getItem() == AE2Defrag.CELL && one.stackSize == 1, "Main recipe made " + one);
        h.assertTrue(two != null && two.getItem() == AE2Defrag.SECONDARY_CELL && two.stackSize == 1, "Secondary recipe made " + two);
        h.assertEquals(3, AE2Defrag.CELL.getUpgradesInventory(one).getSizeInventory(), "Upgrade slots");
        h.assertTrue(!(two.getItem() instanceof ICellWorkbenchItem) && AE2Defrag.SECONDARY_CELL.speed(two) == 0, "Secondary accepts upgrades or supplies speed");
        h.succeed();
    }

    @GameTest
    public static void asFastAsTheIoPorts(GameTestHelper h) {
        var m = AEApi.instance().definitions().materials();
        var kinds = List.of(m.cardSpeed(), m.cardSuperSpeed(), m.cardSuperluminalSpeed());
        long[][] factors = {{2, 4, 8}, {16, 128, 1024}, {131072, 8388608, 536870912}};
        h.assertEquals(256L, AE2Defrag.CELL.speed(main(0)), "No upgrades");
        for (int i = 0; i < kinds.size(); i++) {
            var cards = new ArrayList<IItemDefinition>();
            for (int n = 0; n < 3; n++) {
                var upgrades = AE2Defrag.CELL.getUpgradesInventory(mainWith(cards.toArray(new IItemDefinition[0])));
                h.assertTrue(upgrades.isItemValidForSlot(n, cell(kinds.get(i))), "Card " + i + " rejected at slot " + n);
                cards.add(kinds.get(i));
                var stack = mainWith(cards.toArray(new IItemDefinition[0]));
                h.assertEquals(256 * factors[i][n], AE2Defrag.CELL.speed(stack), "Card " + i + " through slot " + n);
            }
        }
        h.assertEquals(256L * 2 * 16 * 131072, AE2Defrag.CELL.speed(mainWith(m.cardSpeed(), m.cardSuperSpeed(), m.cardSuperluminalSpeed())), "Mixed cards");
        h.succeed();
    }

    @GameTest(timeoutTicks = 300)
    public static void theBigPilesEndUpOnTheBigDisk(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var small = filled(filled(cell(items.cell1k()), COBBLE, 3000), DIRT, 5);
        var big = filled(filled(cell(items.cell64k()), COBBLE, 9000), SAND, 40000);
        var d = drive(h, 1, small, big, main(0));
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(12000, mounted(d, 1, COBBLE), "Cobblestone on large cell");
            h.assertEquals(0, mounted(d, 0, COBBLE), "Cobblestone left on small cell");
            h.assertEquals(40000, mounted(d, 1, SAND), "Sand");
            h.assertEquals(5, mounted(d, 0, DIRT) + mounted(d, 1, DIRT), "Dirt");
            status(h, d, 2, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    /** A matter cannon in a drive gets its ammunition, and again whenever some is gone. */
    @GameTest(timeoutTicks = 600)
    public static void aCannonIsLoaded(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var nugget = AEItemStack.create(new ItemStack(Items.gold_nugget));
        var cannon = cell(items.massCannon());
        partition(cannon, nugget);
        var d = drive(h, 1, filled(filled(cell(items.cell64k()), nugget, 10000), COBBLE, 1000), cannon, main(0));
        long[] full = {0};
        h.startSequence().thenWaitUntil(() -> {
            h.assertTrue(mounted(d, 1, nugget) > 1000, "Not loaded yet");
            status(h, d, 2, DefragCell.GREEN, "tidy");
        }).thenExecute(() -> {
            full[0] = mounted(d, 1, nugget);
            h.assertEquals(100L, size(d.getCellInvBySlot(1).injectItems(nugget.copy().setStackSize(100), Actionable.SIMULATE, new BaseActionSource())), "It holds " + full[0] + " and still takes some of 100. Left over");
            h.assertEquals(10000 - full[0], mounted(d, 0, nugget), "What is too much for it");
            d.getCellInvBySlot(1).extractItems(nugget.copy().setStackSize(full[0] - 10), Actionable.MODULATE, new BaseActionSource());
        }).thenWaitUntil(() -> {
            h.assertEquals(Math.min(full[0], 10000 - full[0] + 10), mounted(d, 1, nugget), "Loaded again");
            h.assertEquals(1000, mounted(d, 0, COBBLE), "Cobblestone");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 300)
    public static void allDrivesWithADefragCellAreOne(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var one = drive(h, 1, filled(cell(items.cell4k()), COBBLE, 3000), main(1));
        var alone = driveAt(h, 2, 1, filled(cell(items.cell4k()), COBBLE, 700));
        var two = drive(h, 3, filled(cell(items.cell64k()), COBBLE, 100));
        two.setInventorySlotContents(9, secondary());
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(3100, mounted(two, 0, COBBLE), "Combined pile");
            h.assertEquals(0, mounted(one, 0, COBBLE), "Old pile");
            h.assertEquals(700, mounted(alone, 0, COBBLE), "Drive without either cell");
            status(h, one, 1, DefragCell.GREEN, "tidy");
            status(h, two, 9, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 400)
    public static void onlyTheFastestCounts(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var one = drive(h, 1, filled(cell(items.cell16k()), COBBLE, 100000), main(0));
        var two = drive(h, 3, cell(items.cell64k()), main(2));
        driveAt(h, 2, 1, main(2));
        long[] last = {0, 0};
        h.onEachTick("shared budget", () -> {
            long now = mounted(two, 0, COBBLE);
            if (now < 0) return;
            long moved = now - last[0];
            h.assertTrue(moved <= 1024, "Moved " + moved + " in a tick");
            last[0] = now;
            last[1] = Math.max(last[1], moved);
        });
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(100000, mounted(two, 0, COBBLE), "Destination");
            h.assertEquals(0, mounted(one, 0, COBBLE), "Source");
            h.assertEquals(1024, last[1], "Peak transfer");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 300)
    public static void oneIsEnoughForADrive(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var d = drive(h, 1, main(1), filled(cell(items.cell4k()), COBBLE, 3000), cell(items.cell64k()), main(3), main(3));
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(3000, mounted(d, 2, COBBLE), "Destination");
            status(h, d, 3, DefragCell.GREEN, "tidy");
            for (int slot : new int[] {0, 4}) status(h, d, slot, DefragCell.NO_LIGHT, "one_is_enough");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 600)
    public static void secondaryOnesNeedAMainOne(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var one = drive(h, 1, filled(cell(items.cell4k()), COBBLE, 20000), secondary(), secondary());
        var two = drive(h, 3, cell(items.cell64k()), secondary());
        long[] kept = {0};
        Runnable idle = () -> {
            for (var d : List.of(one, two)) status(h, d, 1, DefragCell.RED, "no_main");
            status(h, one, 2, DefragCell.NO_LIGHT, "one_is_enough");
        };
        h.startSequence().thenWaitUntil(idle).thenIdle(40).thenExecute(() -> {
            idle.run();
            h.assertEquals(20000, mounted(one, 0, COBBLE), "Moved without main");
            two.setInventorySlotContents(2, main(0));
        }).thenWaitUntil(() -> h.assertTrue(mounted(two, 0, COBBLE) > 0, "Transfer not started")).thenExecute(() -> {
            kept[0] = mounted(two, 0, COBBLE);
            two.setInventorySlotContents(2, null);
        }).thenWaitUntil(idle).thenIdle(40).thenExecute(() -> {
            h.assertTrue(kept[0] < 20000, "Did not interrupt the transfer");
            h.assertEquals(kept[0], mounted(two, 0, COBBLE), "Kept moving after removal");
            h.assertEquals(20000 - kept[0], mounted(one, 0, COBBLE), "Source after removal");
            two.setInventorySlotContents(2, main(3));
        }).thenWaitUntil(() -> {
            h.assertEquals(20000, mounted(two, 0, COBBLE), "Resumed transfer");
            h.assertEquals(0, mounted(one, 0, COBBLE), "Source after restart");
            status(h, one, 1, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 600)
    public static void itPaysForEveryItemAndWaitsForPower(GameTestHelper h) {
        var battery = battery(h);
        var items = AEApi.instance().definitions().items();
        var d = drive(h, 1, filled(cell(items.cell4k()), COBBLE, 20000), cell(items.cell64k()), main(0));
        long[] at = new long[2];
        h.startSequence().thenWaitUntil(() -> h.assertTrue(battery.getProxy().getNode() != null, "Battery not ready"))
                .thenExecute(() -> battery.injectAEPower(5000, Actionable.MODULATE))
                .thenWaitUntil(() -> h.assertTrue(battery.getAECurrentPower() < 1 && mounted(d, 1, COBBLE) > 0, "Battery not drained")).thenExecute(() -> {
                    at[0] = mounted(d, 1, COBBLE);
                    h.assertTrue(at[0] <= 5000 && at[0] > 3000, "Moved " + at[0] + " for 5000 AE");
                    h.assertEquals(20000, mounted(d, 0, COBBLE) + at[0], "Contents when empty");
                }).thenIdle(30).thenExecute(() -> {
                    h.assertEquals(at[0], mounted(d, 1, COBBLE), "Moved without power");
                    battery.injectAEPower(50000, Actionable.MODULATE);
                    at[1] = h.getWorld().getTotalWorldTime();
                }).thenWaitUntil(() -> h.assertTrue(mounted(d, 1, COBBLE) == 20000, "Transfer not resumed")).thenExecute(() -> {
                    long ticks = h.getWorld().getTotalWorldTime() - at[1], left = 20000 - at[0];
                    double used = 50000 - battery.getAECurrentPower();
                    h.assertTrue(used >= left - 1 && used < left + (ticks + 5) * 40, "Used " + used + " AE for " + left + " in " + ticks + " ticks");
                    h.assertTrue(ticks >= left / 256 - 1, "Moved too fast after recharging");
                    h.assertEquals(0, mounted(d, 0, COBBLE), "Source after recharging");
                }).thenSucceed();
    }

    @GameTest(timeoutTicks = 600)
    public static void theNetworkStaysOnline(GameTestHelper h) {
        var battery = battery(h);
        var defs = AEApi.instance().definitions();
        var d = drive(h, 1, filled(cell(defs.items().cell64k()), COBBLE, 400000), cell(defs.items().cell256k()), mainWith(defs.materials().cardSuperluminalSpeed()));
        int[] ticks = {0}, given = {0};
        h.onEachTick("limited power supply", () -> {
            long moved = mounted(d, 1, COBBLE);
            if (battery.getProxy().getNode() == null || moved >= 400000) return;
            if (moved > 0) {
                ticks[0]++;
                h.assertTrue(d.isPowered() && battery.getAECurrentPower() > 100, "Network went dark with " + battery.getAECurrentPower() + " AE");
                h.assertTrue(moved + battery.getAECurrentPower() <= given[0], "Moved " + moved + " for " + given[0] + " AE");
                if (ticks[0] > 20) h.assertEquals(DefragCell.ORANGE, d.getCellStatus(2), "Not showing activity");
            }
            int charge = given[0] == 0 ? 22000 : 2000;
            battery.injectAEPower(charge, Actionable.MODULATE);
            given[0] += charge;
        });
        h.startSequence().thenWaitUntil(() -> h.assertTrue(mounted(d, 1, COBBLE) == 400000, "Transfer not finished")).thenExecute(() -> {
            h.assertEquals(0, mounted(d, 0, COBBLE), "Source");
            h.assertTrue(ticks[0] > 20 && ticks[0] < 220, "At 2000 AE per tick it took " + ticks[0]);
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 1200)
    public static void fullDisksSwapPlaces(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var big = filled(filled(cell(items.cell16k()), DIRT, 300), SAND, 500);
        var small = filled(cell(items.cell1k()), COBBLE, 1500);
        var stone = AEItemStack.create(new ItemStack(Blocks.stone));
        var gravel = AEItemStack.create(new ItemStack(Blocks.gravel));
        long stones = insert(open(big, stone), stone, Integer.MAX_VALUE, Actionable.MODULATE);
        long gravels = insert(open(small, gravel), gravel, Integer.MAX_VALUE, Actionable.MODULATE);
        var d = drive(h, 1, small, big, main(3));
        var before = java.util.Map.of(COBBLE, 1500L, DIRT, 300L, SAND, 500L, stone, stones, gravel, gravels);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(mounted(d, 1, COBBLE) == 1500 && mounted(d, 0, COBBLE) == 0, "Full cells not swapped"))
                .thenIdle(40).thenExecute(() -> {
                    h.assertEquals(before, all(List.of(d), false), "Totals after swapping full disks");
                    h.assertEquals(1500, mounted(d, 1, COBBLE), "Moved back");
                }).thenSucceed();
    }

    @GameTest(timeoutTicks = 300)
    public static void disksWithRulesOfTheirOwn(GameTestHelper h) {
        power(h);
        var defs = AEApi.instance().definitions();
        var items = defs.items();
        var trash = cell(items.cell1k());
        upgrade(trash, defs.materials().cardVoidOverflow());
        filled(trash, COBBLE, 11);
        var limited = cell(items.cell4k());
        limited.setTagInfo("cellRestrictionAmount", new NBTTagLong(100));
        filled(limited, COBBLE, 12);
        h.assertEquals(88, insert(open(limited, COBBLE), COBBLE, 200, Actionable.SIMULATE), "Fixture amount limit");
        var d = drive(h, 1, trash, limited, filled(cell(items.cell4k()), COBBLE, 3000), cell(items.cell64k()), main(0));
        h.startSequence().thenWaitUntil(() -> h.assertTrue(mounted(d, 3, COBBLE) == 3000, "Ordinary cells not sorted")).thenIdle(40).thenExecute(() -> {
            h.assertEquals(11, mounted(d, 0, COBBLE), "Overflow destruction cell");
            h.assertEquals(12, mounted(d, 1, COBBLE), "Amount-restricted cell");
            h.assertEquals(0, mounted(d, 2, COBBLE), "Ordinary source");
            h.assertEquals(3000, mounted(d, 3, COBBLE), "Ordinary destination");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 300)
    public static void partitionOreAndStickyRulesSurviveSorting(GameTestHelper h) {
        power(h);
        var defs = AEApi.instance().definitions();
        var items = defs.items();
        var iron = AEItemStack.create(new ItemStack(Items.iron_ingot));
        var gold = AEItemStack.create(new ItemStack(Items.gold_ingot));
        var sticky = cell(items.cell1k());
        partition(sticky, COBBLE);
        upgrade(sticky, defs.materials().cardSticky());
        var ore = cell(items.cell1k());
        upgrade(ore, defs.materials().cardOreFilter());
        ((ICellWorkbenchItem) ore.getItem()).setOreFilter(ore, "ingot*");
        var mixed = filled(filled(filled(filled(cell(items.cell64k()), COBBLE, 850), iron, 120), gold, 240), DIRT, 1000);
        var d = drive(h, 1, sticky, ore, main(0));
        var other = drive(h, 3, mixed, secondary());
        h.startSequence().thenWaitUntil(() -> {
            h.assertEquals(850, mounted(d, 0, COBBLE), "Partition");
            h.assertEquals(120, mounted(d, 1, iron), "Ore filter: iron");
            h.assertEquals(240, mounted(d, 1, gold), "Ore filter: gold");
            h.assertEquals(1000, mounted(other, 0, DIRT), "Unlisted kind");
            status(h, d, 2, DefragCell.GREEN, "tidy");
        }).thenExecute(() -> {
            // Sticky must win both the network insertion and the next layout.
            other.setPriority(100);
            h.assertEquals(64, insert(network(h, d), COBBLE, 64, Actionable.MODULATE), "Network insertion");
            h.assertEquals(914, mounted(d, 0, COBBLE), "Sticky partition lost to higher priority");
            h.assertEquals(0, mounted(other, 0, COBBLE), "Other drive admitted a sticky kind");
        }).thenIdle(40).thenExecute(() -> {
            h.assertEquals(java.util.Map.of(COBBLE, 914L, iron, 120L, gold, 240L, DIRT, 1000L), all(List.of(d, other), false), "Partition totals");
            h.assertEquals(914, mounted(d, 0, COBBLE), "Sticky pile moved back");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 2400)
    public static void nothingIsEverLostOrMadeUp(GameTestHelper h) {
        throwEverythingAt(h, List.of(secondary(), main(2), secondary()));
    }

    @GameTest(timeoutTicks = 2400)
    public static void neitherByTheFastOne(GameTestHelper h) {
        var card = AEApi.instance().definitions().materials().cardSuperluminalSpeed();
        throwEverythingAt(h, List.of(main(1), secondary(), mainWith(card, card, card)));
    }

    /** Keep farms and crafting running for 300 ticks. Each accepted insertion and extraction changes the ledger exactly once. */
    private static void throwEverythingAt(GameTestHelper h, List<ItemStack> cells) {
        power(h);
        var random = new Random(7);
        var defs = AEApi.instance().definitions();
        var items = defs.items();
        var types = List.of(items.cell1k(), items.cell4k(), items.cell16k(), items.cell64k());
        var kinds = new ArrayList<IAEItemStack>();
        for (int i = 0; i < 120; i++) {
            var stack = new ItemStack(Items.paper);
            stack.setStackDisplayName("kind-" + i);
            kinds.add(AEItemStack.create(stack));
        }
        var drives = List.of(drive(h, 1), drive(h, 3), driveAt(h, 2, 1));
        var expected = new HashMap<IAEStack<?>, Long>();
        for (var d : drives) for (int slot = 0; slot < 4; slot++) {
            var disk = cell(types.get(slot == 3 ? 3 : random.nextInt(types.size())));
            if (slot == 1) {
                var allowed = new IAEStack<?>[20];
                for (int i = 0; i < allowed.length; i++) allowed[i] = kinds.get(random.nextInt(kinds.size()));
                partition(disk, allowed);
            }
            if (slot == 2) upgrade(disk, defs.materials().cardDistribution());
            var inside = open(disk, COBBLE);
            for (int i = 0; i < 40; i++) {
                var kind = kinds.get(random.nextInt(kinds.size()));
                long put = insert(inside, kind, 1 + random.nextInt(i % 10 == 0 ? 9000 : 300), Actionable.MODULATE);
                if (put > 0) expected.merge(kind, put, Long::sum);
            }
            d.setInventorySlotContents(slot, disk);
        }
        for (int i = 0; i < drives.size(); i++) {
            var fluid = fluidCell("CELL64KM");
            var water = water();
            var lava = AEFluidStack.create(new FluidStack(FluidRegistry.LAVA, 1));
            var inventory = open(fluid, water);
            for (int j = 0; j < 40; j++) {
                var kind = j % 2 == 0 ? water : lava;
                h.assertEquals(12345, insert(inventory, kind, 12345, Actionable.MODULATE), "Fluid setup");
                expected.merge(kind, 12345L, Long::sum);
            }
            drives.get(i).setInventorySlotContents(4, fluid);
            drives.get(i).setInventorySlotContents(9, cells.get(i));
        }
        h.startSequence().thenWaitUntil(() -> h.assertTrue(drives.stream().allMatch(TileDrive::isPowered), "Drives not powered")).thenExecuteFor(300, () -> {
            var grid = network(h, drives.get(0));
            var kind = kinds.get(random.nextInt(kinds.size()));
            long put = insert(grid, kind, 1 + random.nextInt(200), Actionable.MODULATE);
            if (put > 0) expected.merge(kind, put, Long::sum);
            kind = kinds.get(random.nextInt(kinds.size()));
            long taken = extract(grid, kind, 1 + random.nextInt(300), Actionable.MODULATE);
            if (taken > 0) expected.merge(kind, -taken, Long::sum);
            expected.values().removeIf(n -> n == 0);
            h.assertTrue(all(drives, false).equals(expected), "Conservation failed during network traffic");
        }).thenWaitUntil(() -> {
            h.assertTrue(all(drives, false).equals(expected), "Conservation failed after network traffic");
            var places = all(drives, true);
            places.values().removeIf(n -> n == 1);
            h.assertTrue(places.isEmpty(), "Still split: " + places);
            for (var d : drives) status(h, d, 9, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    @GameTest(timeoutTicks = 400)
    public static void aDiskMayBePutInWhileThingsMove(GameTestHelper h) {
        var items = AEApi.instance().definitions().items();
        changeDisksWhileMoving(h, cell(items.cell4k()), cell(items.cell64k()), COBBLE, 30000);
    }

    private static void changeDisksWhileMoving(GameTestHelper h, ItemStack small, ItemStack big, IAEStack<?> kind, long total) {
        power(h);
        var one = drive(h, 1, filled(small, kind, total), main(0));
        var two = drive(h, 3, big, secondary());
        var random = new Random(9);
        int[] changes = new int[2];
        h.onEachTick("changing a spare slot must not undo a transfer", () -> {
            if (!one.isPowered() || !two.isPowered()) return;
            var drive = random.nextBoolean() ? one : two;
            long moved = mounted(two, 0, kind);
            if (moved > 0 && moved < total && random.nextInt(3) == 0) {
                boolean insert = drive.getStackInSlot(5) == null;
                drive.setInventorySlotContents(5, insert ? cell(AEApi.instance().definitions().items().cell1k()) : null);
                changes[insert ? 0 : 1]++;
            }
            h.assertEquals(total, mounted(one, 0, kind) + mounted(two, 0, kind), "Total after changing a spare slot");
        });
        h.startSequence().thenWaitUntil(() -> h.assertEquals(total, mounted(two, 0, kind), "Transfer unfinished"))
                .thenExecute(() -> h.assertTrue(changes[0] > 0 && changes[1] > 0, "No insertion or removal during transfer"))
                .thenSucceed();
    }

    /** While the ME Storage Reshuffle is at work nobody else may touch the network. */
    @GameTest(timeoutTicks = 400)
    public static void itWaitsWhileTheNetworkIsLocked(GameTestHelper h) {
        power(h);
        var items = AEApi.instance().definitions().items();
        var one = drive(h, 1, filled(cell(items.cell4k()), COBBLE, 30000), main(0));
        var two = drive(h, 3, cell(items.cell64k()), secondary());
        long[] moved = {0};
        h.startSequence().thenWaitUntil(() -> h.assertTrue(mounted(two, 0, COBBLE) > 0, "Transfer not started")).thenExecute(() -> {
            lock(two, true);
            moved[0] = mounted(two, 0, COBBLE);
            h.assertTrue(moved[0] < 30000, "Already finished");
        }).thenIdle(30).thenExecute(() -> {
            h.assertEquals(moved[0], mounted(two, 0, COBBLE), "Moved while locked");
            h.assertEquals(30000 - moved[0], mounted(one, 0, COBBLE), "Taken while locked");
            status(h, one, 1, DefragCell.ORANGE, "reshuffling");
            lock(two, false);
        }).thenWaitUntil(() -> {
            h.assertEquals(30000, mounted(two, 0, COBBLE), "Not finished after unlocking");
            h.assertEquals(0, mounted(one, 0, COBBLE), "Left behind");
            status(h, one, 1, DefragCell.GREEN, "tidy");
        }).thenSucceed();
    }

    private static void lock(TileDrive drive, boolean locked) {
        try {
            ((NetworkMonitor<?>) drive.getProxy().getStorage().getMEMonitor(COBBLE.getStackType())).setLocked(locked);
        } catch (GridAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A save may already include this tick's trade. Compare the latest two snapshots even on ticks when neither was written. */
    @GameTest(template = "wide", timeoutTicks = 600)
    public static void chunksThatTradedAreSavedTogether(GameTestHelper h) {
        var defs = AEApi.instance().definitions();
        int x = 16 - (h.absolute(1, 2, 2).x() & 15);
        h.setBlock(x, 3, 2, defs.blocks().creativeEnergyController().maybeBlock().get());
        var one = drive(h, x, filled(cell(defs.items().cell4k()), COBBLE, 30000), main(0));
        var two = drive(h, x + 1, cell(defs.items().cell64k()), secondary());
        h.assertTrue(one.xCoord >> 4 != two.xCoord >> 4, "Drives in same chunk");
        var saves = new Saves(one, two);
        MinecraftForge.EVENT_BUS.register(saves);
        h.afterTest(() -> MinecraftForge.EVENT_BUS.unregister(saves));
        var random = new Random(3);
        int[] checked = {0};
        Runnable check = () -> {
            if (saves.counts[0] < 0 || saves.counts[1] < 0) return;
            h.assertEquals(30000, saves.counts[0] + saves.counts[1], "Serialized totals at step " + ++checked[0]);
        };
        h.startSequence().thenWaitUntil(() -> h.assertTrue(mounted(two, 0, COBBLE) > 0, "Transfer not started")).thenIdle(1).thenExecuteForAtStart(120, () -> {
            check.run();
            if (random.nextInt(3) == 0) return;
            var drive = random.nextBoolean() ? one : two;
            var world = h.getWorld();
            try {
                world.theChunkProviderServer.currentChunkLoader.saveChunk(world, world.getChunkFromBlockCoords(drive.xCoord, drive.zCoord));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).thenIdle(1).thenExecute(() -> {
            check.run();
            h.assertTrue(checked[0] > 30, "Only " + checked[0] + " pairs checked");
            for (int i = 0; i < 2; i++) h.assertTrue(saves.writes[i] > 10, "Too few saves of chunk " + i);
            h.assertEquals(30000, mounted(two, 0, COBBLE), "Cross-chunk transfer not finished");
            h.assertEquals(0, mounted(one, 0, COBBLE), "Source after saves");
        }).thenSucceed();
    }

    @GameTestHolder(value = AE2Defrag.ID, requiredMods = "ae2fc")
    public static class FluidTests {
        @GameTest(timeoutTicks = 400)
        public static void aDiskMayBePutInWhileWaterMoves(GameTestHelper h) {
            changeDisksWhileMoving(h, fluidCell("CELL64K"), fluidCell("ARTIFICIAL_UNIVERSE_CELL"), water(), 30000123);
        }

        @GameTest(timeoutTicks = 400)
        public static void itemsAndFluidsShareTheBudgetButNotTheDisks(GameTestHelper h) {
            power(h);
            var items = AEApi.instance().definitions().items();
            var water = water();
            var lava = AEFluidStack.create(new FluidStack(FluidRegistry.LAVA, 1));
            var small = filled(fluidCell(), water, 600123);
            var hotCell = filled(fluidCell(), lava, 210321);
            var big = filled(filled(fluidCell("CELL64KM"), water, 2000), lava, 7000);
            var one = drive(h, 1, filled(cell(items.cell4k()), COBBLE, 3500), small, hotCell, main(0));
            var two = drive(h, 3, cell(items.cell64k()), big, secondary());
            long[] previous = {0, 2000, 7000, 0};
            h.onEachTick("shared item and fluid budget", () -> {
                if (!one.isPowered() || !two.isPowered()) return;
                long now = mounted(two, 0, COBBLE), wet = mounted(two, 1, water), hot = mounted(two, 1, lava);
                long used = now - previous[0] + (wet - previous[1] + 999) / 1000 + (hot - previous[2] + 999) / 1000;
                h.assertTrue(used <= 256, "Used " + used + " operations per tick");
                previous[0] = now;
                previous[1] = wet;
                previous[2] = hot;
                previous[3] = Math.max(previous[3], wet + hot);
                h.assertEquals(3500, now + mounted(one, 0, COBBLE), "Item total");
                h.assertEquals(602123, wet + mounted(one, 1, water), "Water total in mB");
                h.assertEquals(217321, hot + mounted(one, 2, lava), "Lava total in mB");
            });
            h.startSequence().thenWaitUntil(() -> {
                h.assertEquals(3500, mounted(two, 0, COBBLE), "Item destination");
                h.assertEquals(602123, mounted(two, 1, water), "Water destination");
                h.assertEquals(217321, mounted(two, 1, lava), "Lava destination");
                h.assertEquals(819444, previous[3], "Observed final transfer");
                status(h, two, 2, DefragCell.GREEN, "tidy");
            }).thenSucceed();
        }
    }
}
