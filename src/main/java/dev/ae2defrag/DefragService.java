package dev.ae2defrag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.config.PowerMultiplier;
import appeng.api.implementations.items.IStorageCell;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridCache;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridStorage;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.me.cache.NetworkMonitor;
import appeng.me.storage.CellInventory;
import appeng.me.storage.CellInventoryHandler;
import appeng.me.storage.FluidCellInventory;
import appeng.me.storage.FluidCellInventoryHandler;
import appeng.me.storage.ItemCellInventory;
import appeng.me.storage.ItemCellInventoryHandler;
import appeng.me.storage.MEInventoryHandler;
import appeng.tile.storage.TileDrive;
import appeng.util.IterationCounter;
import dev.ae2defrag.plan.Disk;
import dev.ae2defrag.plan.Move;
import dev.ae2defrag.plan.Plan;

/** One for every ME network. Keeps the disks in order that share a drive with a defrag cell of any kind, all of them together. The fastest cell does it. */
@SuppressWarnings({"unchecked", "rawtypes"}) // Every type of thing has classes of its own here, and none of the generics of AE2 cover all of them.
public final class DefragService implements IGridCache {
    /** Ticks between two looks at disks that are in order, and for which a light stays on. */
    private static final int LOOK = 20;
    private static final int STEPS_PER_TICK = 64;
    /** And no more time than this, in nanoseconds: with hundreds of full disks a single step may take a while. What is not done yet can wait for the next tick. */
    private static final long TIME_PER_TICK = 5_000_000;
    /** With little power it saves up for this many, not for every single item. */
    private static final int STEP = 256;
    // The planner doubles amounts for ranking and multiplies byte counts by nine. Check totals before adding.
    private static final long MAX_AMOUNT = Long.MAX_VALUE / 2;
    private static final BaseActionSource US = new BaseActionSource();

    /** One is enough for a drive, whether it does the work or not. */
    private record Worker(TileDrive drive, DefragCell.Inserted cell, boolean needed) {}

    /**
     * The drive makes a new way in whenever anything about it changes. So as long as it is the same one, all we know of it holds.
     *
     * @param way    lets the drive know, for its lights and to be saved
     * @param filter knows what may go in
     * @param cell   what is on it
     */
    private record Slot(TileDrive drive, int index, MEInventoryHandler way, CellInventoryHandler filter, CellInventory cell, int priority) {
        boolean isStill(Slot other) { return drive == other.drive && index == other.index && way == other.way && priority == other.priority; }
        boolean current() {
            return !drive.isInvalid() && drive.getCellInvBySlot(index) == way && filter.getCellInv() == cell
                    && drive.getInternalInventory().getStackInSlot(index) == cell.getItemStack();
        }
        // Returning to the original CellInventory bypasses the partition, not physical limits or the
        // item's own blacklist. A player may have lowered those limits since putting the contents in.
        boolean canRestore(Disk<IAEStack<?>> disk, IAEStack<?> kind) {
            if (disk.stored().size() > disk.size.kinds() || disk.usedBytes() > disk.size.bytes()
                    || disk.amount(kind) > disk.size.perKind()) return false;
            if (kind instanceof IAEItemStack item && item.getItem() instanceof IStorageCell) return false;
            return cell.getItemStack().getItem() instanceof IStorageCell storage && !storage.isBlackListed(kind);
        }
        long extract(IAEStack<?> kind, long amount, Actionable mode) { return size(way.extractItems(some(kind, amount), mode, US)); }
        long insert(IAEStack<?> kind, long amount, Actionable mode) { return amount - size(way.injectItems(some(kind, amount), mode, US)); }
    }

    private static IAEStack some(IAEStack<?> kind, long amount) { return kind.copy().setStackSize(amount); }
    private static long size(@Nullable IAEStack stack) { return stack == null ? 0 : stack.getStackSize(); }

