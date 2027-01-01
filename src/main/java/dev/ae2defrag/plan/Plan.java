package dev.ae2defrag.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Where everything should go, for disks that hold the same type of thing (all items, or all fluids).
 * The partitioned ones come first, the small ones before the big ones, and are filled up: someone has asked for it. What they have no space for goes to the bottomless
 * ones, and the rest onto the others, the big piles onto the big ones.
 * Stick to one plan until it is done: made anew halfway through, it may well change its mind.
 * It has to be content with its own result, though, or the work would never end. Two things see to that. What is on a disk
 * already counts double against what wants to take its place, so whoever did not get in will not get in next time. And a plan
 * for which there is not enough space, some of it having to stay where it is, only counts if it leaves less in pieces. It may
 * take a few of those, one after the other, and so it may when there is more of something than any disk holds.
 */
public final class Plan<K> {
    private static final int TRIES = 5;

    /** All that can be full, and the two sorts of them. */
    private final List<Disk<K>> disks = new ArrayList<>(), partitioned = new ArrayList<>(), ordinary = new ArrayList<>();
    private final List<Disk<K>> bottomless = new ArrayList<>();
    /** For partitioned disks: what they take of all there is. Asking every one of them about everything over and over takes too long. */
    private final Map<Disk<K>, Set<K>> lists;
    private final Map<Disk<K>, Load> loads = new IdentityHashMap<>();
    private final Map<K, Long> totals = new LinkedHashMap<>();
    /** What has no place yet. */
    private final Map<K, Long> rest;
    /** The ordinary disk that has most of it, if there is one. */
    private final Map<K, Disk<K>> homes = new HashMap<>();
    /** What goes onto which disk, and how much of it. Several disks when partitioned ones get their share, or when it is too much for any single one. */
    private final Map<K, Map<Disk<K>, Long>> goals = new LinkedHashMap<>();
    private final Set<K> homeless = new LinkedHashSet<>();
    private boolean tight;
    /** What still has to move, in the order of {@link #next}. Putting that together takes long with many disks, so it serves for many steps. */
    private List<Move<K>> queue = new LinkedList<>();
    /** Whether disks for any kinds are to be left alone for now, and whether that is why there was nothing to do. */
    private boolean sparing, waiting;

    private static final class Load {
        /** Those with a lower one are filled from those with a higher one. */
        int rank = Integer.MAX_VALUE;
        int kinds;
        long sum;
        /** All that is at home here and has no place yet. Rounded up as one, like the disk does: by kind it would come to more. */
        int homeKinds;
        long homeSum;
        /** How full it may get. A tenth stays free for what comes in later, unless what is at home here needs it. */
        long limit;
    }

    public static <K> Plan<K> of(Collection<Disk<K>> all) {
        var disks = forAnyKindsAsOne(all);
        var staying = new LinkedHashSet<K>();
        var lists = new IdentityHashMap<Disk<K>, Set<K>>();
        for (var disk : disks) if (disk.partitioned) {
            var list = new HashSet<K>();
            for (var other : disks) for (var kind : other.stored().keySet()) if (disk.takes(kind)) list.add(kind);
            lists.put(disk, list);
        }
        for (int tries = 1; ; tries++) {
            var plan = new Plan<>(disks, lists, staying);
            if (!plan.homeless.isEmpty()) {
                // With many disks a try takes long. So in the end all stays where it is, except what can be put together.
                staying.addAll(tries < TRIES ? plan.homeless : plan.totals.keySet());
                continue;
            }
            if (staying.isEmpty()) return plan;
            plan.tight = true;
            for (var kind : staying) plan.unite(kind);
            if (plan.isBetter()) return plan;
            if (staying.addAll(plan.totals.keySet())) continue;
            plan.changeNothing();
            return plan;
        }
    }

