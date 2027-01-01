package dev.ae2defrag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.config.IncludeExclude;
import appeng.api.config.PowerMultiplier;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.IBasicCellItem;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.storage.cells.StorageCell;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.blockentity.AEBaseInvBlockEntity;
import appeng.core.definitions.AEItems;
import appeng.helpers.IPriorityHost;
import appeng.me.cells.BasicCellInventory;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import com.mojang.logging.LogUtils;
import dev.ae2defrag.plan.Disk;
import dev.ae2defrag.plan.Move;
import dev.ae2defrag.plan.Plan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** One for every ME network. Keeps the disks in order that share a drive with a defrag cell of any kind, all of them together. The fastest cell does it. */
public final class DefragService implements IGridService, IGridServiceProvider {
    /** Ticks between two looks at disks that are in order, and for which a light stays on. */
    private static final int LOOK = 20;
    /**
     * Once all is in order, what belongs onto disks for any kinds may gather elsewhere for this many ticks. AE2 puts it wherever there is
     * space, so with a farm there is always some, and every bit we move there has a file written to the hard drive.
     */
    private static final int REST = 12_000;
    private static final int STEPS_PER_TICK = 64;
    /** And no more time than this, in nanoseconds: with hundreds of full disks a single step may take a while. What is not done yet can wait for the next tick. */
    private static final long TIME_PER_TICK = 5_000_000;
    /** With little power it saves up for this many, not for every single item. */
    private static final int STEP = 256;
    /** Disks that take any amount of one thing and hold no bytes. By name, because their mods need not be there. */
    private static final String BULK = "gripe._90.megacells.item.cell.BulkCellInventory", INFINITY = "com.github.glodblock.extendedae.common.inventory.InfinityCellInventory";
    /** More than any disk holds, and few enough to add up. */
    private static final long PLENTY = 1L << 50;
    /** For so many ticks no disk may have been put in or taken out before we set up a bulk cell. Whoever puts in several may not be done yet. */
    private static final int SETTLED = 100;
    /** The DISKs of AE2 Things take any number of kinds. Those of MEGA Things are made from them. */
    private static final String FOR_ANY_KINDS = "io.github.projectet.ae2things.storage.DISKCellInventory";
    private static final IActionSource US = IActionSource.empty();

    /** One is enough for a drive, whether it does the work or not. */
    private record Worker(IChestOrDrive drive, DefragCell.Inserted cell, boolean needed) {}

    /** The drive makes a new cell whenever anything about it changes. So as long as it is the same one, all we know of it holds. */
    private record Slot(IChestOrDrive drive, int index, StorageCell cell, int priority) {
        boolean isStill(Slot other) { return drive == other.drive && index == other.index && cell == other.cell && priority == other.priority; }
        /** The way in that lets the drive know, for its lights. */
        MEStorage way() { return drive.getCellInventory(index); }
        /** The disk as an item, or nothing if this is a drive like no other. */
        ItemStack stack() {
            var stack = drive instanceof AEBaseInvBlockEntity box && index < box.getInternalInventory().size() ? box.getInternalInventory().getStackInSlot(index) : ItemStack.EMPTY;
            return stack.is(drive.getCellItem(index)) ? stack : ItemStack.EMPTY;
        }
    }

    /** All disks for one type of thing. Items and fluids have nothing to do with each other. */
    private static final class Group {
        final int perOperation;
        final Map<Disk<AEKey>, Slot> disks = new LinkedHashMap<>();
        final Map<Disk<AEKey>, Set<AEKey>> refused = new IdentityHashMap<>();
        /** What the partitioned disks have on their lists, as far as these name it. */
        final Map<Disk<AEKey>, Set<AEKey>> listed = new IdentityHashMap<>();
        /** What the partitioned disks may get from a bulk cell. Of all else there we know nothing, and need not. */
        final Map<Disk<AEKey>, AEKey> given = new IdentityHashMap<>();
        @Nullable Plan<AEKey> plan;
        /** Nothing to do, or nothing that can be done, unless something changes. */
        boolean resting;
        /** Nothing has been done yet of what the plan says. If there is nothing, all is in order. */
        boolean untouched;
        long nextLook;
        /** What the next step costs, if there was not enough for it, and the most it may move. That stays the same until it is done. */
        double waitingFor;
        long most;
        @Nullable Move<AEKey> last;
        /** Once all has been in order it does without the disks for any kinds until then, see {@link #REST}. */
        boolean wasTidy;
        long sparingUntil;
        /** What has been moved to or from in this tick, and until when it takes a breath because that took long. */
        final Set<StorageCell> changed = Collections.newSetFromMap(new IdentityHashMap<>());
        long pausingUntil;