    /** All disks for one type of thing. Items and fluids have nothing to do with each other. The size of a stack that stands for a kind means nothing. */
    private static final class Group {
        final IAEStackType<?> type;
        final int perOperation;
        final Map<Disk<IAEStack<?>>, Slot> disks = new LinkedHashMap<>();
        final Map<Disk<IAEStack<?>>, Set<IAEStack<?>>> refused = new IdentityHashMap<>();
        @Nullable Plan<IAEStack<?>> plan;
        /** Nothing to do, or nothing that can be done, unless something changes. */
        boolean resting;
        /** Nothing has been done yet of what the plan says. If there is nothing, all is in order. */
        boolean untouched;
        long nextLook;
        /** What the next step costs, if there was not enough for it, and the most it may move. That stays the same until it is done. */
        double waitingFor;
        long most;
        @Nullable Move<IAEStack<?>> last;

        Group(IAEStackType<?> type) {
            this.type = type;
            perOperation = Math.max(1, type.getAmountPerUnit());
        }

        boolean safeAmounts() {
            long left = MAX_AMOUNT;
            for (var slot : disks.values()) {
                long count = slot.cell.getStoredItemCount();
                if (count < 0 || count > left) return false;
                left -= count;
            }
            return true;
        }

        boolean refresh() {
            boolean changed = false;
            for (var disk : disks.keySet()) changed |= refresh(disk);
            return changed;
        }

        boolean refresh(Disk<IAEStack<?>> disk) {
            boolean changed = false;
            var cell = disks.get(disk).cell;
            var now = (IItemList<IAEStack>) cell.getAvailableItems(cell.getStackType().createPrimitiveList(), IterationCounter.fetchNewId());
            for (IAEStack kind : now) {
                // These primitive lists copy on add; neither the cell nor our requests mutate these keys.
                if (kind.getStackSize() <= 0 || disk.amount(kind) == kind.getStackSize()) continue;
                disk.set(kind, kind.getStackSize());
                changed = true;
            }
            for (var kind : List.copyOf(disk.stored().keySet())) if (size(now.findPrecise(kind)) <= 0) {
                disk.set(kind, 0);
                changed = true;
            }
            return changed;
        }
    }

    private final IGrid grid;
    private final List<TileDrive> drives = new ArrayList<>();
    private List<Slot> slots = List.of();
    private final Map<IAEStackType<?>, Group> groups = new LinkedHashMap<>();
    /** What it takes to look after these disks, per tick. */
    private double idlePower;
    /** Paid for already, but not moved yet. */
    private double saved;
    /** What the fastest defrag cell can move in a tick, and what is left of that in this one. Nothing if there are only secondary ones. */
    private long speed, budget;
    /** Whether it could do more in this tick if there was more power. */
    private boolean shortOfPower;
    private long tick, lastMove = -LOOK, lastShortage = -LOOK;

    public DefragService(IGrid grid) { this.grid = grid; }

    private IEnergyGrid energy() { return grid.getCache(IEnergyGrid.class); }

    @Override public void addNode(IGridNode node, IGridHost machine) { if (machine instanceof TileDrive drive) drives.add(drive); }
    @Override public void removeNode(IGridNode node, IGridHost machine) { if (machine instanceof TileDrive drive) drives.remove(drive); }
    @Override public void onSplit(IGridStorage storage) {}
    @Override public void onJoin(IGridStorage storage) {}
    @Override public void populateGridStorage(IGridStorage storage) {}