    /** AE2 puts what comes in onto the first disk for any kinds, no matter where the rest of it is. To have every kind on just one of them would never end. */
    static <K> List<Disk<K>> forAnyKindsAsOne(Collection<Disk<K>> all) {
        var disks = new ArrayList<Disk<K>>();
        var forAnyKinds = new LinkedHashMap<Integer, List<Disk<K>>>();
        for (var disk : all) {
            if (disk.isForAnyKinds() && !disk.partitioned) forAnyKinds.computeIfAbsent(disk.priority, priority -> new ArrayList<>()).add(disk);
            else disks.add(disk);
        }
        for (var several : forAnyKinds.values()) disks.add(several.size() == 1 ? several.get(0) : Disk.asOne(several));
        return disks;
    }

    private Plan(Collection<Disk<K>> all, Map<Disk<K>, Set<K>> lists, Set<K> staying) {
        this.lists = lists;
        for (var disk : all) (disk.isBottomless() ? bottomless : disk.partitioned ? partitioned : ordinary).add(disk);
        partitioned.sort(Comparator.comparingLong(d -> d.size.capacity()));
        ordinary.sort(Plan.<K>byPriority().thenComparing(Disk::isForAnyKinds).thenComparingLong(d -> -d.size.capacity()));
        disks.addAll(partitioned);
        disks.addAll(ordinary);
        for (var disk : disks) loads.put(disk, new Load());
        for (var disk : all) disk.stored().forEach((kind, amount) -> totals.merge(kind, amount, Long::sum));
        for (var disk : ordinary) for (var kind : disk.stored().keySet()) homes.merge(kind, disk, (a, b) -> b.amount(kind) > a.amount(kind) ? b : a);
        rest = new HashMap<>(totals);
        for (var kind : staying) for (var disk : all) if (disk.amount(kind) > 0) put(kind, disk, disk.amount(kind));

        var open = new LinkedHashSet<>(totals.keySet());
        open.removeAll(staying);
        for (int i = 0, end; i < partitioned.size(); i = end) {
            for (end = i + 1; end < partitioned.size() && partitioned.get(end).size.capacity() == partitioned.get(i).size.capacity(); ) end++;
            for (var disk : partitioned.subList(i, end)) loads.get(disk).rank = i;
            fillUp(partitioned.subList(i, end), open);
        }
        if (!staying.isEmpty()) for (var disk : partitioned) for (var kind : lists.get(disk)) if (staying.contains(kind)) topUp(disk, kind);
        if (!bottomless.isEmpty()) for (var kind : open) swallow(kind);
        open.removeIf(kind -> rest.get(kind) == 0);

        var tooMuch = open.stream().filter(kind -> !fitsAlone(homes.get(kind), kind) && ordinary.stream().noneMatch(d -> fitsAlone(d, kind)))
                .sorted(Comparator.comparingLong(kind -> -rest.get(kind))).toList();
        var others = new IdentityHashMap<Disk<K>, Long>();
        if (!tooMuch.isEmpty()) for (var disk : ordinary) others.put(disk, disk.sum() - tooMuch.stream().mapToLong(disk::amount).sum());
        for (var kind : tooMuch) {
            open.remove(kind);
            split(kind, others);
        }

        for (var kind : open) if (homes.containsKey(kind)) {
            var load = loads.get(homes.get(kind));
            load.homeKinds++;
            load.homeSum += rest.get(kind);
        }
        for (var disk : ordinary) {
            long wanted = wanted(disk), tidy = disk.size.bytes() * 9 / 10;
            loads.get(disk).limit = wanted > disk.size.bytes() ? tidy : Math.max(tidy, wanted);
        }
        for (int i = 0, end; i < ordinary.size(); i = end) {
            for (end = i + 1; end < ordinary.size() && alike(ordinary.get(i), ordinary.get(end)); ) end++;
            fill(ordinary.subList(i, end), open);
        }
        homeless.addAll(open);
    }

    private static <K> Comparator<Disk<K>> byPriority() { return (a, b) -> Integer.compare(b.priority, a.priority); }

    private static boolean alike(Disk<?> a, Disk<?> b) {
        return a.priority == b.priority && a.isForAnyKinds() == b.isForAnyKinds() && a.size.capacity() == b.size.capacity();
    }

