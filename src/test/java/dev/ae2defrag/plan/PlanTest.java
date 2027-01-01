package dev.ae2defrag.plan;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

/** Partitioned disks full, every kind in one place otherwise, the big piles on the big disks, nothing lost, and nothing moved without need: tried on thousands of made-up networks. */
class PlanTest {
    static final int FIRST = Integer.getInteger("plan.first", 0), ROUNDS = Integer.getInteger("plan.rounds", 2000);

    /** Every seed makes a network of its own, so they can all be tried at once. */
    private static void each(int first, int rounds, IntConsumer test) { IntStream.range(first, first + rounds).parallel().forEach(test); }

    static Disk.Size items(int k) { return new Disk.Size(k * 1024L, k * 8L, 63, 8, Long.MAX_VALUE); }
    static <K> Disk<K> disk(int k) { return new Disk<>(items(k), 0, 0, false, any -> true); }

    /** One that holds a single kind, like a matter cannon. */
    static <K> Disk<K> cannon(int priority, Predicate<K> takes) { return new Disk<>(new Disk.Size(512, 8, 1, 8, Long.MAX_VALUE), 0, priority, true, takes); }

    static <K> Disk<K> partitioned(int k, int priority, Predicate<K> takes) { return new Disk<>(items(k), 0, priority, true, takes); }

    static <K> Disk<K> anyKinds(int k) { return new Disk<>(Disk.Size.ofAnyKinds(k * 1000L), 0, 0, false, any -> true); }

    /** Disks of all sizes, often filled to the brim, with things all over the place. A third of the networks have some for any number of kinds. */
    static List<Disk<Integer>> network(Random random) {
        var disks = new ArrayList<Disk<Integer>>();
        int[] sizes = {1, 4, 16, 64, 256, 1024, 4096, 16384};
        int smallest = random.nextInt(sizes.length), spread = 1 + random.nextInt(4);
        int count = 1 + random.nextInt(8), kinds = 1 + random.nextInt(random.nextInt(4) == 0 ? 500 : 80);
        boolean priorities = random.nextInt(4) == 0, cards = random.nextInt(4) == 0, anyKinds = random.nextInt(3) == 0;
        for (int i = 0; i < count; i++) {
            var size = items(sizes[Math.min(sizes.length - 1, smallest + random.nextInt(spread))]);
            if (cards && random.nextInt(4) == 0) size = new Disk.Size(size.bytes(), size.bytesPerKind(), 63, 8, Disk.ceilDiv((size.bytes() - 63 * size.bytesPerKind()) * 8, 63));
            if (anyKinds && random.nextInt(3) == 0) size = Disk.Size.ofAnyKinds(size.bytes() / 1024 * 1000);
            boolean partitioned = random.nextInt(3) == 0;
            if (partitioned && random.nextInt(3) == 0) size = new Disk.Size(512, 8, 1, 8, Long.MAX_VALUE);
            Set<Integer> list = new HashSet<>();
            for (int n = random.nextInt(random.nextBoolean() ? 3 : 63); n >= 0; n--) list.add(random.nextInt(kinds));
            disks.add(new Disk<>(size, i / 3, priorities ? random.nextInt(2) : 0, partitioned, partitioned ? list::contains : any -> true));
        }
        double fill = random.nextInt(3) == 0 ? 1 : random.nextDouble();
        for (var disk : disks) {
            for (int tries = random.nextInt(disk.isForAnyKinds() ? 400 : 90); tries > 0; tries--) {
                int kind = random.nextInt(kinds);
                long room = disk.takes(kind) ? disk.room(kind) : 0;
                if (room > 0) disk.set(kind, disk.amount(kind) + 1 + (long) ((room - 1) * Math.pow(random.nextDouble(), 1 + random.nextInt(12)) * fill));
            }
            if (fill == 1 && !disk.stored().isEmpty()) {
                int kind = disk.stored().keySet().iterator().next();
                disk.set(kind, disk.amount(kind) + disk.room(kind));
            }
        }
        if (random.nextInt(5) == 0) {
            int only = random.nextInt(kinds);
            var bulk = Disk.<Integer>bottomless(0, random.nextInt(3) > 0, kind -> kind == only);
            if (random.nextBoolean()) bulk.set(only, random.nextInt(1_000_000));
            if (random.nextInt(4) == 0) bulk.set(random.nextInt(kinds), random.nextInt(1_000_000)); // From before it was set to something else.
            disks.add(bulk);
        }
        return disks;
    }

