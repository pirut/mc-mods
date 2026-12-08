package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

/** The first real columns made ahead round a landing are the ones the backdrop there gives way to. */
class FarServerGroundTest {
    @Test void sixteenAtEachLevelCoarsestFirstWithThePlacesOwnColumnAndItsSiblings() {
        for (int[] at : new int[][] {{0, 0}, {37, -211}, {-5000, 123456}, {4095, 4096}}) {
            LongArrayList keys = new LongArrayList();
            FarServer.ground(at[0], at[1], keys::add);
            assertEquals(96, keys.size());
            assertEquals(96, new LongOpenHashSet(keys).size());
            LongOpenHashSet held = new LongOpenHashSet(keys);
            int last = Far.MAX_LEVEL;
            for (long key : keys) {
                assertTrue(Far.level(key) <= last, "coarsest first");
                last = Far.level(key);
            }
            // All sixteen level 6 columns under the coarsest column over the place: it gives way only to all of them.
            int x8 = Far.column(at[0], 8), z8 = Far.column(at[1], 8);
            for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) assertTrue(held.contains(Far.key(6, (x8 << 2) + dx, (z8 << 2) + dz)));
            // And down to the finest, the place's own column with its three siblings, which its parent waits for.
            for (int level = 6; level >= Far.MIN_LEVEL; level--) {
                int x = Far.column(at[0], level), z = Far.column(at[1], level);
                for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) assertTrue(held.contains(Far.key(level, (x & ~1) + dx, (z & ~1) + dz)), "level " + level);
            }
        }
    }
}