    /**
     * Partitioned disks, all of one size. The small piles go in whole, or a single big one would keep them all out. What is too much for
     * that gets the space that is left, and goes on from there with the rest of it.
     */
    private void fillUp(List<Disk<K>> group, Set<K> open) {
        record Candidate<K>(K kind, Disk<K> home, long weight) {}
        var candidates = new ArrayList<Candidate<K>>();
        var takers = new LinkedHashMap<K, List<Disk<K>>>();
        for (var disk : group) for (var kind : lists.get(disk)) if (open.contains(kind) && rest.get(kind) > 0) takers.computeIfAbsent(kind, k -> new ArrayList<>()).add(disk);
        for (var kind : takers.keySet()) {
            var home = takers.get(kind).stream().max(Comparator.comparingLong(d -> d.amount(kind))).orElseThrow();
            // Nearly all of it. A big pile that only got what space was left must not count as one of those that are here.
            boolean athome = home.amount(kind) >= rest.get(kind) - rest.get(kind) / 10;
            candidates.add(new Candidate<>(kind, athome ? home : null, rest.get(kind) * (athome ? 1 : 2)));
        }
        candidates.sort(Comparator.<Candidate<K>>comparingLong(Candidate::weight).thenComparing(c -> c.home == null));
        var tooBig = new ArrayList<Candidate<K>>();
        for (var candidate : candidates) {
            var kind = candidate.kind;
            var disk = candidate.home != null && fits(candidate.home, kind, candidate.home.size.bytes()) ? candidate.home
                    : takers.get(kind).stream().filter(d -> fits(d, kind, d.size.bytes())).min(Comparator.<Disk<K>>comparingLong(this::wanted).thenComparingInt(d -> lists.get(d).size())).orElse(null);
            if (disk == null) tooBig.add(candidate);
            else put(kind, disk, rest.get(kind));
        }
        for (var disk : group) {
            // Whatever has most of this space already keeps it. Two that are about equal would take turns otherwise.
            for (var candidate : tooBig.stream().filter(c -> takes(disk, c.kind)).sorted(Comparator.comparingLong(c -> -disk.amount(c.kind))).toList()) {
                long part = share(disk, candidate.kind, disk.amount(candidate.kind));
                if (part > 0) put(candidate.kind, disk, part);
            }
        }
    }

    /** How much of a big pile goes onto a partitioned disk. All it holds if there is nothing else on it. If there is, some space stays free, or every bit that comes in would have to push out some of the pile. */
    private long share(Disk<K> disk, K kind, long there) {
        var load = loads.get(disk);
        long room = Disk.room(disk.size, load.kinds + 1, load.sum), most = Math.min(rest.get(kind), disk.size.perKind()), tenth = disk.size.capacity() / 10;
        if (load.kinds == 0 || most <= room - tenth / 2) return Math.min(room, most);
        if (there <= room && there >= room - tenth) return Math.min(there, most);
        return room < tenth ? 0 : room - tenth / 2;
    }

    /** Fills a partitioned disk further with something that stays where it is otherwise. */
    private void topUp(Disk<K> disk, K kind) {
        var goal = goals.get(kind);
        var load = loads.get(disk);
        long there = goal.getOrDefault(disk, 0L), elsewhere = 0;
        for (var other : goal.keySet()) if (rank(other) > load.rank) elsewhere += goal.get(other);
        if (elsewhere == 0) return;
        if (there > 0) {
            load.kinds--;
            load.sum -= there;
        }
        rest.put(kind, there + elsewhere);
        long part = Math.max(there, share(disk, kind, there)), more = part - there;
        rest.put(kind, 0L);
        if (there > 0) {
            load.kinds++;
            load.sum += there;
        }
        if (more <= 0) return;
        // The little pieces first, that gives back the space of a kind. Those that never fill up last.
        for (var other : List.copyOf(goal.keySet()).stream().filter(d -> rank(d) > load.rank)
                .sorted(Comparator.<Disk<K>, Boolean>comparing(Disk::isBottomless).thenComparingLong(goal::get)).toList()) {
            long less = Math.min(more, goal.get(other));
            put(kind, other, -less);
            put(kind, disk, less);
            more -= less;
        }
        rest.put(kind, 0L);
    }

