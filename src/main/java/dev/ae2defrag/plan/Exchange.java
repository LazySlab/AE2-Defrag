package dev.ae2defrag.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * For disks so full that nothing can move on its own: several moves at once, each making the space the others need.
 * Starts from one move and, as long as a disk ends up with too much, has something else leave it, only as much as it takes.
 * Works with numbers instead of disks and kinds, because it may have to try many ways within a tick.
 */
final class Exchange<K> {
    private static final int STARTS = 64;

    private final List<Move<K>> pending;
    private final List<Disk<K>> disks = new ArrayList<>();
    /** For every move: its disks (-1 for a bottomless one), how much of the kind is there now, and the other moves of that kind. */
    private final int[] from, to;
    private final long[] atFrom, atTo;
    private final int[][] sameKind;
    /** For every disk: the moves that take something off it. */
    private final int[][] leaving;

    /** The attempt so far: how much of every move, and what every disk would then hold. */
    private final long[] amounts, sums;
    private final int[] kinds;
    private long total;

    static <K> List<Move<K>> smallest(List<Move<K>> pending, long most) {
        return pending.size() < 2 ? List.of() : new Exchange<>(pending).smallest(most);
    }

    private Exchange(List<Move<K>> pending) {
        this.pending = pending;
        int size = pending.size();
        from = new int[size];
        to = new int[size];
        atFrom = new long[size];
        atTo = new long[size];
        amounts = new long[size];
        var numbers = new IdentityHashMap<Disk<K>, Integer>();
        var byKind = new HashMap<K, List<Integer>>();
        for (int i = 0; i < size; i++) {
            var move = pending.get(i);
            from[i] = number(move.from(), numbers);
            to[i] = number(move.to(), numbers);
            atFrom[i] = move.from().amount(move.kind());
            atTo[i] = move.to().amount(move.kind());
            byKind.computeIfAbsent(move.kind(), k -> new ArrayList<>()).add(i);
        }
        // One list for all moves of a kind. There may be thousands of moves, and hundreds of the same kind.
        var lists = new HashMap<K, int[]>();
        byKind.forEach((kind, moves) -> lists.put(kind, toArray(moves)));
        sameKind = pending.stream().map(move -> lists.get(move.kind())).toArray(int[][]::new);
        kinds = new int[disks.size()];
        sums = new long[disks.size()];
        var byDisk = new ArrayList<List<Integer>>();
        for (int disk = 0; disk < disks.size(); disk++) byDisk.add(new ArrayList<>());
        for (int i = 0; i < size; i++) if (from[i] >= 0) byDisk.get(from[i]).add(i);
        leaving = byDisk.stream().map(Exchange::toArray).toArray(int[][]::new);
    }

    private int number(Disk<K> disk, Map<Disk<K>, Integer> numbers) {
        if (disk.isBottomless()) return -1;
        return numbers.computeIfAbsent(disk, d -> {
            disks.add(d);
            return disks.size() - 1;
        });
    }

    private static int[] toArray(List<Integer> list) { return list.stream().mapToInt(n -> n).toArray(); }

    private List<Move<K>> smallest(long most) {
        long[] best = null;
        long least = Long.MAX_VALUE;
        for (int i = 0; i < Math.min(STARTS, amounts.length) && least > 2 * most; i++) {
            Arrays.fill(amounts, 0);
            total = 0;
            for (int disk = 0; disk < kinds.length; disk++) {
                kinds[disk] = disks.get(disk).stored().size();
                sums[disk] = disks.get(disk).sum();
            }
            // What is in both places already can go over bit by bit. For anything else, all of it has to find a place.
            long first = Math.min(atTo[i] > 0 ? most : Long.MAX_VALUE, open(i));
            if (first <= 0 || atTo[i] == 0 && first < pending.get(i).amount()) continue;
            raise(i, first);
            if (!settle(least)) continue;
            best = amounts.clone();
            least = total;
        }
        var moves = new ArrayList<Move<K>>();
        for (int i = 0; best != null && i < best.length; i++) {
            var move = pending.get(i);
            if (best[i] > 0) moves.add(new Move<>(move.kind(), move.from(), move.to(), best[i]));
        }
        return moves;
    }

    private boolean settle(long lessThan) {
        for (int disk = 0; disk < kinds.length && total < lessThan; ) {
            if (hasSpace(disk)) disk++;
            else if (relieve(disk)) disk = 0;
            else return false;
        }
        return total < lessThan;
    }

    /** Has more leave that disk, by the way that moves least and does not just hand on the trouble. */
    private boolean relieve(int disk) {
        int best = -1;
        long bestAmount = 0, leastCost = Long.MAX_VALUE;
        boolean bestIsClean = false, tooManyKinds = kinds[disk] > disks.get(disk).size.kinds();
        long excess = excess(disk);
        for (int i : leaving[disk]) {
            long left = open(i);
            if (left <= 0) continue;
            long little = tooManyKinds ? left : Math.min(left, excess);
            for (long amount = little; ; amount = left) {
                raise(i, amount);
                boolean clean = to[i] < 0 || hasSpace(to[i]);
                long cost = excess(disk) <= 0 ? amount : amount * 2;
                raise(i, -amount);
                if (best < 0 || (clean == bestIsClean ? cost < leastCost : clean)) {
                    best = i;
                    bestAmount = amount;
                    bestIsClean = clean;
                    leastCost = cost;
                }
                if (amount == left) break;
            }
        }
        if (best < 0) return false;
        raise(best, bestAmount);
        return true;
    }

    private boolean hasSpace(int disk) { return kinds[disk] <= disks.get(disk).size.kinds() && excess(disk) <= 0; }

    /** How much too much is on it, in items. */
    private long excess(int disk) {
        var size = disks.get(disk).size;
        return sums[disk] - (size.bytes() - kinds[disk] * size.bytesPerKind()) * size.perByte();
    }

    /** How much more of it can go. A disk with an equal distribution card has a limit for every kind. */
    private long open(int i) {
        long left = pending.get(i).amount() - amounts[i];
        if (to[i] < 0) return left;
        long there = atTo[i];
        for (int other : sameKind[i]) there += (to[other] == to[i] ? amounts[other] : 0) - (from[other] == to[i] ? amounts[other] : 0);
        return Math.min(left, disks.get(to[i]).size.perKind() - there);
    }

    private void raise(int i, long by) {
        long left = atFrom[i], there = atTo[i];
        for (int other : sameKind[i]) {
            left += (to[other] == from[i] ? amounts[other] : 0) - (from[other] == from[i] ? amounts[other] : 0);
            there += (to[other] == to[i] ? amounts[other] : 0) - (from[other] == to[i] ? amounts[other] : 0);
        }
        amounts[i] += by;
        total += by;
        if (from[i] >= 0) count(from[i], left, left - by);
        if (to[i] >= 0) count(to[i], there, there + by);
    }

    private void count(int disk, long before, long after) {
        kinds[disk] += (after > 0 ? 1 : 0) - (before > 0 ? 1 : 0);
        sums[disk] += after - before;
    }
}