        Group(AEKeyType type) { perOperation = Math.max(1, type.getAmountPerOperation()); }

        boolean refresh() {
            boolean changed = false;
            for (var disk : disks.keySet()) changed |= refresh(disk);
            return changed;
        }

        /**
         * A disk writes down what is on it only when someone looks at it. But a drive makes new ones of all of them from what is written down as
         * soon as a disk is put in or taken out. What has moved between two drives since would be lost, or there twice.
         */
        void writeDown(long tick) {
            if (changed.isEmpty()) return;
            long start = System.nanoTime();
            changed.forEach(StorageCell::persist);
            changed.clear();
            pausingUntil = tick + (System.nanoTime() - start) / 1_000_000; // Only with thousands of kinds on a disk for any.
        }

        /** To look through thousands of kinds after every single step would take too long. */
        void moved(Disk<AEKey> disk, AEKey kind, long by) {
            if (disk.isForAnyKinds()) disk.set(kind, disk.amount(kind) + by);
            else refresh(disk);
        }

        boolean refresh(Disk<AEKey> disk) {
            boolean changed = false;
            if (disk.isBottomless()) {
                var kind = given.get(disk);
                if (kind == null) return false;
                // Not what it shows: with a compression card it turns blocks into nuggets for whoever asks.
                long here = Math.min(PLENTY, disks.get(disk).cell.extract(kind, Long.MAX_VALUE, Actionable.SIMULATE, US));
                changed = here != disk.amount(kind);
                disk.set(kind, here);
                return changed;
            }
            var now = disks.get(disk).cell.getAvailableStacks();
            for (var entry : now) {
                if (disk.amount(entry.getKey()) == entry.getLongValue()) continue;
                disk.set(entry.getKey(), entry.getLongValue());
                changed = true;
            }
            for (var kind : List.copyOf(disk.stored().keySet())) if (now.get(kind) <= 0) {
                disk.set(kind, 0);
                changed = true;
            }
            return changed;
        }
    }

    private final IEnergyService energy;
    private final IStorageService storage;
    private final List<IChestOrDrive> drives = new ArrayList<>();
    private List<Slot> slots = List.of();
    private final Map<AEKeyType, Group> groups = new LinkedHashMap<>();
    /** What it takes to look after these disks, per tick. */
    private double idlePower;
    /** Paid for already, but not moved yet. */
    private double saved;
    /** What the fastest defrag cell can move in a tick, and what is left of that in this one. Nothing if there are only secondary ones. */
    private long speed, budget;
    /** Whether it could do more in this tick if there was more power. */
    private boolean shortOfPower;
    private long tick, lastMove = -LOOK, lastShortage = -LOOK, lastChange;

    public DefragService(IGrid grid, IEnergyService energy, IStorageService storage) {
        this.energy = energy;
        this.storage = storage;
    }

    @Override
    public void addNode(IGridNode node, @Nullable CompoundTag savedData) {
        if (node.getOwner() instanceof IChestOrDrive drive) drives.add(drive);
    }

    @Override
    public void removeNode(IGridNode node) {
        if (node.getOwner() instanceof IChestOrDrive drive) drives.remove(drive);
    }