    /** What the bottomless disks have already stays there, and the first that takes it gets all the rest. */
    private void swallow(K kind) {
        for (var disk : bottomless) if (disk.amount(kind) > 0) put(kind, disk, Math.min(disk.amount(kind), rest.get(kind)));
        if (rest.get(kind) > 0) bottomless.stream().filter(d -> d.takes(kind)).findFirst().ifPresent(d -> put(kind, d, rest.get(kind)));
    }

    /** Chooses what goes onto these disks, all of one size, and takes it out of {@code open}. */
    private void fill(List<Disk<K>> group, Set<K> open) {
        record Candidate<K>(K kind, boolean athome, long weight) {}
        var candidates = new ArrayList<Candidate<K>>();
        for (var kind : open) {
            if (group.stream().noneMatch(d -> takes(d, kind))) continue;
            var home = homes.get(kind);
            boolean athome = home != null && group.contains(home) && takes(home, kind);
            candidates.add(new Candidate<>(kind, athome, rest.get(kind) * (athome ? 2 : 1)));
        }
        candidates.sort(Comparator.<Candidate<K>>comparingLong(Candidate::weight).reversed().thenComparing(c -> !c.athome));
        for (var candidate : candidates) {
            var kind = candidate.kind;
            var home = homes.get(kind);
            var disk = candidate.athome && fits(home, kind, loads.get(home).limit) ? home
                    : group.stream().filter(d -> fits(d, kind, loads.get(d).limit)).min(Comparator.comparingLong(this::wanted)).orElse(null);
            if (disk == null) continue;
            if (home != null) {
                loads.get(home).homeKinds--;
                loads.get(home).homeSum -= rest.get(kind);
            }
            put(kind, disk, rest.get(kind));
            open.remove(kind);
        }
    }

    private long wanted(Disk<K> disk) {
        var load = loads.get(disk);
        return disk.size.bytesFor(load.kinds + load.homeKinds, load.sum + load.homeSum);
    }

    /** Has all of it on one of the disks it is on now, if there is any space left there. Partitioned ones keep what they have. */
    private void unite(K kind) {
        var pieces = goals.get(kind).entrySet().stream().filter(e -> isLoose(e.getKey(), kind)).sorted(Comparator.comparingLong(e -> -e.getValue())).map(Map.Entry::getKey).toList();
        if (pieces.size() < 2) return;
        var goal = goals.get(kind);
        long sum = pieces.stream().mapToLong(goal::get).sum();
        for (var disk : pieces) {
            var load = loads.get(disk);
            if (!takes(disk, kind) || sum > disk.size.perKind() || disk.size.bytesFor(load.kinds, load.sum + sum - goal.get(disk)) > disk.size.bytes()) continue;
            for (var other : pieces) if (other != disk) {
                long part = goal.get(other);
                put(kind, other, -part);
                put(kind, disk, part);
            }
            return;
        }
        homeless.add(kind);
    }

    /** On an ordinary disk, or on a partitioned one that is not meant for it. */
    private boolean isLoose(Disk<K> disk, K kind) { return !disk.isBottomless() && !(disk.partitioned && takes(disk, kind)); }

    /** More than the biggest disk holds: fill up one after the other. */
    private void split(K kind, Map<Disk<K>, Long> others) {
        var order = new ArrayList<>(ordinary);
        order.removeIf(d -> !takes(d, kind));
        // Those first that are nearly its own already.
        order.sort(Plan.<K>byPriority().thenComparing(Disk::isForAnyKinds).thenComparingLong(d -> -d.size.capacity()).thenComparing(d -> d.amount(kind) == 0)
                .thenComparingLong(d -> others.get(d) - d.amount(kind)));
        for (var disk : order) {
            var load = loads.get(disk);
            long part = Math.min(rest.get(kind), Math.min(disk.size.perKind(), Disk.room(disk.size, load.kinds + 1, load.sum)));
            if (part > 0) put(kind, disk, part);
        }
        if (rest.get(kind) > 0) homeless.add(kind);
    }