    static <K> Map<K, Long> totals(List<Disk<K>> disks) {
        var totals = new HashMap<K, Long>();
        for (var disk : disks) disk.stored().forEach((kind, amount) -> totals.merge(kind, amount, Long::sum));
        return totals;
    }

    record Work(long moved, int steps, int exchanges, long biggest, Plan<?> plan) {}

    /** Works until there is nothing left to do. Now and then it is interrupted and has to start over from where it is. */
    static <K> Work tidyUp(List<Disk<K>> disks, long most, Random interrupt) {
        var before = totals(disks);
        long moved = 0, swallowed = 0, biggest = 0;
        int steps = 0, exchanges = 0, interruptions = 0, plans = 1;
        long longest = 1000 + 20 * before.values().stream().mapToLong(n -> Disk.ceilDiv(n, most)).sum();
        var plan = Plan.of(disks);
        for (boolean fresh = true; ; fresh = false) {
            var moves = plan.next(most, false);
            if (moves.isEmpty() && fresh) break;
            if (moves.isEmpty() || interruptions < 5 && interrupt.nextInt(50) == 0) {
                if (moves.isEmpty()) assertTrue(++plans < 10, "Never content");
                else interruptions++;
                plan = Plan.of(disks);
                moves = plan.next(most, false);
                if (moves.isEmpty()) break;
            }
            Disk.apply(moves);
            long amount = moves.stream().mapToLong(Move::amount).sum();
            assertTrue(amount > 0);
            assertTrue(moves.size() > 1 || amount <= most, "A single move of " + amount);
            if (moves.size() > 1) {
                exchanges++;
                biggest = Math.max(biggest, amount);
            }
            for (var move : moves) if (move.to().isBottomless() && !move.to().gives) swallowed += move.amount();
            moved += amount;
            assertTrue(++steps < longest, "Never ends");
        }
        var after = totals(disks);
        assertEquals(before.values().stream().mapToLong(n -> n).sum(), after.values().stream().mapToLong(n -> n).sum() + swallowed);
        for (var kind : before.keySet()) if (disks.stream().noneMatch(d -> d.isBottomless() && !d.gives && d.takes(kind))) assertEquals(before.get(kind), after.get(kind));
        for (var disk : disks) if (!disk.isBottomless()) assertTrue(disk.usedBytes() <= disk.size.bytes() && disk.stored().size() <= disk.size.kinds());
        return new Work(moved, steps, exchanges, biggest, plan);
    }

    /** More than any single one of these disks holds. */
    static <K> Set<K> tooMuch(Map<K, Long> totals, List<Disk<K>> disks) {
        var tooMuch = new HashMap<>(totals);
        tooMuch.entrySet().removeIf(e -> disks.stream().anyMatch(d -> d.takes(e.getKey()) && e.getValue() <= Math.min(d.size.perKind(), Disk.room(d.size, 1, 0))));
        return tooMuch.keySet();
    }

    static <K> List<Disk<K>> ordinary(List<Disk<K>> disks) { return disks.stream().filter(d -> !d.partitioned && !d.isBottomless()).toList(); }