    @Override
    public void onServerEndTick() {
        tick++;
        if (slots.isEmpty() && tick % LOOK != 0) return;
        var workers = new ArrayList<Worker>();
        var now = new ArrayList<Slot>();
        speed = 0;
        for (var drive : drives) look(drive, workers, now);
        if (speed == 0) now.clear();
        if (now.size() != slots.size() || !IntStream.range(0, now.size()).allMatch(i -> now.get(i).isStill(slots.get(i)))) takeOver(now);
        if (workers.isEmpty()) return;
        if (speed > 0 && pay(idlePower) >= idlePower * 0.999) {
            // The fast ones could empty any battery within a tick, and then the whole network would go dark. So it keeps enough for a second.
            double reserve = Math.min(energy.getMaxStoredPower() / 2, LOOK * (energy.getIdlePowerUsage() + energy.getChannelPowerUsage() + idlePower));
            budget = (long) Math.max(0, Math.min(speed, energy.extractAEPower(speed + reserve, Actionable.SIMULATE, PowerMultiplier.CONFIG) - reserve));
            shortOfPower = budget < speed;
            for (var group : groups.values()) {
                work(group);
                group.writeDown(tick);
            }
            if (tick % LOOK == 0 && tick - lastChange >= SETTLED && AE2Defrag.CONFIG.partitionBulkCells()) setUpBulkCell();
        }
        if (tick % (LOOK / 2) == 0) show(workers);
    }

    private void look(IChestOrDrive drive, List<Worker> workers, List<Slot> disks) {
        if (!drive.isPowered()) return;
        var here = new ArrayList<DefragCell.Inserted>();
        for (int i = 0; i < drive.getCellCount(); i++) if (drive.getOriginalCellInventory(i) instanceof DefragCell.Inserted cell) here.add(cell);
        if (here.isEmpty()) return;
        var best = here.get(0);
        for (var cell : here) if (cell.speed() > best.speed()) best = cell;
        for (var cell : here) workers.add(new Worker(drive, cell, cell == best));
        speed = Math.max(speed, best.speed());
        int priority = drive instanceof IPriorityHost host ? host.getPriority() : 0;
        for (int i = 0; i < drive.getCellCount(); i++) {
            var cell = drive.getOriginalCellInventory(i);
            if (cell != null && !(cell instanceof DefragCell.Inserted)) disks.add(new Slot(drive, i, cell, priority));
        }
    }

    /** Starts afresh with these disks. */
    private void takeOver(List<Slot> now) {
        slots = now;
        lastChange = tick;
        groups.clear();
        idlePower = 0;
        var numbers = new IdentityHashMap<IChestOrDrive, Integer>();
        var bottomless = new ArrayList<Slot>();
        var contents = now.stream().filter(slot -> isForAnyKinds(slot.cell)).map(slot -> ask(slot.cell, "getDiskUUID")).toList();
        for (var slot : now) {
            int drive = numbers.computeIfAbsent(slot.drive, d -> numbers.size());
            if (isBottomless(slot.cell)) {
                bottomless.add(slot);
            } else if (slot.cell instanceof BasicCellInventory cell && slot.drive.getCellItem(slot.index) instanceof IBasicCellItem item) {
                if (cell.getUpgradesInventory().isInstalled(AEItems.VOID_CARD)) continue;
                var group = groups.computeIfAbsent(item.getKeyType(), Group::new);
                group.disks.put(disk(slot, size(cell, item.getKeyType()), cell.getConfigInventory(), cell.getUpgradesInventory(), cell.getFuzzyMode(), drive, group), slot);
            } else if (isForAnyKinds(slot.cell) && ask(slot.drive.getCellItem(slot.index), "getKeyType") == AEKeyType.items()
                    && ask(slot.cell, "getTotalBytes") instanceof Long bytes && ask(slot.cell, "getConfigInventory") instanceof ConfigInventory list
                    && ask(slot.cell, "getUpgradesInventory") instanceof IUpgradeInventory cards && ask(slot.cell, "getFuzzyMode") instanceof FuzzyMode fuzzy) {
                // What is on them is not in the item, that only has a number for it. Two with the same number, after a crash or a bad copy, are really one.
                var number = ask(slot.cell, "getDiskUUID");
                if (cards.isInstalled(AEItems.VOID_CARD) || number != null && Collections.frequency(contents, number) > 1) continue;
                var group = groups.computeIfAbsent(AEKeyType.items(), Group::new);
                group.disks.put(disk(slot, Disk.Size.ofAnyKinds(bytes), list, cards, fuzzy, drive, group), slot);
            } else continue;
            idlePower += slot.cell.getIdleDrain() * AE2Defrag.CONFIG.idlePowerFactor();
        }
        for (var group : groups.values()) {
            var partitioned = group.disks.keySet().stream().filter(disk -> disk.partitioned).sorted(Comparator.comparingLong(disk -> disk.size.capacity())).toList();
            var given = new HashSet<AEKey>();
            for (var slot : bottomless) {
                var disk = Disk.<AEKey>bottomless(numbers.get(slot.drive), isBulk(slot.cell), kind -> takes(slot.cell, kind));
                group.disks.put(disk, slot);
                if (!isBulk(slot.cell)) continue;
                var kinds = new LinkedHashSet<AEKey>();
                for (var other : partitioned) kinds.addAll(group.listed.get(other));
                kinds.addAll(partition(slot.stack())); // A list may take it without naming it.
                kinds.removeIf(kind -> !disk.takes(kind) || partitioned.stream().noneMatch(other -> other.takes(kind)));
                // With a compression card nuggets and ingots are the same pile. Only one of them comes out, the same everywhere, and the smallest disk
                // decides. Otherwise ingots could go in from a disk that gets them back as nuggets, and out again as ingots, forever.
                kinds.stream().filter(given::contains).findFirst().or(() -> kinds.stream().findFirst()).ifPresent(kind -> {
                    given.add(kind);
                    group.given.put(disk, kind);
                });
            }
        }
    }