    /** So much more of it goes there, or less. */
    private void put(K kind, Disk<K> disk, long amount) {
        if (amount == 0) return;
        var goal = goals.computeIfAbsent(kind, k -> new LinkedHashMap<>());
        long before = goal.getOrDefault(disk, 0L), after = before + amount;
        if (after > 0) goal.put(disk, after);
        else goal.remove(disk);
        rest.merge(kind, -amount, Long::sum);
        var load = loads.get(disk);
        if (load == null) return; // It never fills up.
        load.kinds += (after > 0 ? 1 : 0) - (before > 0 ? 1 : 0);
        load.sum += amount;
    }

    private int rank(Disk<K> disk) { return disk.isBottomless() ? Integer.MAX_VALUE : loads.get(disk).rank; }

    private boolean takes(Disk<K> disk, K kind) { return disk.partitioned ? lists.get(disk).contains(kind) : disk.takes(kind); }

    private boolean fitsAlone(Disk<K> disk, K kind) {
        return disk != null && rest.get(kind) <= Math.min(disk.size.perKind(), Disk.room(disk.size, 1, 0)) && takes(disk, kind);
    }

    /** The first one on a disk may have all of it. */
    private boolean fits(Disk<K> disk, K kind, long limit) {
        var load = loads.get(disk);
        long amount = rest.get(kind);
        return takes(disk, kind) && amount <= disk.size.perKind() && load.kinds < disk.size.kinds()
                && disk.size.bytesFor(load.kinds + 1, load.sum + amount) <= (load.kinds == 0 ? disk.size.bytes() : limit);
    }

    /** Whether it is worth the trouble when there is not enough space to do it right: more onto the partitioned disks, or less in pieces. */
    private boolean isBetter() {
        long filled = 0, pieces = 0;
        for (var disk : disks) for (var pile : disk.stored().entrySet()) {
            if (isLoose(disk, pile.getKey())) pieces++;
            else filled += pile.getValue();
        }
        for (var goal : goals.entrySet()) for (var pile : goal.getValue().entrySet()) {
            if (pile.getKey().isBottomless()) continue;
            if (isLoose(pile.getKey(), goal.getKey())) pieces--;
            else filled -= pile.getValue();
        }
        return filled < 0 || filled == 0 && pieces > 0;
    }

    private void changeNothing() {
        goals.clear();
        for (var disk : disks) disk.stored().forEach((kind, amount) -> goals.computeIfAbsent(kind, k -> new LinkedHashMap<>()).put(disk, amount));
        for (var disk : bottomless) disk.stored().forEach((kind, amount) -> goals.computeIfAbsent(kind, k -> new LinkedHashMap<>()).put(disk, amount));
    }

    /** What is in pieces and has to stay so, because no disk has the space for all of it. */
    public Set<K> homeless() { return Collections.unmodifiableSet(homeless); }

    /** The disks are too full for putting things where they belong. It still puts together what it can. */
    public boolean isTight() { return tight; }

    /** All that still has to move, from what is on the disks now. */
    public List<Move<K>> pending() {
        var pending = new ArrayList<Move<K>>();
        var spare = new IdentityHashMap<Disk<K>, Long>();
        for (var disk : disks) spare.put(disk, Disk.room(disk.size, loads.get(disk).kinds, loads.get(disk).sum));
        var all = new ArrayList<>(disks);
        all.addAll(bottomless);
        for (var disk : all) disk.stored().forEach((kind, amount) -> {
            var to = only(kind);
            if (to != null && to != disk && (!disk.isBottomless() || to.partitioned) && (!to.isBottomless() || to.takes(kind))) pending.add(new Move<>(kind, disk, to, amount));
        });
        goals.forEach((kind, goal) -> {
            if (goal.size() == 1) return;
            var missing = new LinkedHashMap<Disk<K>, Long>();
            goal.forEach((disk, amount) -> { if (amount > disk.amount(kind)) missing.put(disk, amount - disk.amount(kind)); });
            if (missing.isEmpty()) return;
            for (boolean outside : new boolean[] {true, false}) for (var disk : all) {
                long surplus = disk.amount(kind) - goal.getOrDefault(disk, 0L);
                if (goal.containsKey(disk) == outside || surplus <= 0) continue;
                // Partitioned disks get theirs in any case.
                surplus = give(kind, disk, surplus, missing, true, pending);
                if (disk.isBottomless()) continue;
                // How it is spread over its own disks changes all the time. Leave it unless it is in the way of others.
                if (!outside && surplus <= spare.get(disk)) spare.merge(disk, -surplus, Long::sum);
                else give(kind, disk, surplus, missing, false, pending);
            }
        });
        return pending;
    }