    /** What is left untidy that should not be. */
    static <K> List<String> untidy(List<Disk<K>> each) {
        var all = Plan.forAnyKindsAsOne(each);
        var wrong = new ArrayList<String>();
        var disks = ordinary(all);
        for (var disk : all) if (disk.partitioned) {
            for (var kind : disk.stored().keySet()) if (!disk.takes(kind)) wrong.add(kind + " does not belong on " + disk);
            // Of what is on two of the same size either may have more, and then the other has space left that was meant for it.
            if (all.stream().anyMatch(d -> d != disk && d.partitioned && d.size.capacity() == disk.size.capacity()
                    && d.stored().keySet().stream().anyMatch(kind -> disk.amount(kind) > 0))) continue;
            for (var kind : totals(all).keySet()) {
                boolean elsewhere = all.stream().anyMatch(d -> d.amount(kind) > 0 && (!d.partitioned || d.size.capacity() > disk.size.capacity()));
                boolean alone = disk.stored().isEmpty() || disk.stored().size() == 1 && disk.amount(kind) > 0;
                if (elsewhere && disk.takes(kind) && disk.room(kind) > (alone ? 0 : disk.size.capacity() / 10)) wrong.add("More of " + kind + " should be on " + disk);
            }
        }
        var totals = totals(disks);
        var tooMuch = tooMuch(totals, disks);
        totals.forEach((kind, total) -> {
            if (all.stream().anyMatch(d -> d.isBottomless() && d.takes(kind))) wrong.add(kind + " belongs into the bottomless one");
            var holders = disks.stream().filter(d -> d.amount(kind) > 0).toList();
            if (holders.size() > 1 && !tooMuch.contains(kind)) wrong.add(kind + " is in pieces");
            if (holders.size() > 1) return;
            for (var bigger : disks) {
                var holder = holders.get(0);
                // What takes several disks has them kept free for it, even while it does not need all of that.
                if (!bigger.takes(kind) || tooMuch.stream().anyMatch(bigger::takes) || total > bigger.size.perKind() || bigger.priority < holder.priority
                        || bigger.priority == holder.priority && (bigger.isForAnyKinds() == holder.isForAnyKinds()
                                ? bigger.size.capacity() <= holder.size.capacity() : bigger.isForAnyKinds())) continue;
                var staying = bigger.stored().values().stream().filter(n -> n * 2 >= total).toList();
                long bytes = bigger.size.bytesFor(staying.size() + 1, staying.stream().mapToLong(n -> n).sum() + total);
                if (staying.size() < bigger.size.kinds() && bytes <= bigger.size.bytes() * 9 / 10) wrong.add(total + " of " + kind + " should be on " + bigger + " rather than " + holder);
            }
        });
        return wrong;
    }

    @Test void anyNetworkGetsTidyAndStaysSo() { tidy(false); }

    /** With nothing to slow it down it takes whole piles at once. */
    @Test void soItDoesAtAnySpeed() { tidy(true); }

    private static void tidy(boolean fast) {
        AtomicInteger outOfKinds = new AtomicInteger(), exchanges = new AtomicInteger(), moves = new AtomicInteger();
        AtomicIntegerArray networks = new AtomicIntegerArray(11), tight = new AtomicIntegerArray(11);
        each(FIRST, ROUNDS, seed -> {
            var disks = network(new Random(seed));
            var before = disks.toString();
            try {
                int full = (int) (disks.stream().filter(d -> !d.isBottomless()).mapToLong(Disk::usedBytes).sum() * 10
                        / disks.stream().filter(d -> !d.isBottomless()).mapToLong(d -> d.size.bytes()).sum());
                networks.incrementAndGet(full);
                long most = fast ? 1L << 40 : Math.max(256, totals(disks).values().stream().mapToLong(n -> n).sum() / 100);
                var work = tidyUp(disks, most, new Random(seed));
                moves.addAndGet(work.steps);
                exchanges.addAndGet(work.exchanges);
                if (work.plan.isTight()) tight.incrementAndGet(full);
                else if (disks.stream().allMatch(d -> !d.isBottomless() && d.isOutOfKinds())) outOfKinds.incrementAndGet();
                else assertEquals(List.of(), untidy(disks));
            } catch (Throwable e) {
                throw new AssertionError("Seed " + seed + ": " + before + "\nnow " + disks, e);
            }
        });
        System.out.printf("%d networks, %d without a free kind, %d steps, %d exchanges%nBy tenths full %s, of these too tight to sort %s%n",
                ROUNDS, outOfKinds.get(), moves.get(), exchanges.get(), networks, tight);
    }

    /**
     * Once its plan is carried out, a network that is not too full needs no other. Only what takes several disks may need a few to settle,
     * and one in several hundred wants to improve on a big pile of which a partitioned disk took some. That is it then.
     */
    @Test void onePlanIsEnough() {
        AtomicInteger again = new AtomicInteger(), checked = new AtomicInteger();
        each(FIRST, ROUNDS, seed -> {
            var disks = network(new Random(seed));
            if (!tooMuch(totals(disks), ordinary(disks)).isEmpty()) return;
            long most = Math.max(256, totals(disks).values().stream().mapToLong(n -> n).sum() / 100);
            for (int plans = 0; ; plans++) {
                var plan = Plan.of(disks);
                if (plans == 0 && plan.isTight()) return;
                if (plans == 1) checked.incrementAndGet();
                if (plans > 0 && plan.pending().isEmpty()) return;
                assertTrue(plans < 3, () -> "Seed " + seed + " " + disks);
                if (plans == 1) again.incrementAndGet();
                for (var moves = plan.next(most, false); !moves.isEmpty(); moves = plan.next(most, false)) Disk.apply(moves);
                if (!plan.pending().isEmpty()) return; // Out of kinds.
            }
        });
        System.out.println(checked + " networks done with one plan, except for " + again);
        assertTrue(again.get() * 400 <= checked.get(), again + " of " + checked);
    }

