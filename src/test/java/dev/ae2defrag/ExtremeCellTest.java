package dev.ae2defrag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.ae2defrag.plan.Disk;
import dev.ae2defrag.plan.Plan;

class ExtremeCellTest {
    @Test void oneUnitShortOfAFullSingularity() {
        long bytes = Long.MAX_VALUE / 16;
        var single = new Disk<String>(new Disk.Size(bytes, 4096, 1, 8, Long.MAX_VALUE), 0, 1, false, k -> true);
        var universe = new Disk<String>(new Disk.Size(bytes, 16384, 63, 8, Long.MAX_VALUE), 1, 0, false, k -> true);
        long full = (bytes - 4096) * 8;
        single.set("stone", full - 1);
        universe.set("stone", 1);
        universe.set("sand", 1);
        assertEquals(1, single.room("stone"));
        assertEquals(0, single.room("sand"));
        var plan = Plan.of(List.of(single, universe));
        Disk.apply(plan.next(256, false));
        assertEquals(full, single.amount("stone"));
        assertEquals(bytes, single.usedBytes());
        assertEquals(0, universe.amount("stone"));
        assertEquals(1, universe.amount("sand"));
    }
}
