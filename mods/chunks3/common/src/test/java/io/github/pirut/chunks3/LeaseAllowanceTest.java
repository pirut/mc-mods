package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

/**
 * Lease requests come from one allowance a tick per world, shared by new and waiting leases, with a minimum that
 * players' demand can't take away. The steps are ServerCubeWorld's: reset at the tick, then the leases' pass, with
 * lease creation in between drawing on the same allowance.
 */
class LeaseAllowanceTest {
    private static final int MAX_PENDING = 384;

    /** As ServerCubeWorld.requestLeased and its tick pass: a request taken from the allowance only when it goes out. */
    private static void ask(LeaseAllowance allowance, LongOpenHashSet pending, LongOpenHashSet loaded, long key) {
        if (allowance.left() > 0 && !loaded.contains(key) && pending.add(key)) allowance.take();
    }

    private static long[] box(int n, int y) {
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) keys[i] = CubeKey.pack(i % 32, y + i / 32, 0);
        return keys;
    }

    @Test void theAllowance() {
        LeaseAllowance allowance = new LeaseAllowance(MAX_PENDING);
        allowance.reset(0);
        assertEquals(LeaseAllowance.PER_TICK, allowance.left());
        allowance.reset(MAX_PENDING - 30);
        assertEquals(30, allowance.left(), "less as the pending requests fill");
        allowance.reset(MAX_PENDING);
        assertEquals(LeaseAllowance.MINIMUM, allowance.left(), "never under the minimum");
        allowance.reset(MAX_PENDING + 100);
        assertEquals(LeaseAllowance.MINIMUM, allowance.left());
        for (int i = 0; i < LeaseAllowance.MINIMUM; i++) assertTrue(allowance.take());
        assertFalse(allowance.take(), "spent");
    }

    /** N4: two leases made in the same tick, and the tick's pass, share one allowance. */
    @Test void twoLeasesShareOneAllowance() {
        CubeLeases leases = new CubeLeases();
        LeaseAllowance allowance = new LeaseAllowance(MAX_PENDING);
        LongOpenHashSet pending = new LongOpenHashSet(), loaded = new LongOpenHashSet();
        allowance.reset(0);
        long[] first = box(64, 0), second = box(64, 100);
        leases.add(first, loaded::contains);
        for (long key : first) ask(allowance, pending, loaded, key);
        leases.add(second, loaded::contains);
        for (long key : second) ask(allowance, pending, loaded, key);
        leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
        assertEquals(LeaseAllowance.PER_TICK, pending.size(), "one allowance for both, not one each");
        // The next tick brings a new allowance (less, as the first tick's are still out).
        allowance.reset(pending.size());
        leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
        assertEquals(128, pending.size());
    }

    /** N1: players keep the pending requests full every tick, and a lease still gets the minimum and finishes. */
    @Test void aLeaseMovesUnderFullPlayerDemand() {
        CubeLeases leases = new CubeLeases();
        LeaseAllowance allowance = new LeaseAllowance(MAX_PENDING);
        LongOpenHashSet pending = new LongOpenHashSet(), loaded = new LongOpenHashSet();
        long[] keys = box(200, 0);
        CubeLease lease = leases.add(keys, loaded::contains);
        LongOpenHashSet players = new LongOpenHashSet();
        int ticks = 0;
        for (; !lease.isReady() && ticks < 100; ticks++) {
            // The workers finish what the lease asked for; players' demand takes back every slot freed, so the
            // pending requests are full when the tick's allowance is worked out.
            for (long key : keys) if (pending.remove(key)) loaded.add(key);
            for (long p = players.size(); pending.size() < MAX_PENDING; p++) {
                long key = CubeKey.pack(1000 + (int) p, 0, 0);
                players.add(key);
                pending.add(key);
            }
            allowance.reset(pending.size());
            int before = pending.size();
            leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
            int asked = pending.size() - before;
            assertTrue(asked == LeaseAllowance.MINIMUM || loaded.size() + asked == keys.length, "tick " + ticks + " asked " + asked);
        }
        assertTrue(lease.isReady(), "the lease finished");
        assertTrue(ticks <= 200 / LeaseAllowance.MINIMUM + 3, "at the minimum's pace or better, took " + ticks);
    }
}