    /** While it works on a plan, farms and crafting change what is on the disks. Whatever it does next still has to be possible. */
    @Test void everyStepIsPossibleWhateverElseHappens() {
        each(FIRST, ROUNDS, seed -> {
            var random = new Random(seed);
            var disks = network(random);
            var ordinary = disks.stream().filter(d -> !d.isBottomless()).toList();
            var plan = Plan.of(disks);
            for (int step = 0; step < 60; step++) {
                for (int i = random.nextInt(4); i > 0; i--) {
                    var disk = ordinary.get(random.nextInt(ordinary.size()));
                    int kind = random.nextInt(80);
                    long room = disk.takes(kind) ? disk.room(kind) : 0, there = disk.amount(kind);
                    if (random.nextBoolean()) disk.set(kind, there + (random.nextInt(3) == 0 ? room : room / 50));
                    else disk.set(kind, random.nextInt(3) == 0 ? 0 : there - there / 10);
                }
                boolean spare = random.nextInt(4) == 0;
                var moves = plan.next(random.nextInt(4) == 0 ? 1L << 40 : 1 + random.nextInt(5000), spare);
                assertTrue(!spare || moves.stream().noneMatch(m -> m.from().isForAnyKinds() || m.to().isForAnyKinds()));
                if (moves.isEmpty()) plan = Plan.of(disks);
                long before = totals(disks).values().stream().mapToLong(n -> n).sum();
                assertDoesNotThrow(() -> Disk.apply(moves), () -> "Seed " + seed + " " + moves);
                long swallowed = moves.stream().filter(m -> m.to().isBottomless() && !m.to().gives).mapToLong(Move::amount).sum();
                assertTrue(moves.stream().noneMatch(m -> m.from().isBottomless() && (!m.from().gives || !m.to().partitioned)));
                assertEquals(before, swallowed + totals(disks).values().stream().mapToLong(n -> n).sum());
            }
        });
    }

    @Test void aLimitForEveryKindHoldsInAnExchangeToo() {
        var limited = new Disk<>(new Disk.Size(1024, 8, 63, 8, 67), 0, 1, false, (String any) -> true);
        Disk<String> plain = disk(1);
        limited.set("X", 1);
        limited.set("Y", 67);
        plain.set("X", 66);
        plain.set("Y", 1);
        var plan = Plan.of(List.of(limited, plain));
        limited.set("X", 66);
        plain.set("Y", 7997);
        Disk.apply(plan.next(256, false));
    }

    @Test void piecesThatBelongElsewhereCanStillGiveBackAKind() {
        Disk<String> big = disk(4), one = disk(1), two = disk(1);
        for (int i = 0; i < 63; i++) big.set("a" + i, 1);
        for (int i = 0; i < 62; i++) {
            one.set("b" + i, 1);
            two.set("c" + i, 1);
        }
        one.set("X", 100);
        two.set("X", 100);
        tidyUp(List.of(big, one, two), 256, new Random(1));
        assertEquals(200, big.amount("X"));
    }

    @Test void theLowestPriorityComesLast() {
        Disk<String> last = new Disk<>(items(64), 0, Integer.MIN_VALUE, false, any -> true), first = disk(1);
        first.set("X", 1);
        assertTrue(Plan.of(List.of(last, first)).pending().isEmpty());
    }

    @Test void fluidsOnTheBiggestDisks() {
        var size = new Disk.Size(256L << 20, (256L << 20) / 128, 18, 8000, Long.MAX_VALUE);
        Disk<String> big = new Disk<>(size, 0, 0, false, any -> true), small = new Disk<>(new Disk.Size(1024, 8, 18, 8000, Long.MAX_VALUE), 0, 0, false, any -> true);
        big.set("water", big.room("water") - 50_000_000_000L);
        big.set("milk", 1);
        small.set("lava", small.room("lava"));
        tidyUp(List.of(small, big), 1L << 32, new Random(1));
        assertEquals(List.of(), untidy(List.of(small, big)));
        assertTrue(small.stored().isEmpty() || big.usedBytes() >= size.bytes() * 9 / 10);
    }