    private long give(K kind, Disk<K> from, long surplus, Map<Disk<K>, Long> missing, boolean onlyUp, List<Move<K>> pending) {
        for (var hole : missing.entrySet()) {
            long part = Math.min(surplus, hole.getValue());
            if (part <= 0 || onlyUp && rank(hole.getKey()) >= rank(from) || hole.getKey().isBottomless() && !hole.getKey().takes(kind)) continue;
            pending.add(new Move<>(kind, from, hole.getKey(), part));
            hole.setValue(hole.getValue() - part);
            surplus -= part;
        }
        return surplus;
    }

    /**
     * What to do next, all of it within one tick. Empty when there is nothing to do, or nothing that can be done.
     * Mostly a single move of no more than {@code most}. When the disks are too full for that it is an exchange, kept as
     * small as it can be, which may well be more than {@code most}: save up for it.
     *
     * @param spare leaves disks for any kinds alone. If that is all there is to do, it is empty too, and {@link #isWaiting}.
     */
    public List<Move<K>> next(long most, boolean spare) {
        sparing = spare;
        waiting = false;
        return betweenParts(next(most));
    }

    private List<Move<K>> next(long most) {
        var move = first(most);
        if (move == null) {
            queue = queue();
            move = first(most);
        }
        if (move != null) {
            // Once the first piece of a kind is there, the others come before all else. That is another order.
            if (!move.to().isBottomless() && move.to().amount(move.kind()) == 0) queue.clear();
            return List.of(move);
        }
        waiting = queue.stream().anyMatch(this::isSpared);
        if (waiting) return List.of();
        var pending = List.copyOf(queue);
        // Without a single free kind left nothing can be in two places, so there is no moving bit by bit.
        boolean outOfKinds = disks.stream().allMatch(Disk::isOutOfKinds);
        var exchange = Exchange.smallest(outOfKinds ? pending.stream().filter(m -> m.to().amount(m.kind()) > 0).toList() : pending, most);
        if (!exchange.isEmpty()) return exchange;
        // Stuck. Putting two pieces together, even in the wrong place, gives back the space of a kind.
        var byKind = new HashMap<K, List<Move<K>>>();
        for (var each : pending) byKind.computeIfAbsent(each.kind(), k -> new ArrayList<>()).add(each);
        for (var piece : pending) for (var other : byKind.get(piece.kind())) {
            if (piece.from() == other.from() || piece.from().isBottomless() || other.from().isBottomless() || !other.from().takes(piece.kind())) continue;
            if (other.from().room(piece.kind()) >= piece.amount()) return List.of(atMost(new Move<>(piece.kind(), piece.from(), other.from(), piece.amount()), most));
        }
        return List.of();
    }

    /** The same for the real disks, where several have been taken for one. */
    private List<Move<K>> betweenParts(List<Move<K>> moves) {
        if (moves.stream().allMatch(move -> move.from().parts().size() == 1 && move.to().parts().size() == 1)) return moves;
        record Pile<K>(Disk<K> disk, K kind) {}
        var taken = new HashMap<Pile<K>, Long>();
        var room = new IdentityHashMap<Disk<K>, Long>();
        var out = new ArrayList<Move<K>>();
        for (var move : moves) {
            long left = move.amount();
            for (var from : move.from().parts()) {
                long part = Math.min(left, from.amount(move.kind()) - taken.getOrDefault(new Pile<>(from, move.kind()), 0L));
                if (part <= 0) continue;
                taken.merge(new Pile<>(from, move.kind()), part, Long::sum);
                room.merge(from, part, Long::sum);
                out.add(new Move<>(move.kind(), from, move.to(), part));
                left -= part;
            }
        }
        var in = new ArrayList<Move<K>>();
        for (var move : out) {
            var kind = move.kind();
            if (move.to().parts().size() == 1) {
                in.add(move);
                continue;
            }
            long left = move.amount();
            for (var to : move.to().parts().stream().filter(d -> d.takes(kind)).sorted(Comparator.<Disk<K>, Boolean>comparing(d -> d.amount(kind) == 0)
                    .thenComparingLong(d -> -d.room(kind))).toList()) {
                long part = Math.min(left, to.room(kind) + room.getOrDefault(to, 0L));
                if (part <= 0) continue;
                room.merge(to, -part, Long::sum);
                in.add(new Move<>(kind, move.from(), to, part));
                left -= part;
            }
            if (left > 0) return List.of(); // Only if they do not all take the same.
        }
        return in;
    }