    private static boolean isBulk(StorageCell cell) { return cell.getClass().getName().equals(BULK); }
    private static boolean isBottomless(StorageCell cell) { return isBulk(cell) || cell.getClass().getName().equals(INFINITY); }

    private static boolean takes(StorageCell cell, AEKey kind) { return cell.insert(kind, 1, Actionable.SIMULATE, US) == 1; }

    /**
     * The first bulk cell that is not set to anything, and so takes nothing, gets a partition for what there is most of. That is what its owner would
     * do at a Cell Workbench. One at a time: once it is there everything has to be planned anew.
     */
    private void setUpBulkCell() {
        var items = groups.get(AEKeyType.items());
        if (items == null || items.plan == null) return;
        var blank = slots.stream().filter(slot -> isBulk(slot.cell) && !slot.stack().isEmpty() && partition(slot.stack()).isEmpty() && slot.cell.getAvailableStacks().isEmpty()).findFirst().orElse(null);
        if (blank == null) return;
        // In drives without a defrag cell, too.
        var others = drives.stream().flatMap(drive -> cells(drive).stream()).filter(DefragService::isBottomless).toList();
        Predicate<AEKey> free = kind -> others.stream().noneMatch(cell -> takes(cell, kind) || cell.getAvailableStacks().get(kind) > 0)
                && takes(StorageCells.getCellInventory(partitioned(blank.stack(), kind), null), kind);
        if (items.plan.biggest(free).isEmpty()) return;
        // That plan may be from a while ago, and what there was most of may be gone by now.
        items.refresh();
        plan(items);
        items.plan.biggest(free).ifPresent(kind -> {
            var stack = partitioned(blank.stack(), kind);
            // The drive is about to make all of its cells anew, from what is written down.
            cells(blank.drive).forEach(StorageCell::persist);
            ((AEBaseInvBlockEntity) blank.drive).getInternalInventory().setItemDirect(blank.index, stack);
        });
    }

    private static List<StorageCell> cells(IChestOrDrive drive) {
        return IntStream.range(0, drive.getCellCount()).mapToObj(drive::getOriginalCellInventory).filter(Objects::nonNull).toList();
    }

    private static Set<AEKey> partition(ItemStack disk) { return disk.getItem() instanceof ICellWorkbenchItem item ? item.getConfigInventory(disk).keySet() : Set.of(); }

    private static ItemStack partitioned(ItemStack disk, AEKey kind) {
        var copy = disk.copy();
        ((ICellWorkbenchItem) copy.getItem()).getConfigInventory(copy).setStack(0, new GenericStack(kind, 0));
        return copy;
    }