    /** Twenty drives full of disks that take only what they are set to, and ten thousand kinds. */
    @Test void aHugeNetworkDoesNotTakeForever() {
        var disks = new ArrayList<Disk<Integer>>();
        for (int i = 0; i < 200; i++) {
            int n = i;
            var disk = new Disk<Integer>(items(4), i / 10, 20 - i / 10, true, kind -> kind == n || kind == n + 1 || kind / 50 == n + 20);
            disk.set(n, 21000 - n);
            for (int kind = (n + 20) * 50; kind < (n + 21) * 50; kind++) disk.set(kind, 1);
            disks.add(disk);
        }
        long plan = Long.MAX_VALUE, next = Long.MAX_VALUE;
        for (int i = 0; i < 20; i++) {
            long start = System.nanoTime();
            var made = Plan.of(disks);
            long middle = System.nanoTime();
            made.next(256, false);
            plan = Math.min(plan, middle - start);
            next = Math.min(next, System.nanoTime() - middle);
        }
        System.out.printf("200 disks, 10000 kinds: %d us for a plan, %d us for a step%n", plan / 1000, next / 1000);
        assertTrue(plan < 200_000_000 && next < 20_000_000);
    }

    /** Twenty drives of small disks with bits of everything: there may be dozens of steps in a tick, so each has to be quick. */
    @Test void manySmallDisksInBitsAreQuickToo() {
        var random = new Random(5);
        var disks = new ArrayList<Disk<Integer>>();
        for (int i = 0; i < 4; i++) disks.add(disk(256));
        for (int i = 0; i < 200; i++) {
            var disk = new Disk<Integer>(items(1), 1 + i / 10, 0, false, any -> true);
            for (int kind = 0; kind < 63; kind++) disk.set(random.nextInt(150), 1 + random.nextInt(60));
            disks.add(disk);
        }
        var before = totals(disks);
        var plan = Plan.of(disks);
        int steps = 0;
        long start = System.nanoTime();
        for (var moves = plan.next(256, false); steps < 1000 && !moves.isEmpty(); moves = plan.next(256, false), steps++) Disk.apply(moves);
        long step = (System.nanoTime() - start) / steps;
        System.out.printf("204 disks in bits: %d us for a step%n", step / 1000);
        assertEquals(before, totals(disks));
        assertTrue(steps == 1000 && step < 2_000_000);
    }

    /** The same without a big one to go to, and not a single kind to spare: it takes one exchange after the other. */
    @Test void manyFullDisksAreQuickToo() {
        var random = new Random(5);
        var disks = new ArrayList<Disk<Integer>>();
        for (int i = 0; i < 200; i++) {
            var disk = new Disk<Integer>(items(4), i / 10, 0, false, any -> true);
            var kinds = new ArrayList<Integer>();
            for (int kind = 0; kind < 150; kind++) kinds.add(kind);
            java.util.Collections.shuffle(kinds, random);
            for (int kind : kinds.subList(0, 63)) disk.set(kind, 1 + random.nextInt(450));
            disks.add(disk);
        }
        var before = totals(disks);
        var plan = Plan.of(disks);
        int steps = 0;
        long start = System.nanoTime();
        for (var moves = plan.next(2048, false); steps < 1000 && !moves.isEmpty(); moves = plan.next(2048, false), steps++) Disk.apply(moves);
        long step = (System.nanoTime() - start) / Math.max(steps, 1);
        System.out.printf("200 full disks: %d steps, %d us for a step%n", steps, step / 1000);
        assertEquals(before, totals(disks));
        assertTrue(steps == 1000 && step < 5_000_000);
    }

    @Test void fullDisksTradeOnlyAsMuchAsItTakes() {
        Disk<String> big = disk(16384), small = disk(256);
        big.set("bolts", 3000);
        big.set("nuts", 5000);
        big.set("stone", big.room("stone"));
        small.set("gravel", 500_000);
        for (int i = 0; i < 40; i++) small.set("sand" + i, 20_000);
        small.set("dirt", small.room("dirt"));
        assertTrue(big.usedBytes() == big.size.bytes() && small.usedBytes() == small.size.bytes());
        var work = tidyUp(List.of(small, big), 256, new Random(1));
        assertEquals(500_000, big.amount("gravel"));
        assertEquals(0, big.amount("bolts") + big.amount("nuts"));
        assertEquals(1, work.exchanges);
        assertEquals(8000 + 40768, work.biggest);
    }