    @Override
    public void onUpdateTick() {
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
            double reserve = Math.min(energy().getMaxStoredPower() / 2, LOOK * (energy().getIdlePowerUsage() + idlePower));
            budget = (long) Math.max(0, Math.min(speed, energy().extractAEPower(speed + reserve, Actionable.SIMULATE, PowerMultiplier.CONFIG) - reserve));
            shortOfPower = budget < speed;
            for (var group : groups.values()) if (!isLocked(group)) work(group);
        }
        if (tick % (LOOK / 2) == 0) show(workers);
    }

    private void look(TileDrive drive, List<Worker> workers, List<Slot> disks) {
        if (drive.isInvalid() || !drive.isPowered()) return;
        var here = new ArrayList<DefragCell.Inserted>();
        for (int i = 0; i < drive.getCellCount(); i++) {
            if (inside(drive.getCellInvBySlot(i)) instanceof DefragCell.Inserted cell
                    && drive.getInternalInventory().getStackInSlot(i) != null
                    && drive.getInternalInventory().getStackInSlot(i).getItem() instanceof DefragCell) here.add(cell);
        }
        if (here.isEmpty()) return;
        var best = here.get(0);
        for (var cell : here) if (cell.speed > best.speed) best = cell;
        for (var cell : here) workers.add(new Worker(drive, cell, cell == best));
        speed = Math.max(speed, best.speed);
        for (int i = 0; i < drive.getCellCount(); i++) {
            MEInventoryHandler way = drive.getCellInvBySlot(i);
            if (!(inside(way) instanceof CellInventoryHandler filter) || !(filter.getCellInv() instanceof CellInventory cell)) continue;
            // Only AE2's ordinary item and fluid handlers have the exact, reversible semantics used below.
            if (!(filter.getClass() == ItemCellInventoryHandler.class && cell.getClass() == ItemCellInventory.class
                    || filter.getClass() == FluidCellInventoryHandler.class && cell.getClass() == FluidCellInventory.class)) continue;
            var slot = new Slot(drive, i, way, filter, cell, drive.getPriority());
            if (way.getAccess() == AccessRestriction.READ_WRITE && slot.current()) disks.add(slot);
        }
    }

    private static @Nullable IMEInventory inside(@Nullable MEInventoryHandler way) { return way == null ? null : way.getInternal(); }

    /** Starts afresh with these disks. */
    private void takeOver(List<Slot> now) {
        slots = now;
        groups.clear();
        idlePower = 0;
        var numbers = new IdentityHashMap<TileDrive, Integer>();
        // AE2 tries sticky cells before every ordinary drive, even one at maximum priority.
        var priorities = now.stream().map(Slot::priority).distinct().sorted().toList();
        for (var slot : now) {
            int drive = numbers.computeIfAbsent(slot.drive, d -> numbers.size());
            // With an overflow destruction card a disk says yes to everything and destroys what does not fit.
            if (slot.cell.isOverflow()) continue;
            // Someone has told it to hold no more than so many, whatever its size. The planner knows nothing of that.
            var stack = slot.cell.getItemStack();
            if (stack.hasTagCompound() && stack.getTagCompound().getLong("cellRestrictionAmount") > 0) continue;
            var type = slot.cell.getStackType();
            // AE2 itself multiplies its full byte count by the storage density, even if we cap the planner.
            int perByte = type.getAmountPerByte();
            long bytes = slot.cell.getTotalBytes();
            if (perByte <= 0 || bytes <= 0 || bytes > Math.min(Long.MAX_VALUE / 9, Long.MAX_VALUE / perByte)
                    || slot.cell.getBytesPerType() < 0 || slot.cell.getBytesPerType() > bytes) continue;
            var group = groups.computeIfAbsent(type, Group::new);
            int priority = java.util.Collections.binarySearch(priorities, slot.priority);
            if (slot.way.getSticky()) priority += priorities.size();
            group.disks.put(disk(slot, type, drive, priority, group), slot);
            idlePower += slot.cell.getIdleDrain() * AE2Defrag.idle;
        }
    }

    private static Disk<IAEStack<?>> disk(Slot slot, IAEStackType<?> type, int drive, int priority, Group group) {
        var cell = slot.cell;
        int perByte = type.getAmountPerByte();
        // AE2 uses the type restriction ahead of the partition list, even when the list is shorter.
        long perKind = cell.isDistribution() ? cell.getRemainingItemsCountDist(null) : Long.MAX_VALUE;
        var size = new Disk.Size(Math.min(cell.getTotalBytes(), MAX_AMOUNT / perByte), cell.getBytesPerType(), (int) cell.getTotalItemTypes(), perByte, perKind);
        boolean partitioned = slot.filter.isPreformatted() && slot.filter.getIncludeExcludeMode() == IncludeExclude.WHITELIST;
        var refused = new HashSet<IAEStack<?>>();
        var disk = new Disk<IAEStack<?>>(size, drive, priority, partitioned, kind -> slot.way.canAccept((IAEStack) kind)
                && (!slot.way.getSticky() || slot.way.isPrioritized((IAEStack) kind) || slot.extract(kind, 1, Actionable.SIMULATE) > 0)
                && !refused.contains(kind));
        group.refused.put(disk, refused);
        return disk;
    }

    /** The ME Storage Reshuffle takes everything out and puts it back in, and locks the network for all others meanwhile. */
    private boolean isLocked(Group group) {
        return grid.<IStorageGrid>getCache(IStorageGrid.class).getMEMonitor(group.type) instanceof NetworkMonitor<?> monitor && monitor.isLocked();
    }

    private void work(Group group) {
        if (group.resting && tick < group.nextLook) return;
        if (!group.safeAmounts()) {
            group.plan = null;
            group.waitingFor = 0;
            group.resting = true;
            group.nextLook = tick + LOOK;
            return;
        }
        boolean changed = group.refresh();
        if (group.resting && !changed && group.plan != null) {
            group.nextLook = tick + LOOK;
            return;
        }
        if (group.plan == null || group.resting) plan(group);
        long start = System.nanoTime();
        for (int step = 0; step < STEPS_PER_TICK && (step == 0 || System.nanoTime() - start < TIME_PER_TICK); step++) {
            if (!save(group.waitingFor)) return;
            if (group.waitingFor == 0) {
                if (budget <= 0 && (step > 0 || !shortOfPower)) return;
                // Only save up for a larger batch when power is scarce, not when another group spent part of this tick.
                group.most = (shortOfPower ? Math.max(budget, Math.min(speed, STEP)) : budget) * group.perOperation;
            }
            var moves = group.plan.next(group.most, false);
            if (moves.isEmpty()) {
                group.waitingFor = 0;
                if (group.untouched) group.resting = true;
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
        group.waitingFor = 0;
        group.plan = Plan.of(group.disks.keySet());
        group.resting = false;
        group.untouched = true;
        // For a very big network this takes a while, so not every second. One percent of the time at most.
        group.nextLook = tick + Math.max(LOOK, (System.nanoTime() - start) / 500_000);
    }

    private double pay(double amount) {
        double paid = amount <= 0 ? 0 : energy().extractAEPower(amount, Actionable.MODULATE, PowerMultiplier.CONFIG);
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
    private boolean carryOut(Group group, List<Move<IAEStack<?>>> moves) {
        for (var move : moves) {
            var from = group.disks.get(move.from());
            var to = group.disks.get(move.to());
            if (!from.current() || !to.current() || move.amount() <= 0 || !from.canRestore(move.from(), move.kind())
                    || from.extract(move.kind(), move.amount(), Actionable.SIMULATE) != move.amount()) {
                group.resting = true;
                group.nextLook = tick + LOOK;
                return false;
            }
            // An exchange only fits after the other stacks leave. A simple move must already fit now.
            if (moves.size() == 1 && to.insert(move.kind(), move.amount(), Actionable.SIMULATE) != move.amount()) {
                group.refused.get(move.to()).add(move.kind());
                return false;
            }
        }
        long[] taken = new long[moves.size()];
        long[] put = new long[moves.size()];
        boolean complete = true;
        for (int i = 0; i < taken.length; i++) {
            var move = moves.get(i);
            taken[i] = group.disks.get(move.from()).extract(move.kind(), move.amount(), Actionable.MODULATE);
            if (taken[i] != move.amount()) {
                complete = false;
                break;
            }
        }
        // After all the withdrawals even an exchange can be simulated against the live handlers.
        if (complete && moves.size() > 1) for (var move : moves) {
            if (group.disks.get(move.to()).insert(move.kind(), move.amount(), Actionable.SIMULATE) == move.amount()) continue;
            group.refused.get(move.to()).add(move.kind());
            complete = false;
            break;
        }
        for (int i = 0; complete && i < put.length; i++) {
            var move = moves.get(i);
            put[i] = group.disks.get(move.to()).insert(move.kind(), taken[i], Actionable.MODULATE);
            if (put[i] == taken[i]) continue;
            complete = false;
            group.refused.get(move.to()).add(move.kind());
        }
        if (!complete) {
            // Undo only what actually moved. A new partition may forbid the original contents: restore
            // them to that very same CellInventory, never to the network (which may include void cells).
            for (int i = put.length - 1; i >= 0; i--) if (put[i] > 0) {
                var move = moves.get(i);
                long back = group.disks.get(move.to()).extract(move.kind(), put[i], Actionable.MODULATE);
                taken[i] -= put[i] - back;
                if (back != put[i]) SaveTogether.traded(group.disks.get(move.from()).drive, group.disks.get(move.to()).drive);
            }
            for (int i = taken.length - 1; i >= 0; i--) if (taken[i] > 0) {
                var move = moves.get(i);
                var cell = group.disks.get(move.from()).cell;
                if (size(cell.injectItems(some(move.kind(), taken[i]), Actionable.MODULATE, US)) != 0)
                    throw new IllegalStateException("AE2 refused to restore a stack to its original storage cell");
            }
        }
        for (var move : moves) {
            group.refresh(move.from());
            group.refresh(move.to());
            if (complete) SaveTogether.traded(group.disks.get(move.from()).drive, group.disks.get(move.to()).drive);
        }
        return complete;
    }

    private void show(List<Worker> workers) {
        int light;
        String text;
        IAEStack<?> kind = null;
        long number = 0;
        var moving = groups.values().stream().filter(group -> !group.resting && group.last != null).findFirst();
        int homeless = groups.values().stream().filter(group -> group.plan != null).mapToInt(group -> group.plan.homeless().size()).sum();
        if (speed == 0) {
            light = DefragCell.RED;
            text = "gui.ae2defrag.no_main";
        } else if (groups.values().stream().anyMatch(this::isLocked)) {
            light = DefragCell.ORANGE;
            text = "gui.ae2defrag.reshuffling";
        } else if (tick - lastMove < LOOK && moving.isPresent()) {
            light = DefragCell.ORANGE;
            var move = moving.get().last;
            kind = move.kind();
            long total = moving.get().plan.target(move);
            text = total == 0 ? "gui.ae2defrag.moving_all" : "gui.ae2defrag.moving";
            if (total > 0) number = (long) Math.min(100, 100.0 * move.to().amount(move.kind()) / total);
        } else if (tick - lastShortage < LOOK) {
            light = DefragCell.RED;
            text = "gui.ae2defrag.no_power";
        } else if (groups.values().stream().anyMatch(group -> !group.resting && group.waitingFor > 0)) {
            light = DefragCell.ORANGE;
            text = "gui.ae2defrag.saving";
        } else if (groups.values().stream().anyMatch(group -> group.resting && group.plan == null)) {
            light = DefragCell.RED;
            text = "gui.ae2defrag.unsafe_amount";
        } else if (homeless > 0) {
            light = DefragCell.RED;
            text = "gui.ae2defrag.no_space";
            number = homeless;
        } else if (groups.values().stream().anyMatch(group -> group.resting && group.plan != null && !group.plan.pending().isEmpty())) {
            light = DefragCell.RED;
            text = "gui.ae2defrag.no_kinds";
        } else {
            light = DefragCell.GREEN;
            text = "gui.ae2defrag.tidy";
        }
        // The drive looks at its lights by itself, more than once a second.
        for (var worker : workers) {
            long time = worker.drive.getWorldObj().getTotalWorldTime();
            worker.cell.show(worker.needed ? new DefragCell.Status(text, kind, number, light, time) : new DefragCell.Status("gui.ae2defrag.one_is_enough", null, 0, DefragCell.NO_LIGHT, time));
        }
    }
}