    /** How much of it will be there once all is done. */
    public long target(Move<K> move) {
        var goal = goals.get(move.kind());
        if (goal != null && goal.size() > 1) return goal.getOrDefault(move.to(), 0L);
        return Stream.concat(disks.stream(), bottomless.stream()).mapToLong(d -> d.amount(move.kind())).sum();
    }

    /** What there will be most of on ordinary disks once all is done. */
    public Optional<K> biggest(Predicate<K> allowed) {
        var amounts = new HashMap<K, Long>();
        goals.forEach((kind, goal) -> goal.forEach((disk, amount) -> { if (!disk.partitioned && !disk.isBottomless()) amounts.merge(kind, amount, Long::sum); }));
        return amounts.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).map(Map.Entry::getKey).filter(allowed).findFirst();
    }

    /** There is more to do, but not before it may use the disks for any kinds again. */
    public boolean isWaiting() { return waiting; }

    private boolean isSpared(Move<K> move) { return sparing && (move.from().isForAnyKinds() || move.to().isForAnyKinds()); }

    private List<Move<K>> queue() {
        record Waiting<K>(Move<K> move, int rank) {}
        var waiting = new ArrayList<Waiting<K>>();
        // Together again first, then within a drive, then the little ones: they give back the space of a whole kind.
        for (var move : pending()) waiting.add(new Waiting<>(move, (move.to().amount(move.kind()) > 0 ? 0 : 2) + (move.from().drive == move.to().drive ? 0 : 1)));
        waiting.sort(Comparator.<Waiting<K>>comparingInt(Waiting::rank).thenComparingLong(w -> w.move.amount()));
        var queue = new LinkedList<Move<K>>();
        for (var each : waiting) queue.add(each.move);
        return queue;
    }

    /** The first in the queue that can go now, preferably all of it at once. */
    private Move<K> first(long most) {
        for (var all = queue.iterator(); all.hasNext(); ) {
            var move = now(all.next());
            if (move.amount() <= 0) all.remove();
            else if (!isSpared(move) && move.to().room(move.kind()) >= move.amount()) return atMost(move, most);
        }
        for (var old : queue) {
            var move = now(old);
            if (!isSpared(move) && move.to().amount(move.kind()) > 0 && move.to().room(move.kind()) >= most) return atMost(move, most);
        }
        return null;
    }

    /** The same move with what is on the disks by now. Farms and crafting do not wait. */
    private Move<K> now(Move<K> move) {
        long here = move.from().amount(move.kind());
        var goal = goals.get(move.kind());
        if (goal.size() > 1) here = Math.min(here - goal.getOrDefault(move.from(), 0L), goal.get(move.to()) - move.to().amount(move.kind()));
        return here == move.amount() ? move : new Move<>(move.kind(), move.from(), move.to(), here);
    }

    /** Where all of it goes, unless it goes to several disks or is new since the plan was made. */
    private Disk<K> only(K kind) {
        var goal = goals.get(kind);
        return goal == null || goal.size() != 1 ? null : goal.keySet().iterator().next();
    }

    private static <K> Move<K> atMost(Move<K> move, long most) {
        return move.amount() <= most ? move : new Move<>(move.kind(), move.from(), move.to(), most);
    }
}