    @Test void whatIsNearlyAsManyStays() {
        Disk<Integer> big = disk(64), small = disk(4);
        for (int i = 0; i < 63; i++) big.set(i, 100);
        small.set(100, 199);
        assertTrue(Plan.of(List.of(small, big)).pending().isEmpty());
        small.set(100, 201);
        tidyUp(List.of(small, big), 256, new Random(1));
        assertEquals(201, big.amount(100));
        assertEquals(List.of(100L), List.copyOf(small.stored().values()));
    }

    @Test void withoutAFreeKindOnlyPiecesComeTogether() {
        Disk<Integer> big = disk(64), small = disk(16);
        for (int i = 0; i < 63; i++) {
            big.set(i, 10);
            small.set(i + 100, 100);
        }
        assertFalse(Plan.of(List.of(big, small)).pending().isEmpty());
        assertTrue(Plan.of(List.of(big, small)).next(256, false).isEmpty());
        big.set(0, 0);
        big.set(100, 5);
        tidyUp(List.of(big, small), 256, new Random(1));
        assertEquals(List.of(), untidy(List.of(big, small)));
    }

    /** The big piles onto the disks with only so many kinds, from big to small. The other gets what is left, and no more of it is kept there than need be. */
    @Test void disksForAnyKindsComeLast() {
        Disk<Integer> big = disk(64), small = disk(4), last = anyKinds(256);
        for (int i = 0; i < 200; i++) last.set(i, 1 + i);
        small.set(500, 5);
        big.set(199, 1);
        var disks = List.of(last, small, big);
        tidyUp(disks, 256, new Random(1));
        assertEquals(List.of(), untidy(disks));
        for (int i = 137; i < 200; i++) assertTrue(big.amount(i) >= i, i + " is not on the big one");
        for (int i = 74; i < 137; i++) assertEquals(1 + i, small.amount(i));
        for (int i = 0; i < 74; i++) assertEquals(1 + i, last.amount(i));
        assertEquals(5, last.amount(500));
    }

    @Test void disksForAnyKindsCanBeSpared() {
        Disk<String> big = disk(64), small = disk(4), last = anyKinds(64);
        last.set("stone", 5000);
        small.set("dirt", 300);
        big.set("dirt", 400);
        var plan = Plan.of(List.of(last, small, big));
        Disk.apply(plan.next(1 << 20, true));
        assertEquals(700, big.amount("dirt"));
        assertTrue(plan.next(1 << 20, true).isEmpty() && plan.isWaiting());
        Disk.apply(plan.next(1 << 20, false));
        assertEquals(5000, big.amount("stone"));
        assertTrue(plan.next(1 << 20, true).isEmpty() && !plan.isWaiting());
    }

    @Test void aCannonIsFilledUpAndStaysSo() {
        Disk<String> gold = cannon(-5, "gold"::equals), iron = cannon(0, kind -> kind.equals("iron") || kind.equals("tin")), big = disk(64), small = disk(16);
        big.set("gold", 100_000);
        big.set("stone", 50_000);
        small.set("iron", 3000);
        var disks = List.of(big, small, gold, iron);
        tidyUp(disks, 256, new Random(1));
        assertEquals(4032, gold.amount("gold"));
        assertEquals(100_000 - 4032, big.amount("gold"));
        assertEquals(3000, iron.amount("iron"));
        gold.set("gold", 4000);
        tidyUp(disks, 256, new Random(1));
        assertEquals(4032, gold.amount("gold"));
        // It is not emptied again when there is as much of the other.
        small.set("tin", 3500);
        assertEquals(List.of(), Plan.of(disks).pending().stream().filter(m -> m.from() == iron).toList());
    }

    @Test void eachOfTheCannonsGetsItsShare() {
        Disk<String> one = cannon(0, "gold"::equals), two = cannon(0, "gold"::equals), cell = partitioned(4, 0, "gold"::equals), big = disk(64);
        cell.set("gold", 5000);
        var disks = List.of(big, cell, one, two);
        tidyUp(disks, 256, new Random(1));
        assertEquals(List.of(4032L, 968L, 0L), List.of(Math.max(one.amount("gold"), two.amount("gold")), Math.min(one.amount("gold"), two.amount("gold")), cell.amount("gold")));
        big.set("gold", 100_000);
        tidyUp(disks, 256, new Random(1));
        assertEquals(List.of(4032L, 4032L, 4096L * 8 - 256), List.of(one.amount("gold"), two.amount("gold"), cell.amount("gold")));
    }