    private static boolean isForAnyKinds(StorageCell cell) {
        for (Class<?> type = cell.getClass(); type != null; type = type.getSuperclass()) if (type.getName().equals(FOR_ANY_KINDS)) return true;
        return false;
    }

    /** Their mod need not be there, and there are several of that name. If one has no answer, we do not touch it. */
    private static @Nullable Object ask(Object whom, String what) {
        try {
            return whom.getClass().getMethod(what).invoke(whom);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LogUtils.getLogger().warn("Leaving {} alone, it has no {}", whom, what, ex);
            return null;
        }
    }

    private static Disk.Size size(BasicCellInventory cell, AEKeyType type) {
        long perKind = Long.MAX_VALUE, kinds = cell.getTotalItemTypes();
        var cards = cell.getUpgradesInventory();
        if (cards.isInstalled(AEItems.EQUAL_DISTRIBUTION_CARD)) {
            int listed = cell.getConfigInventory().keySet().size();
            if (listed > 0 && !cards.isInstalled(AEItems.INVERTER_CARD) && !cards.isInstalled(AEItems.FUZZY_CARD)) kinds = Math.min(listed, kinds);
            perKind = Math.max(0, Disk.ceilDiv((cell.getTotalBytes() - cell.getBytesPerType() * kinds) * type.getAmountPerByte(), kinds));
        }
        return new Disk.Size(cell.getTotalBytes(), cell.getBytesPerType(), (int) cell.getTotalItemTypes(), type.getAmountPerByte(), perKind);
    }

    private static Disk<AEKey> disk(Slot slot, Disk.Size size, ConfigInventory config, IUpgradeInventory cards, FuzzyMode fuzzy, int drive, Group group) {
        var builder = IPartitionList.builder();
        if (cards.isInstalled(AEItems.FUZZY_CARD)) builder.fuzzyMode(fuzzy);
        builder.addAll(config.keySet());
        var list = builder.build();
        var mode = cards.isInstalled(AEItems.INVERTER_CARD) ? IncludeExclude.BLACKLIST : IncludeExclude.WHITELIST;
        boolean partitioned = !list.isEmpty() && mode == IncludeExclude.WHITELIST;
        var refused = new HashSet<AEKey>();
        var disk = new Disk<AEKey>(size, drive, slot.priority, partitioned, kind -> list.matchesFilter(kind, mode) && !refused.contains(kind));
        group.refused.put(disk, refused);
        group.listed.put(disk, config.keySet());
        return disk;
    }

    private void work(Group group) {
        if (group.resting && tick < group.nextLook || tick < group.pausingUntil) return;
        boolean changed = group.refresh();
        boolean spare = tick < group.sparingUntil || !SaveTogether.mayTradeWithDisks();
        if (group.resting && !changed && group.plan != null && (spare || !group.plan.isWaiting())) {
            group.nextLook = tick + LOOK;
            return;
        }
        if (group.plan == null || group.resting) plan(group);
        long start = System.nanoTime();
        for (int step = 0; step < STEPS_PER_TICK && (step == 0 || System.nanoTime() - start < TIME_PER_TICK); step++) {
            if (!save(group.waitingFor)) return;
            if (group.waitingFor == 0) {
                if (budget <= 0 && step > 0) return;
                group.most = Math.max(budget, Math.min(speed, STEP)) * group.perOperation;
            }
            var moves = group.plan.next(group.most, spare);
            if (moves.isEmpty()) {
                group.waitingFor = 0;
                boolean waiting = group.plan.isWaiting();
                if (group.untouched && !waiting) group.wasTidy = true;
                if (group.wasTidy && !waiting) group.sparingUntil = tick + REST; // Even if more has come in the meantime.
                if (group.untouched || waiting) group.resting = true;
                else plan(group); // For the next tick.
                return;
            }
            group.waitingFor = moves.stream().mapToLong(move -> Disk.ceilDiv(move.amount(), group.perOperation)).sum();
            if (!save(group.waitingFor)) return;
            if (!carryOut(group, moves)) {
                if (!group.resting) plan(group);
                return;
            }
            group.untouched = false;
            saved -= group.waitingFor;
            group.waitingFor = 0;
            group.last = moves.get(moves.size() - 1);
            lastMove = tick;
        }
    }

