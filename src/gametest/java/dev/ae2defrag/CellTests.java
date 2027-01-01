package dev.ae2defrag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.Random;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.util.AEColor;
import appeng.blockentity.networking.EnergyCellBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.util.ObfuscationReflectionHelper;
import net.neoforged.fml.ModList;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The defrag cell at work, in real drives with real disks. */
@GameTestHolder(AE2Defrag.ID)
@PrefixGameTestTemplate(false)
public final class CellTests {
    private static final IActionSource US = IActionSource.empty();
    private static final AEItemKey COBBLE = AEItemKey.of(Items.COBBLESTONE), DIRT = AEItemKey.of(Items.DIRT), SAND = AEItemKey.of(Items.SAND);

    static ItemStack cell(int speedCards) { return with(AE2Defrag.CELL.get(), AEItems.SPEED_CARD, speedCards); }
    static ItemStack secondary() { return new ItemStack(AE2Defrag.SECONDARY_CELL.get()); }
    static ItemStack extended(int speedCards) { return with(AE2Defrag.EXTENDED_CELL.get(), AEItems.SPEED_CARD, speedCards); }

    private static ItemStack with(DefragCell.Main item, ItemLike card, int cards) {
        var cell = new ItemStack(item);
        for (int i = 0; i < cards; i++) if (!item.getUpgrades(cell).addItems(new ItemStack(card)).isEmpty()) throw new IllegalArgumentException("Does not take " + (i + 1) + " " + card);
        return cell;
    }

    private static long speed(ItemStack cell) { return ((DefragCell.Inserted) StorageCells.getCellInventory(cell, null)).speed(); }

    static ItemStack fill(ItemStack disk, Object... kindsAndAmounts) {
        var cell = StorageCells.getCellInventory(disk, null);
        for (int i = 0; i < kindsAndAmounts.length; i += 2) {
            long amount = ((Number) kindsAndAmounts[i + 1]).longValue();
            if (cell.insert((AEKey) kindsAndAmounts[i], amount, Actionable.MODULATE, US) != amount) throw new IllegalArgumentException("Does not fit");
        }
        return disk;
    }

    static long in(DriveBlockEntity drive, int slot, AEKey kind) {
        var cell = drive.getOriginalCellInventory(slot);
        return cell == null ? -1 : cell.getAvailableStacks().get(kind);
    }

    static Map<AEKey, Long> all(List<DriveBlockEntity> drives) {
        var all = new HashMap<AEKey, Long>();
        for (var drive : drives) for (int i = 0; i < drive.getCellCount(); i++) {
            var cell = drive.getOriginalCellInventory(i);
            if (cell != null) for (var entry : cell.getAvailableStacks()) all.merge(entry.getKey(), entry.getLongValue(), Long::sum);
        }
        return all;
    }