    /** Neither the priority of the drives nor a disk that takes more than it needs to keeps anything out. */
    @Test void theSmallAndTheParticularFirst() {
        Disk<String> gold = cannon(-5, "gold"::equals), cell = partitioned(1, 5, "gold"::equals);
        cell.set("gold", 3000);
        tidyUp(List.of(cell, gold), 256, new Random(1));
        assertEquals(3000, gold.amount("gold"));
        Disk<String> both = partitioned(1, 0, kind -> true), one = partitioned(1, 0, "little"::equals), big = disk(64);
        big.set("little", 1000);
        big.set("much", 8000);
        tidyUp(List.of(big, both, one), 256, new Random(1));
        assertEquals(List.of(8000L, 1000L), List.of(both.amount("much"), one.amount("little")));
    }

    /** Only the bulk cell gives back, and only to a partitioned disk. The other one makes its things from nothing. */
    @Test void theBulkCellFillsPartitionedDisks() {
        for (boolean gives : new boolean[] {true, false}) {
            Disk<String> bulk = Disk.bottomless(0, gives, "gold"::equals), gun = cannon(0, "gold"::equals), big = disk(64);
            bulk.set("gold", 1_000_000);
            big.set("gold", 1000);
            var disks = List.of(big, bulk, gun);
            tidyUp(disks, 256, new Random(1));
            assertEquals(gives ? 4032 : 1000, gun.amount("gold"));
            assertEquals(gives ? 1_001_000 - 4032 : 0, bulk.amount("gold"));
            assertEquals(0, big.amount("gold"));
            big.set("gold", 5000);
            tidyUp(disks, 256, new Random(1));
            assertEquals(4032, gun.amount("gold"));
            assertEquals(0, big.amount("gold"));
        }
    }

    @Test void bulkCellsKeepWhatTheyHave() {
        Disk<String> one = Disk.bottomless(0, true, "gold"::equals), two = Disk.bottomless(0, true, "gold"::equals), other = Disk.bottomless(0, true, "iron"::equals), big = disk(64);
        one.set("gold", 5);
        two.set("gold", 1000);
        other.set("gold", 1000);
        assertEquals(List.of(), Plan.of(List.of(one, two, other, big)).pending());
        big.set("gold", 10);
        assertEquals(List.of(new Move<>("gold", big, one, 10)), Plan.of(List.of(one, two, other, big)).pending());
    }

    /** All that fits goes in whole, and the big one gets the rest of the space. Its last tenth is not worth the trouble. */
    @Test void aBigPileDoesNotKeepOutTheOthersOnItsList() {
        Disk<Integer> ores = partitioned(64, 0, kind -> kind < 20), big = disk(16384);
        big.set(0, 5_000_000);
        big.set(1, 5_000_001);
        for (int i = 2; i < 30; i++) big.set(i, 5000 + i);
        var disks = List.of(big, ores);
        tidyUp(disks, 2048, new Random(1));
        for (int i = 2; i < 20; i++) assertEquals(5000 + i, ores.amount(i));
        for (int i = 20; i < 30; i++) assertEquals(5000 + i, big.amount(i));
        assertTrue(ores.amount(0) > 0 && ores.amount(1) == 0 && ores.usedBytes() >= ores.size.bytes() * 9 / 10);
        // The other one is the smaller one now. That is no reason to put it in its place.
        big.set(0, big.amount(0) + 1000);
        assertEquals(List.of(), Plan.of(disks).pending());
    }

    @Test void evenInAFullNetworkTheCannonIsFilled() {
        Disk<Integer> gun = cannon(0, kind -> kind == 0), one = disk(1), two = disk(1);
        for (int i = 0; i < 63; i++) {
            one.set(i, 60);
            two.set(i + (i < 10 ? 0 : 100), 60);
        }
        var disks = List.of(one, two, gun);
        tidyUp(disks, 256, new Random(1));
        assertEquals(120, gun.amount(0));
    }

    @Test void moreThanTheBiggestDiskHolds() {
        Disk<String> one = disk(64), two = disk(64), small = disk(16);
        one.set("stone", 400_000);
        two.set("stone", 400_000);
        small.set("stone", 100);
        small.set("dirt", 50_000);
        tidyUp(List.of(small, one, two), 2048, new Random(1));
        assertEquals(0, small.amount("stone"));
        // Taking some out here and there does not set it off again.
        one.set("stone", 380_000);
        two.set("stone", 390_000);
        assertEquals(List.of(), Plan.of(List.of(small, one, two)).pending());
    }