    private void plan(Group group) {
        long start = System.nanoTime();
        group.plan = Plan.of(group.disks.keySet());
        group.resting = false;
        group.untouched = true;
        // For a very big network this takes a while, so not every second. One percent of the time at most.
        group.nextLook = tick + Math.max(LOOK, (System.nanoTime() - start) / 500_000);
    }

    private double pay(double amount) {
        double paid = amount <= 0 ? 0 : energy.extractAEPower(amount, Actionable.MODULATE, PowerMultiplier.CONFIG);
        if (paid < amount * 0.999) lastShortage = tick;
        return paid;
    }

    /** Pays as much of it as may be paid in this tick. Returns whether that is all of it. */
    private boolean save(double cost) {
        long part = (long) Math.min(budget, Math.ceil(cost - saved));
        if (part > 0) {
            budget -= part;
            saved += pay(part);
        }
        if (saved >= cost - 0.001) return true;
        if (shortOfPower) lastShortage = tick;
        return false;
    }

    /** All of it or nothing. */
    private boolean carryOut(Group group, List<Move<AEKey>> moves) {
        for (var move : moves) {
            if (group.disks.get(move.from()).cell.extract(move.kind(), atOnce(move), Actionable.SIMULATE, US) == atOnce(move)) continue;
            group.resting = true; // Never happens with the disks we know. Wait for something to change.
            group.nextLook = tick + LOOK;
            return false;
        }
        for (var move : moves) {
            if (isWelcome(group.disks.get(move.to()), move, moves.size() == 1)) continue;
            if (group.refused.containsKey(move.to())) group.refused.get(move.to()).add(move.kind());
            else group.resting = true;
            group.nextLook = tick + LOOK;
            return false;
        }
        long[] taken = new long[moves.size()], put = new long[moves.size()];
        for (var move : moves) {
            group.changed.add(group.disks.get(move.from()).cell);
            group.changed.add(group.disks.get(move.to()).cell);
        }
        boolean complete = true;
        for (int i = 0; i < taken.length; i++) {
            var move = moves.get(i);
            var way = group.disks.get(move.from()).way();
            for (long now = 1; now > 0 && taken[i] < move.amount(); taken[i] += now) {
                // Blocks and nuggets in a bulk cell are the same, so there may be one or the other, but not both. Asked for more than it has, it loses the change.
                now = way.extract(move.kind(), Math.min(move.amount() - taken[i], atOnce(move)), Actionable.SIMULATE, US);
                if (now > 0) now = way.extract(move.kind(), now, Actionable.MODULATE, US);
            }
            if (taken[i] == move.amount()) continue;
            complete = false;
            group.resting = true;
            group.nextLook = tick + LOOK;
        }
        for (int i = 0; complete && i < put.length; i++) {
            var move = moves.get(i);
            put[i] = group.disks.get(move.to()).way().insert(move.kind(), move.amount(), Actionable.MODULATE, US);
            if (put[i] == move.amount()) continue;
            complete = false;
            if (group.refused.containsKey(move.to())) group.refused.get(move.to()).add(move.kind()); // Some disks have rules of their own.
        }
        if (!complete) {
            for (int i = 0; i < put.length; i++) if (put[i] > 0) group.disks.get(moves.get(i).to()).way().extract(moves.get(i).kind(), put[i], Actionable.MODULATE, US);
            for (int i = 0; i < taken.length; i++) if (taken[i] > 0) {
                var move = moves.get(i);
                long back = group.disks.get(move.from()).way().insert(move.kind(), taken[i], Actionable.MODULATE, US);
                if (back < taken[i]) back += storage.getInventory().insert(move.kind(), taken[i] - back, Actionable.MODULATE, US);
                if (back < taken[i]) LogUtils.getLogger().error("Lost {} of {}: neither its old disk nor the network takes it back", taken[i] - back, move.kind());
            }
        }
        for (var move : moves) {
            if (!complete) {
                group.refresh(move.from());
                group.refresh(move.to());
                continue;
            }
            group.moved(move.from(), move.kind(), -move.amount());
            group.moved(move.to(), move.kind(), move.amount());
            if (group.disks.get(move.from()).drive instanceof BlockEntity from && group.disks.get(move.to()).drive instanceof BlockEntity to) {
                SaveTogether.traded(from, to, move.from().isForAnyKinds() || move.to().isForAnyKinds());
            }
        }
        return complete;
    }