    /** What this mod is for: a bigger disk is put in, and things sort themselves out. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void theBigPilesEndUpOnTheBigDisk(GameTestHelper h) {
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), fill(AEItems.ITEM_CELL_1K.stack(), COBBLE, 3000, DIRT, 5),
                fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 9000, SAND, 40000), cell(0));
        h.succeedWhen(() -> {
            h.assertTrue(in(drive, 1, COBBLE) == 12000 && in(drive, 0, COBBLE) == 0, "The cobblestone is still in two places");
            h.assertTrue(in(drive, 1, SAND) == 40000 && in(drive, 0, DIRT) + in(drive, 1, DIRT) == 5, "Something is missing");
            h.assertTrue(drive.getCellStatus(2) == CellState.EMPTY, "The light shows " + drive.getCellStatus(2));
            var status = drive.getInternalInventory().getStackInSlot(2).get(AE2Defrag.STATUS);
            h.assertTrue(status != null && status.text().getContents().toString().contains("tidy"), "It says " + status);
        });
    }

    /** Several drives are one, those of other mods as well. A drive without one is none of our business. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void allDrivesWithADefragCellAreOne(GameTestHelper h) {
        var level = h.getLevel();
        var middle = DiskFactsTests.power(h);
        var one = DiskFactsTests.drive(level, middle.west(), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 3000), cell(1));
        var alone = DiskFactsTests.drive(level, middle.north(), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 700));
        var other = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("extendedae:ex_drive")).orElse(AEBlocks.DRIVE.block());
        level.setBlockAndUpdate(middle.east(), other.defaultBlockState());
        var two = (DriveBlockEntity) level.getBlockEntity(middle.east());
        two.getInternalInventory().setItemDirect(0, fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 100));
        two.getInternalInventory().setItemDirect(two.getCellCount() - 1, secondary());
        h.succeedWhen(() -> {
            h.assertTrue(in(two, 0, COBBLE) == 3100 && in(one, 0, COBBLE) == 0, "Still " + in(one, 0, COBBLE) + " in the first drive");
            h.assertTrue(in(alone, 0, COBBLE) == 700, "It took from a drive without a defrag cell");
            h.assertTrue(one.getCellStatus(1) == CellState.EMPTY && two.getCellStatus(two.getCellCount() - 1) == CellState.EMPTY, "Not both lights are green");
        });
    }

    /** The fastest one does the work for all drives, whichever it is in. The others do not make it any faster. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void onlyTheFastestCounts(GameTestHelper h) {
        var level = h.getLevel();
        var middle = DiskFactsTests.power(h);
        var from = DiskFactsTests.drive(level, middle.west(), fill(AEItems.ITEM_CELL_16K.stack(), COBBLE, 100000), cell(0));
        var to = DiskFactsTests.drive(level, middle.east(), AEItems.ITEM_CELL_64K.stack(), cell(2));
        DiskFactsTests.drive(level, middle.north(), cell(2));
        long[] last = {0, 0};
        h.onEachTick(() -> {
            long now = in(to, 0, COBBLE), moved = now - last[0];
            h.assertTrue(moved <= 1024, "Moved " + moved + " in a tick");
            last[0] = Math.max(0, now);
            last[1] = Math.max(last[1], moved);
        });
        h.succeedWhen(() -> h.assertTrue(in(to, 0, COBBLE) == 100000 && in(from, 0, COBBLE) == 0 && last[1] == 1024, "At " + in(to, 0, COBBLE) + ", " + last[1] + " per tick"));
    }

    /** Secondary ones do nothing by themselves, and say so. They cost nothing either. With the main one gone all stays where it is. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void secondaryOnesNeedAMainOne(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        var one = DiskFactsTests.drive(level, pos.west(), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 20000), secondary(), secondary());
        var two = DiskFactsTests.drive(level, pos.east(), AEItems.ITEM_CELL_64K.stack(), secondary());
        var kept = new long[1];
        Runnable idle = () -> {
            for (var drive : List.of(one, two)) {
                h.assertTrue(drive.getCellStatus(1) == CellState.FULL, "The light shows " + drive.getCellStatus(1));
                var status = drive.getInternalInventory().getStackInSlot(1).get(AE2Defrag.STATUS);
                h.assertTrue(status != null && status.text().equals(Component.translatable("gui.ae2defrag.no_main")), "It says " + status);
            }
            h.assertTrue(one.getCellStatus(2) == CellState.ABSENT, "The one too many shows " + one.getCellStatus(2));
        };
        h.startSequence()
                .thenWaitUntil(idle)
                .thenIdle(40)
                .thenExecute(() -> {
                    idle.run();
                    h.assertTrue(in(one, 0, COBBLE) == 20000, "It works without a main one");
                    two.getInternalInventory().setItemDirect(2, cell(0));
                })
                .thenWaitUntil(() -> h.assertTrue(in(two, 0, COBBLE) > 0, "It does not begin"))
                .thenExecute(() -> {
                    two.getInternalInventory().setItemDirect(2, ItemStack.EMPTY);
                    kept[0] = in(two, 0, COBBLE);
                })
                .thenWaitUntil(idle)
                .thenIdle(40)
                .thenExecute(() -> {
                    h.assertTrue(kept[0] < 20000 && in(two, 0, COBBLE) == kept[0] && in(one, 0, COBBLE) == 20000 - kept[0], "It went on: " + in(one, 0, COBBLE) + " + " + in(two, 0, COBBLE) + ", was " + kept[0]);
                    two.getInternalInventory().setItemDirect(2, cell(3));
                })
                .thenWaitUntil(() -> h.assertTrue(in(two, 0, COBBLE) == 20000 && in(one, 0, COBBLE) == 0 && one.getCellStatus(1) == CellState.EMPTY, "Not done yet"))
                .thenSucceed();
    }

    /** Pays what an IO port does. Without power it waits, and goes on where it was. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void itPaysForEveryItemAndWaitsForPower(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos, AEBlocks.ENERGY_CELL.block().defaultBlockState());
        var battery = (EnergyCellBlockEntity) level.getBlockEntity(pos);
        battery.injectAEPower(5000, Actionable.MODULATE);
        var drive = DiskFactsTests.drive(level, pos.west(), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 20000), AEItems.ITEM_CELL_64K.stack(), cell(0));
        long[] at = new long[2];
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(battery.getAECurrentPower() < 1 && in(drive, 1, COBBLE) > 0, "It has not used up the power yet"))
                .thenExecute(() -> {
                    at[0] = in(drive, 1, COBBLE);
                    h.assertTrue(at[0] <= 5000 && at[0] > 3000, "Moved " + at[0] + " for 5000 AE");
                    h.assertTrue(in(drive, 0, COBBLE) + at[0] == 20000, "Something is missing");
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    h.assertTrue(in(drive, 1, COBBLE) == at[0], "It works without power");
                    battery.injectAEPower(50000, Actionable.MODULATE);
                    at[1] = level.getGameTime();
                })
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, COBBLE) == 20000, "Not done yet"))
                .thenExecute(() -> {
                    long ticks = level.getGameTime() - at[1], left = 20000 - at[0];
                    double used = 50000 - battery.getAECurrentPower();
                    h.assertTrue(used >= left - 1 && used < left + (ticks + 5) * 40, "Used " + used + " AE for " + left + " items in " + ticks + " ticks");
                    h.assertTrue(ticks >= left / 256 - 1, "Moved " + left + " in " + ticks + " ticks");
                })
                .thenSucceed();
    }

    /** Two full disks: something has to give, and nothing may get lost. */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void fullDisksSwapPlaces(GameTestHelper h) {
        var middle = DiskFactsTests.power(h);
        var big = fill(AEItems.ITEM_CELL_16K.stack(), DIRT, 300, SAND, 500);
        var small = fill(AEItems.ITEM_CELL_1K.stack(), COBBLE, 1500);
        for (var disk : List.of(big, small)) {
            var cell = StorageCells.getCellInventory(disk, null);
            cell.insert(AEItemKey.of(disk == big ? Items.STONE : Items.GRAVEL), Long.MAX_VALUE / 2, Actionable.MODULATE, US);
        }
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), small, big, cell(3));
        var before = new HashMap<AEKey, Long>();
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(drive.getOriginalCellInventory(1) != null, "Not there yet"))
                .thenExecute(() -> before.putAll(all(List.of(drive))))
                .thenWaitUntil(() -> h.assertTrue(in(drive, 1, COBBLE) == 1500 && in(drive, 0, COBBLE) == 0, "The cobblestone is not on the big disk"))
                .thenIdle(40)
                .thenExecute(() -> {
                    h.assertTrue(all(List.of(drive)).equals(before), "Was " + before + ", now " + all(List.of(drive)));
                    h.assertTrue(in(drive, 1, COBBLE) == 1500, "It went back");
                })
                .thenSucceed();
    }

    /** Bulk cells and infinity cells take in what they are for, and nobody else wants it back. A disk that destroys is left alone. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void disksWithRulesOfTheirOwn(GameTestHelper h) {
        var middle = DiskFactsTests.power(h);
        var trash = AEItems.ITEM_CELL_1K.stack();
        ((ICellWorkbenchItem) trash.getItem()).getUpgrades(trash).addItems(AEItems.VOID_CARD.stack());
        fill(trash, COBBLE, 11, DIRT, 12, SAND, 13);
        var disks = new ArrayList<>(List.of(fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 1000, DIRT, 2000, SAND, 3000), trash, cell(0)));
        var bulk = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("megacells:bulk_item_cell")).map(ItemStack::new).orElse(ItemStack.EMPTY);
        var infinity = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("extendedae:infinity_cobblestone_cell")).map(ItemStack::new).orElse(ItemStack.EMPTY);
        if (!bulk.isEmpty()) {
            ((ICellWorkbenchItem) bulk.getItem()).getConfigInventory(bulk).setStack(0, new GenericStack(DIRT, 0));
            disks.add(fill(bulk, DIRT, 100));
        }
        if (!infinity.isEmpty()) disks.add(infinity);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), disks.toArray(ItemStack[]::new));
        h.startSequence()
                .thenWaitUntil(() -> {
                    h.assertTrue(in(drive, 0, SAND) == 3000, "Not there yet");
                    h.assertTrue(in(drive, 0, COBBLE) == (infinity.isEmpty() ? 1000 : 0), "The cobblestone is not in the infinity cell");
                    h.assertTrue(in(drive, 0, DIRT) == (bulk.isEmpty() ? 2000 : 0) && (bulk.isEmpty() || in(drive, 3, DIRT) == 2100), "The dirt is not in the bulk cell");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    h.assertTrue(in(drive, 1, COBBLE) == 11 && in(drive, 1, DIRT) == 12 && in(drive, 1, SAND) == 13, "It touched the disk with the overflow destruction card");
                    h.assertTrue(bulk.isEmpty() || in(drive, 3, DIRT) == 2100, "It took something out again");
                })
                .thenSucceed();
    }

    /** Whatever is thrown at it, while farms and crafting go on: nothing is lost, nothing is made up, and in the end every kind is on one disk. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void nothingIsEverLostOrMadeUp(GameTestHelper h) { throwEverythingAt(h, List.of(secondary(), cell(2), secondary()), false); }

    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void neitherByTheFastOne(GameTestHelper h) { throwEverythingAt(h, List.of(cell(1), secondary(), extended(5)), false); }

    /** With cannons to fill, and bulk cells to fill them from, one of which it sets up itself. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void norWithBulkCells(GameTestHelper h) { throwEverythingAt(h, List.of(cell(2), secondary(), secondary()), true); }

    private static void throwEverythingAt(GameTestHelper h, List<ItemStack> cells, boolean bulk) {
        var random = new Random(7);
        var level = h.getLevel();
        var middle = DiskFactsTests.power(h);
        var kinds = BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR && StorageCells.getCellInventory(new ItemStack(item), null) == null).limit(120).map(AEItemKey::of).toList();
        var drives = List.of(DiskFactsTests.drive(level, middle.west()), DiskFactsTests.drive(level, middle.east()), DiskFactsTests.drive(level, middle.north()));
        var expected = new HashMap<AEKey, Long>();
        for (var drive : drives) for (int slot = 0; slot < 5; slot++) {
            var disk = List.of(AEItems.ITEM_CELL_1K, AEItems.ITEM_CELL_4K, AEItems.ITEM_CELL_16K, AEItems.ITEM_CELL_64K, AEItems.FLUID_CELL_4K).get(slot == 4 ? 4 : random.nextInt(4)).stack();
            var item = (ICellWorkbenchItem) disk.getItem();
            if (slot == 1) for (int i = 0; i < 20; i++) item.getConfigInventory(disk).setStack(i, new GenericStack(kinds.get(random.nextInt(kinds.size())), 0));
            if (slot == 2) item.getUpgrades(disk).addItems(AEItems.EQUAL_DISTRIBUTION_CARD.stack());
            var inside = StorageCells.getCellInventory(disk, null);
            for (int i = 0; i < 40; i++) {
                AEKey kind = slot == 4 ? AEFluidKey.of(i % 2 == 0 ? Fluids.WATER : Fluids.LAVA) : kinds.get(random.nextInt(kinds.size()));
                long put = inside.insert(kind, slot == 4 ? 12345 : 1 + random.nextInt(i % 10 == 0 ? 9000 : 300), Actionable.MODULATE, US);
                if (put > 0) expected.merge(kind, put, Long::sum);
            }
            drive.getInternalInventory().setItemDirect(slot, disk);
        }
        for (int i = 0; i < drives.size(); i++) {
            var inside = drives.get(i).getInternalInventory();
            inside.setItemDirect(9, cells.get(i));
            if (!bulk) continue;
            inside.setItemDirect(7, PartitionTests.partitioned(AEItems.MATTER_CANNON.stack(), kinds.get(i)));
            var cell = PartitionTests.other("megacells:bulk_item_cell");
            if (!cell.isEmpty()) inside.setItemDirect(8, i == 2 ? cell : PartitionTests.partitioned(cell, kinds.get(i)));
        }
        int[] busy = {300};
        h.onEachTick(() -> {
            var grid = drives.get(0).getMainNode().getGrid();
            if (grid == null || !drives.stream().allMatch(DriveBlockEntity::isPowered) || busy[0] <= 0) return;
            busy[0]--;
            var network = grid.getStorageService().getInventory();
            var kind = kinds.get(random.nextInt(kinds.size()));
            long put = network.insert(kind, random.nextInt(200), Actionable.MODULATE, US);
            if (put > 0) expected.merge(kind, put, Long::sum);
            kind = kinds.get(random.nextInt(kinds.size()));
            long taken = network.extract(kind, random.nextInt(300), Actionable.MODULATE, US);
            if (taken > 0) expected.merge(kind, -taken, Long::sum);
            expected.values().removeIf(n -> n == 0);
            h.assertTrue(all(drives).equals(expected), "Something is lost or made up, " + busy[0] + " ticks to go");
        });
        h.succeedWhen(() -> {
            h.assertTrue(busy[0] <= 0, "Still busy");
            h.assertTrue(all(drives).equals(expected), "Something is lost or made up");
            var places = new HashMap<AEKey, Integer>();
            for (var drive : drives) for (int i = 0; i < 7; i++) if (i != 1 && drive.getOriginalCellInventory(i) != null) for (var entry : drive.getOriginalCellInventory(i).getAvailableStacks()) places.merge(entry.getKey(), 1, Integer::sum);
            places.values().removeIf(n -> n == 1);
            h.assertTrue(places.isEmpty(), "In pieces: " + places); // Partitioned ones may have some of it, too.
            for (var drive : drives) h.assertTrue(drive.getCellStatus(9) == CellState.EMPTY, "The light shows " + drive.getCellStatus(9));
        });
    }

    /** A drive makes all its disks anew when one is put in or taken out, from what they have written down. That has to be all there is, or it is lost, or there twice. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void aDiskMayBePutInWhileThingsMove(GameTestHelper h) {
        var level = h.getLevel();
        var middle = DiskFactsTests.power(h);
        var one = DiskFactsTests.drive(level, middle.west(), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 30000), cell(0));
        var two = DiskFactsTests.drive(level, middle.east(), AEItems.ITEM_CELL_64K.stack(), secondary());
        var random = new Random(9);
        var wrong = new ArrayList<Long>();
        h.onEachTick(() -> {
            if (one.getOriginalCellInventory(0) == null || two.getOriginalCellInventory(0) == null) return;
            var inside = (random.nextBoolean() ? one : two).getInternalInventory();
            if (random.nextInt(3) == 0) {
                if (inside.getStackInSlot(5).isEmpty()) inside.insertItem(5, AEItems.ITEM_CELL_1K.stack(), false);
                else inside.extractItem(5, 1, false);
            }
            long all = in(one, 0, COBBLE) + in(two, 0, COBBLE);
            if (all != 30000) wrong.add(all);
        });
        h.succeedWhen(() -> {
            h.assertTrue(wrong.isEmpty(), "There should be 30000: " + wrong);
            h.assertTrue(in(two, 0, COBBLE) == 30000, "It has not moved yet");
        });
    }

    /**
     * A crash must not find one of two chunks saved with what went from one to the other, and the other without. So while things
     * move, either chunk is saved again and again, and at the end of every tick what is in the save files has to add up.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void chunksThatTradedAreSavedTogether(GameTestHelper h) {
        var level = h.getLevel();
        var random = new Random(3);
        var start = h.absolutePos(new BlockPos(2, 2, 2)).above(20);
        int length = 16 - (start.getX() & 15), all = 30000;
        for (int dx : new int[] {0, length}) level.setChunkForced((start.getX() + dx) >> 4, start.getZ() >> 4, true);
        level.setBlockAndUpdate(start.above(), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        var one = DiskFactsTests.drive(level, start, fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, all), cell(0));
        for (int i = 1; i < length; i++) PartHelper.setPart(level, start.east(i), null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        if (length == 1) PartHelper.setPart(level, start.above().east(), null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        var two = DiskFactsTests.drive(level, start.east(length), AEItems.ITEM_CELL_64K.stack(), secondary());
        var save = ObfuscationReflectionHelper.findMethod(ChunkMap.class, "save", ChunkAccess.class);
        var saved = new HashMap<DriveBlockEntity, Long>();
        var wrong = new ArrayList<String>();
        int[] checked = new int[1];
        Consumer<ChunkDataEvent.Save> write = event -> {
            if (event.getLevel() == level) for (var drive : List.of(one, two)) if (event.getChunk().getPos().equals(new ChunkPos(drive.getBlockPos()))) {
                long now = in(drive, 0, COBBLE);
                if (now >= 0 || saved.containsKey(drive)) saved.put(drive, now); // At first the drives are not ready, and cannot tell.
            }
        };
        Consumer<ServerTickEvent.Post> check = event -> {
            if (saved.size() < 2) return;
            checked[0]++;
            if (saved.get(one) + saved.get(two) != all) wrong.add(saved.get(one) + " + " + saved.get(two));
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ChunkDataEvent.Save.class, write);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ServerTickEvent.Post.class, check);
        h.onEachTick(() -> {
            if (in(one, 0, COBBLE) == all || random.nextInt(3) == 0) return;
            try {
                save.invoke(level.getChunkSource().chunkMap, level.getChunkAt((random.nextBoolean() ? one : two).getBlockPos()));
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(two, 0, COBBLE) == all, "It has not moved yet: " + in(one, 0, COBBLE) + ", " + in(two, 0, COBBLE)))
                .thenIdle(5)
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.unregister(write);
                    NeoForge.EVENT_BUS.unregister(check);
                    for (int dx : new int[] {0, length}) level.setChunkForced((start.getX() + dx) >> 4, start.getZ() >> 4, false);
                    h.assertTrue(checked[0] > 30 && wrong.isEmpty(), wrong.size() + " of " + checked[0] + " times the save files did not add up: " + wrong);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty")
    public static void itCanBeCrafted(GameTestHelper h) {
        var input = CraftingInput.of(2, 2, List.of(AEBlocks.IO_PORT.stack(), AEItems.ITEM_CELL_HOUSING.stack(), AEItems.ENGINEERING_PROCESSOR.stack(), AEItems.CELL_COMPONENT_1K.stack()));
        var recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel());
        h.assertTrue(recipe.isPresent() && recipe.get().value().assemble(input, h.getLevel().registryAccess()).is(AE2Defrag.CELL), "Makes " + recipe);
        h.assertTrue(AE2Defrag.CELL.get().getUpgrades(cell(3)).getInstalledUpgrades(AEItems.SPEED_CARD) == 3, "It does not take three acceleration cards");
        input = CraftingInput.of(2, 1, List.of(AEItems.ITEM_CELL_HOUSING.stack(), AEItems.ENGINEERING_PROCESSOR.stack()));
        recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel());
        h.assertTrue(recipe.isPresent() && recipe.get().value().assemble(input, h.getLevel().registryAccess()).is(AE2Defrag.SECONDARY_CELL), "Makes " + recipe);
        h.assertTrue(!(AE2Defrag.SECONDARY_CELL.get() instanceof ICellWorkbenchItem) && speed(secondary()) == 0, "The secondary one is for more than its drive");
        h.succeed();
    }

    /** It was called a card at first, and there is one in a real world. It has to come back with all that is in it. */
    @GameTest(template = "empty")
    public static void oneWithTheFirstNameIsStillThere(GameTestHelper h) {
        var old = cell(3);
        old.set(AE2Defrag.STATUS, new DefragCell.Status(Component.literal("busy"), 0xFFAA00, 1));
        var tag = (CompoundTag) old.save(h.getLevel().registryAccess());
        tag.putString("id", "ae2defrag:defrag_card");
        tag.getCompound("components").getCompound("ae2defrag:status").remove("color");
        var now = ItemStack.parseOptional(h.getLevel().registryAccess(), tag);
        h.assertTrue(now.is(AE2Defrag.CELL), "It became " + now + " out of " + tag);
        h.assertTrue(AE2Defrag.CELL.get().getUpgrades(now).getInstalledUpgrades(AEItems.SPEED_CARD) == 3, "The acceleration cards are gone");
        h.succeed();
    }

    /** Each as fast as its IO port, with what goes into that. */
    @GameTest(template = "empty")
    public static void asFastAsTheIoPorts(GameTestHelper h) {
        long fast = ModList.get().isLoaded("expandedae") ? 4194304 : 2048;
        h.assertTrue(speed(cell(0)) == 256 && speed(cell(3)) == 2048, "It does " + speed(cell(0)) + " and " + speed(cell(3)));
        h.assertTrue(speed(extended(0)) == fast && speed(extended(5)) == 32 * fast, "The fast one does " + speed(extended(0)) + " and " + speed(extended(5)));
        h.assertTrue(ModList.get().isLoaded("expandedae") == (DefragCell.greaterCard != null), "The greater card is " + DefragCell.greaterCard);
        if (DefragCell.greaterCard != null) {
            h.assertTrue(speed(with(AE2Defrag.CELL.get(), DefragCell.greaterCard, 3)) == 256 << 9, "Greater cards count for something else");
            h.assertTrue(speed(with(AE2Defrag.EXTENDED_CELL.get(), DefragCell.greaterCard, 5)) == fast << 15, "Greater cards count for something else in the fast one");
        }
        h.succeed();
    }

    /** Made from the ordinary one and the fastest port there is. The cards in it are not used up. */
    @GameTest(template = "empty")
    public static void theFastOneIsMadeFromTheOther(GameTestHelper h) {
        boolean expanded = ModList.get().isLoaded("expandedae"), extended = ModList.get().isLoaded("extendedae");
        for (var port : List.of("expandedae:exp_io_port", "extendedae:ex_io_port")) {
            var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(port));
            if (item.isEmpty()) continue;
            var input = CraftingInput.of(2, 1, List.of(cell(2), new ItemStack(item.get())));
            var recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel());
            boolean should = expanded == port.startsWith("expandedae");
            h.assertTrue(recipe.isPresent() == should, port + " makes " + recipe);
            if (!should) continue;
            var made = recipe.get().value().assemble(input, h.getLevel().registryAccess());
            h.assertTrue(made.is(AE2Defrag.EXTENDED_CELL) && AE2Defrag.EXTENDED_CELL.get().getUpgrades(made).getInstalledUpgrades(AEItems.SPEED_CARD) == 2, "Made " + made + " " + made.getComponents());
        }
        long recipes = h.getLevel().getRecipeManager().getRecipes().stream().filter(r -> r.value().getResultItem(h.getLevel().registryAccess()).is(AE2Defrag.EXTENDED_CELL)).count();
        h.assertTrue(recipes == (expanded || extended ? 1 : 0), recipes + " recipes");
        h.succeed();
    }

    /** The fastest in a drive does the work. Any other says that it is one too many, and shows no light. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void oneIsEnoughForADrive(GameTestHelper h) {
        var middle = DiskFactsTests.power(h);
        var drive = DiskFactsTests.drive(h.getLevel(), middle.west(), cell(1), fill(AEItems.ITEM_CELL_4K.stack(), COBBLE, 3000), AEItems.ITEM_CELL_64K.stack(), cell(3), cell(3));
        h.succeedWhen(() -> {
            h.assertTrue(in(drive, 2, COBBLE) == 3000, "Not done yet");
            for (int slot : new int[] {0, 3, 4}) {
                var status = drive.getInternalInventory().getStackInSlot(slot).get(AE2Defrag.STATUS);
                h.assertTrue(status != null && drive.getCellStatus(slot) == (slot == 3 ? CellState.EMPTY : CellState.ABSENT), "Slot " + slot + " shows " + drive.getCellStatus(slot));
                h.assertTrue(status.text().equals(Component.translatable(slot == 3 ? "gui.ae2defrag.tidy" : "gui.ae2defrag.one_is_enough")), "Slot " + slot + " says " + status.text());
            }
        });
    }

    /** However fast it is, it only takes what the network can spare. If it took everything, the whole network would go dark. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void theNetworkStaysOnline(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos, AEBlocks.ENERGY_CELL.block().defaultBlockState());
        var battery = (EnergyCellBlockEntity) level.getBlockEntity(pos);
        battery.injectAEPower(20000, Actionable.MODULATE);
        var drive = DiskFactsTests.drive(level, pos.west(), fill(AEItems.ITEM_CELL_64K.stack(), COBBLE, 400000), AEItems.ITEM_CELL_256K.stack(), extended(5));
        boolean[] started = new boolean[1];
        int[] ticks = new int[1], given = {20000};
        h.onEachTick(() -> {
            if (in(drive, 1, COBBLE) >= 400000) return;
            battery.injectAEPower(2000, Actionable.MODULATE);
            given[0] += 2000;
            h.assertTrue(in(drive, 1, COBBLE) + battery.getAECurrentPower() <= given[0], "Moved " + in(drive, 1, COBBLE) + " for " + given[0] + " AE");
            started[0] |= in(drive, 1, COBBLE) > 0;
            if (!started[0]) return;
            ticks[0]++;
            h.assertTrue(drive.isPowered() && battery.getAECurrentPower() > 100, "The network went dark with " + battery.getAECurrentPower() + " AE left");
            if (ticks[0] > 20) h.assertTrue(drive.getCellStatus(2) == CellState.TYPES_FULL, "It is moving, but shows " + drive.getCellStatus(2));
        });
        h.succeedWhen(() -> {
            h.assertTrue(in(drive, 1, COBBLE) == 400000 && in(drive, 0, COBBLE) == 0, "Not done yet: " + in(drive, 1, COBBLE));
            h.assertTrue(ticks[0] < 220, "2000 AE per tick, and it took " + ticks[0]); // 200 if there was nothing to begin with, and nothing else to pay for.
        });
    }
}