    /** As AE2 does it: by priority, first where there is some already, then wherever there is space. DISKs do not say that they have some. */
    private static void store(List<Disk<Integer>> disks, int kind, long amount) {
        for (int priority = 1; priority >= 0; priority--) for (boolean there : new boolean[] {true, false}) for (var disk : disks) {
            if (disk.priority != priority || (disk.amount(kind) > 0 && !disk.isForAnyKinds()) != there || !disk.takes(kind)) continue;
            long part = Math.min(amount, disk.room(kind));
            if (part > 0) disk.set(kind, disk.amount(kind) + part);
            amount -= Math.max(part, 0);
        }
    }

    private static void take(List<Disk<Integer>> disks, int kind, long amount) {
        for (var disk : disks) {
            long part = Math.min(amount, disk.amount(kind));
            disk.set(kind, disk.amount(kind) - part);
            amount -= part;
        }
    }

    /** Farms keep bringing in, crafting keeps taking out. That must not have it shuffling things around for no reason. */
    @Test void aBusyNetworkIsLeftInPeace() { busy(180, 256, 4, () -> List.of(disk(256), disk(1024), disk(1024), disk(1024), disk(16384))); }

    /** Those with too many kinds for the disks they have. */
    @Test void soIsOneWithDisksForAnyKinds() { busy(400, 2048, 4, () -> List.of(anyKinds(16384), disk(1024), disk(1024), disk(16384), anyKinds(65536))); }

    /** These have kinds to spare, but not the space. So they always get some of what belongs onto the others, as much as they have kept free. */
    @Test void orWithTooMuchForTheOthers() { busy(100, 2048, 2, () -> List.of(disk(1024), disk(1024), anyKinds(65536), anyKinds(65536))); }

    /** Some are for a list of kinds, too small for all that is on it, and there is a cannon that shoots now and then. */
    @Test void soAreThePartitionedOnes() {
        busy(180, 256, 2, () -> List.of(partitioned(256, 0, kind -> kind < 40), cannon(0, kind -> kind == 5), partitioned(64, 1, kind -> kind > 150), disk(1024), disk(1024), disk(16384)));
    }

    private static void busy(int kinds, long most, int part, Supplier<List<Disk<Integer>>> network) {
        each(0, 20, seed -> {
            var random = new Random(seed);
            var disks = network.get();
            for (int kind = 0; kind < kinds; kind++) store(disks, kind, 1 + (long) (3_000_000 * Math.pow(random.nextDouble(), 8)));
            long first = tidyUp(disks, most, random).moved, came = 0, moved = 0;
            int withDisks = 0, sparingUntil = 600;
            Plan<Integer> plan = null;
            for (int second = 0; second < 5000; second++) {
                for (int i = 0; i < 10; i++) {
                    int kind = random.nextInt(kinds), amount = 1 + random.nextInt(2000);
                    // As much out as in, a bit more in the first half.
                    if (random.nextInt(100) < (second < 2500 ? 60 : 50)) {
                        store(disks, kind, amount);
                        came += amount;
                    } else take(disks, kind, amount);
                }
                boolean disksToo = false;
                for (int tick = 0; tick < 20; tick++) {
                    boolean spare = second < sparingUntil;
                    var moves = plan == null ? List.<Move<Integer>>of() : plan.next(most, spare);
                    if (moves.isEmpty()) {
                        if (plan != null && !plan.isWaiting()) spare = (sparingUntil = second + 600) > second; // As the real one does.
                        moves = (plan = Plan.of(disks)).next(most, spare);
                    }
                    if (moves.isEmpty()) break;
                    Disk.apply(moves);
                    moved += moves.stream().mapToLong(Move::amount).sum();
                    disksToo |= moves.stream().anyMatch(m -> m.from().isForAnyKinds() || m.to().isForAnyKinds());
                }
                if (disksToo) withDisks++;
            }
            if (seed < 5) System.out.printf("Busy network %d: %d to begin with, then %d for %d that came in, in %d of 5000 seconds with disks for any kinds%n", seed, first, moved, came, withDisks);
            assertTrue(moved < came / part, moved + " moved for " + came);
            assertTrue(withDisks < 5000 / 10, withDisks + " times with disks for any kinds");
        });
    }
}