    /**
     * Some disks have rules of their own, whatever is on their lists: a matter cannon wants ammunition. That has to be known before anything
     * is taken out, because a disk that has got another list in the meantime does not take it back.
     */
    private static boolean isWelcome(Slot to, Move<AEKey> move, boolean alone) {
        if (alone || isBottomless(to.cell)) return to.cell.insert(move.kind(), move.amount(), Actionable.SIMULATE, US) == move.amount();
        // In an exchange there may be no space for it yet. So ask an empty one of the same sort, but not a DISK: that would get a file of its own.
        if (to.cell instanceof BasicCellInventory) return takes(StorageCells.getCellInventory(new ItemStack(to.drive.getCellItem(to.index)), null), move.kind());
        return !(move.kind() instanceof AEItemKey item && StorageCells.isCellHandled(item.toStack()));
    }

    /** DISKs never give more than this in one go. */
    private static long atOnce(Move<AEKey> move) { return move.from().isForAnyKinds() ? Math.min(move.amount(), Integer.MAX_VALUE) : move.amount(); }

    private void show(List<Worker> workers) {
        CellState light;
        Component text;
        var moving = groups.values().stream().filter(group -> !group.resting && group.last != null).findFirst();
        int homeless = groups.values().stream().filter(group -> group.plan != null).mapToInt(group -> group.plan.homeless().size()).sum();
        if (speed == 0) {
            light = CellState.FULL;
            text = Component.translatable("gui.ae2defrag.no_main");
        } else if (tick - lastMove < LOOK && moving.isPresent()) {
            light = CellState.TYPES_FULL;
            var move = moving.get().last;
            long total = moving.get().plan.target(move);
            text = move.to().isBottomless() || total == 0 ? Component.translatable("gui.ae2defrag.moving_all", move.kind().getDisplayName())
                    : Component.translatable("gui.ae2defrag.moving", move.kind().getDisplayName(), Math.min(100, 100 * move.to().amount(move.kind()) / total));
        } else if (tick - lastShortage < LOOK) {
            light = CellState.FULL;
            text = Component.translatable("gui.ae2defrag.no_power");
        } else if (groups.values().stream().anyMatch(group -> !group.resting && group.waitingFor > 0)) {
            light = CellState.TYPES_FULL;
            text = Component.translatable("gui.ae2defrag.saving");
        } else if (groups.values().stream().anyMatch(group -> group.resting && group.plan.isWaiting() && tick >= group.sparingUntil)) {
            light = CellState.TYPES_FULL;
            text = Component.translatable("gui.ae2defrag.sparing");
        } else if (homeless > 0) {
            light = CellState.FULL;
            text = Component.translatable("gui.ae2defrag.no_space", homeless);
        } else if (groups.values().stream().anyMatch(group -> group.resting && !group.plan.isWaiting() && !group.plan.pending().isEmpty())) {
            light = CellState.FULL;
            text = Component.translatable("gui.ae2defrag.no_kinds");
        } else {
            light = CellState.EMPTY;
            text = Component.translatable("gui.ae2defrag.tidy");
        }
        for (var worker : workers) {
            if (!(worker.drive instanceof AEBaseBlockEntity drive) || drive.getLevel() == null) continue;
            boolean changed = worker.needed ? worker.cell.show(light, text, drive.getLevel().getGameTime())
                    : worker.cell.show(CellState.ABSENT, Component.translatable("gui.ae2defrag.one_is_enough"), drive.getLevel().getGameTime());
            if (changed) drive.markForUpdate();
        }
    }
}
