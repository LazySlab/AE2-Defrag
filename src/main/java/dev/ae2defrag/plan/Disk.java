package dev.ae2defrag.plan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** A disk as the planner sees it: how much it can hold, and what is on it right now. Counts bytes the way AE2's BasicCellInventory does. */
public final class Disk<K> {
    /** @param perKind the most it takes of one kind, which is what an equal distribution card limits */
    public record Size(long bytes, long bytesPerKind, int kinds, int perByte, long perKind) {
        /** One that does not care how many kinds there are. A byte is a thing, as with the DISKs of AE2 Things. */
        public static Size ofAnyKinds(long bytes) { return new Size(bytes, 0, Integer.MAX_VALUE, 1, Long.MAX_VALUE); }
        public long capacity() { return bytes * perByte; }
        long bytesFor(int kinds, long amount) { return kinds * bytesPerKind + ceilDiv(amount, perByte); }
    }

    /** Rounded up. Java has this of its own only since 18, and Minecraft 1.20.1 runs on 17. */
    public static long ceilDiv(long amount, long by) { return -Math.floorDiv(-amount, by); }

    public final Size size;
    public final int drive;
    public final int priority;
    /** Set up for a list of its own. A list of what to keep out does not count. */
    public final boolean partitioned;
    /** For one that never fills up: whether partitioned disks may be filled from it. If not, what is on it is not known. */
    final boolean gives;
    private final Predicate<K> takes;
    private final Map<K, Long> stored = new LinkedHashMap<>();
    private long sum;
    /** Those it stands for, and the one that stands for it, see {@link #asOne}. */
    private List<Disk<K>> parts = List.of(this);
    private Disk<K> whole;

    public Disk(Size size, int drive, int priority, boolean partitioned, Predicate<K> takes) { this(size, drive, priority, partitioned, true, takes); }

    private Disk(Size size, int drive, int priority, boolean partitioned, boolean gives, Predicate<K> takes) {
        this.size = size;
        this.drive = drive;
        this.priority = priority;
        this.partitioned = partitioned;
        this.gives = gives;
        this.takes = takes;
    }

    /**
     * One that never fills up. Things go in, and only partitioned disks get some of it back.
     * @param gives false for one that makes its things from nothing: whatever came out of it would be too much
     */
    public static <K> Disk<K> bottomless(int drive, boolean gives, Predicate<K> takes) {
        return new Disk<>(null, drive, 0, false, gives, takes);
    }

    /** Several disks for any kinds are as good as a single big one: a kind that is on two of them takes no more space for it. Good until this is done again with the same disks. */
    static <K> Disk<K> asOne(List<Disk<K>> parts) {
        var whole = new Disk<K>(Size.ofAnyKinds(parts.stream().mapToLong(part -> part.size.bytes).sum()), parts.get(0).drive, parts.get(0).priority, false,
                kind -> parts.stream().anyMatch(part -> part.takes(kind)));
        whole.parts = List.copyOf(parts);
        for (var part : parts) {
            part.whole = whole;
            part.stored.forEach((kind, amount) -> whole.set(kind, whole.amount(kind) + amount));
        }
        return whole;
    }

    List<Disk<K>> parts() { return parts; }

    public boolean isBottomless() { return size == null; }
    /** Kinds are what the others run out of. So this one is for what they have no space for. */
    public boolean isForAnyKinds() { return size != null && size.kinds == Integer.MAX_VALUE; }
    public boolean takes(K kind) { return takes.test(kind); }
    public Map<K, Long> stored() { return Collections.unmodifiableMap(stored); }
    public long amount(K kind) { return stored.getOrDefault(kind, 0L); }
    long sum() { return sum; }
    public long usedBytes() { return size.bytesFor(stored.size(), sum); }
    boolean isOutOfKinds() { return stored.size() >= size.kinds; }

    public void set(K kind, long amount) {
        if (!gives) return;
        var before = amount > 0 ? stored.put(kind, amount) : stored.remove(kind);
        long more = Math.max(amount, 0) - (before == null ? 0 : before);
        sum += more;
        if (whole != null) whole.set(kind, whole.amount(kind) + more);
    }

    /** How much more of this it has space for, whether or not its list allows it. */
    public long room(K kind) {
        if (isBottomless()) return Long.MAX_VALUE;
        if (parts.size() > 1) return parts.stream().filter(part -> part.takes(kind)).mapToLong(part -> part.room(kind)).sum();
        long here = amount(kind);
        return Math.min(size.perKind - here, room(size, stored.size() + (here > 0 ? 0 : 1), sum));
    }

    static long room(Size size, int kinds, long sum) {
        return kinds > size.kinds ? 0 : Math.max(0, (size.bytes - kinds * size.bytesPerKind) * size.perByte - sum);
    }

    /** Does all of it at once: everything comes out first, then goes in. */
    public static <K> void apply(List<Move<K>> moves) {
        for (var move : moves) {
            if (move.from().amount(move.kind()) < move.amount()) throw new IllegalStateException("Not that much there: " + move);
            move.from().set(move.kind(), move.from().amount(move.kind()) - move.amount());
        }
        for (var move : moves) {
            if (!move.to().takes(move.kind()) || move.to().room(move.kind()) < move.amount()) throw new IllegalStateException("Does not fit: " + move);
            move.to().set(move.kind(), move.to().amount(move.kind()) + move.amount());
        }
    }

    @Override public String toString() {
        return isBottomless() ? "bottomless" : size.bytes + (partitioned ? "p" : "") + "@" + drive + "/" + priority + " " + stored.size() + " kinds, " + usedBytes() + " bytes";
    }
}
