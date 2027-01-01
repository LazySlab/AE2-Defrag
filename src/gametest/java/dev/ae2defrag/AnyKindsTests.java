package dev.ae2defrag;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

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
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.util.ObfuscationReflectionHelper;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** With the DISKs of AE2 Things, which hold any number of kinds and are saved in files of their own. Without that mod there is nothing to try. One at a time, because there is one limit to what they write for all of them. */
@GameTestHolder(AE2Defrag.ID)
@PrefixGameTestTemplate(false)
public final class AnyKindsTests {
    private static final IActionSource US = IActionSource.empty();
    private static final AEItemKey COBBLE = AEItemKey.of(Items.COBBLESTONE);

    private static boolean absent(GameTestHelper h) {
        SaveTogether.writtenUntil = 0;
        boolean absent = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("ae2things:disk_drive_64k")).isEmpty();
        if (absent) h.succeed();
        return absent;
    }

    private static ItemStack disk(String size) { return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("ae2things:disk_drive_" + size)).orElseThrow()); }

    private static List<AEItemKey> kinds(int count) {
        return BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR && StorageCells.getCellInventory(new ItemStack(item), null) == null).limit(count).map(AEItemKey::of).toList();
    }

    private static long in(DriveBlockEntity drive, int slot, AEKey kind) {
        var cell = drive.getOriginalCellInventory(slot);
        return cell == null ? -1 : cell.getAvailableStacks().get(kind);
    }

    /** A full DISK that is offered something it has not got keeps a note that there is none of it. */
    private static Map<AEKey, Long> all(List<DriveBlockEntity> drives) {
        var all = CellTests.all(drives);
        all.values().removeIf(n -> n == 0);
        return all;
    }

    private static String difference(Map<AEKey, Long> is, Map<AEKey, Long> should) {
        var all = new HashSet<>(is.keySet());
        all.addAll(should.keySet());
        return all.stream().filter(kind -> !is.getOrDefault(kind, 0L).equals(should.getOrDefault(kind, 0L))).map(kind -> kind + " " + is.get(kind) + " instead of " + should.get(kind)).toList().toString();
    }

    /** The ordinary disk gets the biggest piles, as many as it has kinds for. The DISKs keep the rest, wherever it is. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "any_kinds_1")
    public static void theyGetWhatTheOthersHaveNoKindsFor(GameTestHelper h) {
        if (absent(h)) return;
        var kinds = kinds(100);
        ItemStack one = disk("64k"), two = disk("16k");
        for (var disk : List.of(one, two)) for (int i = 0; i < 100; i++) StorageCells.getCellInventory(disk, null).insert(kinds.get(i), 1 + i, Actionable.MODULATE, US);
        var drive = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west(), one, two, AEItems.ITEM_CELL_64K.stack(), CellTests.cell(0));
        h.succeedWhen(() -> {
            for (int i = 0; i < 100; i++) {
                long both = in(drive, 0, kinds.get(i)) + in(drive, 1, kinds.get(i)), other = in(drive, 2, kinds.get(i));
                h.assertTrue(both + other == 2 + 2 * i, "Something is missing");
                h.assertTrue(i < 37 ? other == 0 : both == 0, kinds.get(i) + ": " + both + " on the DISKs and " + other + " on the other");
            }
            h.assertTrue(drive.getCellStatus(3) == CellState.EMPTY, "The light shows " + drive.getCellStatus(3));
        });
    }

    /** Those of MEGA Things for items are the same, only bigger. The ones for fluids count in a way of their own, so we leave them alone. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "any_kinds_7")
    public static void soDoTheBiggerOnes(GameTestHelper h) {
        var big = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("ae2_mega_things:item_disk_drive_1m"));
        if (absent(h)) return;
        if (big.isEmpty()) {
            h.succeed();
            return;
        }
        var kinds = kinds(100);
        var water = AEFluidKey.of(Fluids.WATER);
        ItemStack one = new ItemStack(big.get()), fluid = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2_mega_things:fluid_disk_drive_1m"))), other = AEItems.FLUID_CELL_16K.stack();
        for (int i = 0; i < 100; i++) StorageCells.getCellInventory(one, null).insert(kinds.get(i), 1000 + i, Actionable.MODULATE, US);
        h.assertTrue(StorageCells.getCellInventory(fluid, null).insert(water, 5000, Actionable.MODULATE, US) == 5000, "It takes no water");
        StorageCells.getCellInventory(other, null).insert(water, 7000, Actionable.MODULATE, US);
        var drive = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west(), one, AEItems.ITEM_CELL_64K.stack(), fluid, other, CellTests.cell(3));
        h.succeedWhen(() -> {
            for (int i = 0; i < 100; i++) h.assertTrue(in(drive, i < 37 ? 0 : 1, kinds.get(i)) == 1000 + i, kinds.get(i) + " is not where it should be");
            h.assertTrue(in(drive, 2, water) == 5000 && in(drive, 3, water) == 7000, "It moved the water");
            h.assertTrue(drive.getCellStatus(4) == CellState.EMPTY, "The light shows " + drive.getCellStatus(4));
        });
    }

    /** Two with the same number have the same things on them, not twice as many. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "any_kinds_2")
    public static void twoWithTheSameContentsAreLeftAlone(GameTestHelper h) {
        if (absent(h)) return;
        var one = disk("4k");
        StorageCells.getCellInventory(one, null).insert(COBBLE, 1000, Actionable.MODULATE, US);
        var drive = DiskFactsTests.drive(h.getLevel(), DiskFactsTests.power(h).west(), one, one.copy(), AEItems.ITEM_CELL_64K.stack(), CellTests.cell(3));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(drive.getCellStatus(3) == CellState.EMPTY, "It is not at work yet"))
                .thenIdle(60)
                .thenExecute(() -> h.assertTrue(in(drive, 0, COBBLE) == 1000 && in(drive, 1, COBBLE) == 1000 && in(drive, 2, COBBLE) == 0, "It took some"))
                .thenSucceed();
    }

    /** Whatever is thrown at it, nothing is lost and nothing is made up. */
    @GameTest(template = "empty", timeoutTicks = 3000, batch = "any_kinds_3")
    public static void nothingIsEverLostOrMadeUp(GameTestHelper h) {
        if (absent(h)) return;
        var random = new Random(11);
        var level = h.getLevel();
        var middle = DiskFactsTests.power(h);
        var kinds = kinds(300);
        var drives = List.of(DiskFactsTests.drive(level, middle.west()), DiskFactsTests.drive(level, middle.east()));
        var expected = new HashMap<AEKey, Long>();
        for (var drive : drives) for (int slot = 0; slot < 6; slot++) {
            var disk = switch (slot) {
                case 0 -> disk("4k");
                case 1 -> disk("16k");
                case 2 -> disk("1k");
                case 3 -> AEItems.ITEM_CELL_1K.stack();
                case 4 -> AEItems.ITEM_CELL_4K.stack();
                default -> AEItems.ITEM_CELL_16K.stack();
            };
            if (slot == 1) for (int i = 0; i < 20; i++) ((ICellWorkbenchItem) disk.getItem()).getConfigInventory(disk).setStack(i, new GenericStack(kinds.get(random.nextInt(kinds.size())), 0));
            var inside = StorageCells.getCellInventory(disk, null);
            for (int i = 0; i < (slot < 3 ? 200 : 40); i++) {
                var kind = kinds.get(random.nextInt(kinds.size()));
                long put = inside.insert(kind, 1 + random.nextInt(i % 10 == 0 ? 1500 : 40), Actionable.MODULATE, US);
                if (put > 0) expected.merge(kind, put, Long::sum);
            }
            drive.getInternalInventory().setItemDirect(slot, disk);
        }
        drives.get(0).getInternalInventory().setItemDirect(9, CellTests.cell(2));
        drives.get(1).getInternalInventory().setItemDirect(9, CellTests.secondary());
        int[] busy = {400};
        h.onEachTick(() -> {
            var grid = drives.get(0).getMainNode().getGrid();
            if (grid == null || !drives.stream().allMatch(DriveBlockEntity::isPowered) || busy[0] <= 0) return;
            SaveTogether.writtenUntil = 0;
            var network = grid.getStorageService().getInventory();
            var kind = kinds.get(random.nextInt(kinds.size()));
            long put = network.insert(kind, random.nextInt(200), Actionable.MODULATE, US);
            if (put > 0) expected.merge(kind, put, Long::sum);
            kind = kinds.get(random.nextInt(kinds.size()));
            long taken = network.extract(kind, random.nextInt(300), Actionable.MODULATE, US);
            if (taken > 0) expected.merge(kind, -taken, Long::sum);
            expected.values().removeIf(n -> n == 0);
            h.assertTrue(all(drives).equals(expected), "Something is lost or made up, " + busy[0] + " ticks to go: " + difference(all(drives), expected));
            // What came in late may wait on the wrong disks for a while. Started afresh it does not.
            if (--busy[0] > 1) return;
            var inside = drives.get(0).getInternalInventory();
            for (int i = 0; i < 6; i++) inside.getStackInSlot(i); // As with a player in front of it. Otherwise AE2 forgets what the network has brought.
            inside.setItemDirect(9, busy[0] == 1 ? ItemStack.EMPTY : CellTests.cell(3));
        });
        h.succeedWhen(() -> {
            h.assertTrue(busy[0] <= 0, "Still busy");
            h.assertTrue(all(drives).equals(expected), "Something is lost or made up: " + difference(all(drives), expected));
            var places = new HashMap<AEKey, Integer>();
            for (var drive : drives) for (int i = 0; i < 6; i++) for (var entry : drive.getOriginalCellInventory(i).getAvailableStacks()) if (entry.getLongValue() > 0) {
                // The four DISKs that take everything are as good as one.
                places.merge(entry.getKey(), i == 0 || i == 2 ? 1000 : 1, (a, b) -> a >= 1000 && b == 1000 ? a : a + b);
            }
            places.values().removeIf(n -> n == 1 || n == 1000);
            h.assertTrue(places.isEmpty(), "In pieces: " + places + ", it says " + drives.get(0).getInternalInventory().getStackInSlot(9).get(AE2Defrag.STATUS));
            for (var drive : drives) h.assertTrue(drive.getCellStatus(9) == CellState.EMPTY, "The light shows " + drive.getCellStatus(9));
        });
    }

    /** Where the DISK has its contents, by its number: all in one file, or one for each, depending on whose AE2 Things it is. */
    private static long onHardDrive(ServerLevel level, UUID disk) {
        IOUtilities.waitUntilIOWorkerComplete();
        var data = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data");
        try {
            var all = data.resolve("disk_manager.dat");
            if (Files.exists(all)) for (var each : read(all).getCompound("data").getList("disklist", Tag.TAG_COMPOUND)) {
                var entry = (CompoundTag) each;
                if (entry.getUUID("disk_id").equals(disk)) return amount(entry.getCompound("diskdata"));
            }
            var own = data.resolve("ae2things/disks/" + disk + ".dat");
            if (!Files.exists(own)) return 0;
            long sum = 0;
            for (var each : read(own).getCompound("data").getList("data", Tag.TAG_COMPOUND)) sum += ((CompoundTag) each).getLong("amount");
            return sum;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static CompoundTag read(Path file) throws IOException { return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()); }

    private static long amount(CompoundTag contents) {
        long sum = 0;
        for (long amount : contents.getLongArray("amts")) sum += amount;
        return sum;
    }

    private static UUID number(DriveBlockEntity drive, int slot) {
        try {
            var cell = drive.getOriginalCellInventory(slot);
            return cell == null ? null : (UUID) cell.getClass().getMethod("getDiskUUID").invoke(cell);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * A crash, a pause or the end of the game must not find the DISK saved with what went to the other disk, and that one without.
     * So either chunk is saved again and again, now and then the whole world, and at the end of every tick what is in the files has to add up.
     */
    private static void savedTogether(GameTestHelper h, boolean outOfTheDisk) {
        if (absent(h)) return;
        var level = h.getLevel();
        var random = new Random(5);
        int all = 60000;
        var start = h.absolutePos(new BlockPos(2, 2, 2)).above(outOfTheDisk ? 24 : 28);
        int length = 16 - (start.getX() & 15);
        for (int dx : new int[] {0, length}) level.setChunkForced((start.getX() + dx) >> 4, start.getZ() >> 4, true);
        level.setBlockAndUpdate(start.above(), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        // Set to nothing but dirt the ordinary one does not take the cobblestone. So it has to go to the DISK.
        var ordinary = AEItems.ITEM_CELL_64K.stack();
        var disk = disk("64k");
        StorageCells.getCellInventory(outOfTheDisk ? disk : ordinary, null).insert(COBBLE, all, Actionable.MODULATE, US);
        if (!outOfTheDisk) AEItems.ITEM_CELL_64K.asItem().getConfigInventory(ordinary).setStack(0, new GenericStack(AEItemKey.of(Items.DIRT), 0));
        var one = DiskFactsTests.drive(level, start, disk, CellTests.cell(0));
        for (int i = 1; i < length; i++) PartHelper.setPart(level, start.east(i), null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        if (length == 1) PartHelper.setPart(level, start.above().east(), null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        var two = DiskFactsTests.drive(level, start.east(length), ordinary, CellTests.secondary());
        var save = ObfuscationReflectionHelper.findMethod(ChunkMap.class, "save", ChunkAccess.class);
        // What the two chunks have in the save: the DISK's number, and the amount on the other.
        var number = new UUID[1];
        var amount = new long[] {-1};
        var wrong = new ArrayList<String>();
        var checked = new int[1];
        var seen = new HashSet<Long>();
        Consumer<ChunkDataEvent.Save> write = event -> {
            if (event.getLevel() != level) return;
            if (event.getChunk().getPos().equals(new ChunkPos(one.getBlockPos()))) number[0] = number(one, 0);
            if (event.getChunk().getPos().equals(new ChunkPos(two.getBlockPos())) && two.getOriginalCellInventory(0) != null) amount[0] = in(two, 0, COBBLE);
        };
        Runnable addUp = () -> {
            if (amount[0] < 0 || outOfTheDisk && number[0] == null) return;
            checked[0]++;
            long there = number[0] == null ? 0 : onHardDrive(level, number[0]);
            seen.add(there);
            if (there + amount[0] != all) wrong.add(there + " + " + amount[0]);
        };
        Consumer<ServerTickEvent.Post> check = event -> addUp.run();
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ChunkDataEvent.Save.class, write);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ServerTickEvent.Post.class, check);
        h.onEachTick(() -> {
            SaveTogether.writtenUntil = 0;
            int what = random.nextInt(8);
            if (what > 4 || in(two, 0, COBBLE) == (outOfTheDisk ? all : 0)) return;
            if (what == 0) {
                level.save(null, random.nextBoolean(), false);
                addUp.run(); // The game may be paused right now, and never go on.
                return;
            }
            try {
                save.invoke(level.getChunkSource().chunkMap, level.getChunkAt((what % 2 == 0 ? one : two).getBlockPos()));
            } catch (IllegalAccessException | InvocationTargetException ex) {
                throw new IllegalStateException(ex);
            }
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(in(two, 0, COBBLE) == (outOfTheDisk ? all : 0), "It has not moved yet: " + in(one, 0, COBBLE) + ", " + in(two, 0, COBBLE)))
                .thenIdle(5)
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.unregister(write);
                    NeoForge.EVENT_BUS.unregister(check);
                    for (int dx : new int[] {0, length}) level.setChunkForced((start.getX() + dx) >> 4, start.getZ() >> 4, false);
                    h.assertTrue(checked[0] > 100 && seen.size() > 50, "Only looked at " + seen.size() + " different saves, " + checked[0] + " times");
                    h.assertTrue(wrong.isEmpty(), wrong.size() + " of " + checked[0] + " times the save files did not add up: " + wrong);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 1200, batch = "any_kinds_4")
    public static void whatLeavesADiskIsSavedWithIt(GameTestHelper h) { savedTogether(h, true); }

    @GameTest(template = "empty", timeoutTicks = 1200, batch = "any_kinds_5")
    public static void soIsWhatComesOntoOne(GameTestHelper h) { savedTogether(h, false); }

    /** With a farm that never stops there is always something to do. But not all the time, or the hard drive would never come to rest. */
    @GameTest(template = "empty", timeoutTicks = 2400, batch = "any_kinds_6")
    public static void itGoesEasyOnTheHardDrive(GameTestHelper h) {
        if (absent(h)) return;
        var level = h.getLevel();
        var kinds = kinds(80);
        var disk = disk("64k");
        for (var kind : kinds) StorageCells.getCellInventory(disk, null).insert(kind, 700, Actionable.MODULATE, US);
        var drive = DiskFactsTests.drive(level, DiskFactsTests.power(h).west(), AEItems.ITEM_CELL_1K.stack(), disk, CellTests.cell(3));
        var save = ObfuscationReflectionHelper.findMethod(ChunkMap.class, "save", ChunkAccess.class);
        var last = new long[] {0, 0};
        var writes = new int[2];
        Consumer<ServerTickEvent.Post> count = event -> {
            if (SaveTogether.writtenUntil == last[0]) return;
            last[0] = SaveTogether.writtenUntil;
            writes[last[1] > 1300 ? 1 : 0]++;
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ServerTickEvent.Post.class, count);
        var light = new HashSet<CellState>();
        h.onEachTick(() -> {
            last[1]++;
            // A little more on the ordinary one all the time, that belongs onto the DISK. And its chunk is saved every tick.
            var cell = drive.getCellInventory(0);
            if (cell != null) for (int i = 0; i < 80; i++) if (in(drive, 0, kinds.get(i)) == 0 && cell.insert(kinds.get(i), 1, Actionable.MODULATE, US) > 0) break;
            light.add(drive.getCellStatus(2));
            try {
                save.invoke(level.getChunkSource().chunkMap, level.getChunkAt(drive.getBlockPos()));
            } catch (IllegalAccessException | InvocationTargetException ex) {
                throw new IllegalStateException(ex);
            }
        });
        h.runAfterDelay(2300, () -> {
            NeoForge.EVENT_BUS.unregister(count);
            h.assertTrue(writes[0] > 0 && writes[0] <= 25, writes[0] + " writes in the first minute");
            h.assertTrue(writes[1] <= 2, writes[1] + " writes in the second");
            h.succeed();
        });
    }
}
