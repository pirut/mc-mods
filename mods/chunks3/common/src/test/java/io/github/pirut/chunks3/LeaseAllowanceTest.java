package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

/**
 * Lease requests come from one allowance a tick per world, shared by new and waiting leases, never past the pending cap;
 * the players' pass stops {@link LeaseAllowance#RESERVED} short of it, so leases always have those slots. The steps are
 * ServerCubeWorld's: reset at the tick, the leases' pass (lease creation draws on the same allowance), then the players'.
 */
class LeaseAllowanceTest {
    private static final int MAX_PENDING = 384, PLAYER_CAP = LeaseAllowance.playerCap(MAX_PENDING);

    /** As ServerCubeWorld.requestLeased and its tick pass: a request goes out only within the allowance and the cap. */
    private static void ask(LeaseAllowance allowance, LongLinkedOpenHashSet pending, LongOpenHashSet loaded, long key) {
        if (allowance.mayAsk(pending.size()) && !loaded.contains(key) && pending.add(key)) allowance.take();
    }

    /** As requestAround: players' cubes up to their cap. */
    private static void players(LongLinkedOpenHashSet pending, long[] next) {
        while (pending.size() < PLAYER_CAP) pending.add(CubeKey.pack(1000 + (int) next[0]++, 0, 0));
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
        allowance.reset(PLAYER_CAP);
        assertEquals(LeaseAllowance.RESERVED, allowance.left(), "with players at their cap, the reserved slots");
        allowance.reset(MAX_PENDING);
        assertEquals(0, allowance.left(), "nothing past the cap");
        allowance.reset(MAX_PENDING + 100);
        assertEquals(0, allowance.left());
        allowance.reset(0);
        assertTrue(allowance.mayAsk(MAX_PENDING - 1));
        assertFalse(allowance.mayAsk(MAX_PENDING), "the cap is checked at each request, whatever is left");
    }

    /** N4: two leases made in the same tick, and the tick's pass, share one allowance. */
    @Test void twoLeasesShareOneAllowance() {
        CubeLeases leases = new CubeLeases();
        LeaseAllowance allowance = new LeaseAllowance(MAX_PENDING);
        LongLinkedOpenHashSet pending = new LongLinkedOpenHashSet();
        LongOpenHashSet loaded = new LongOpenHashSet();
        allowance.reset(0);
        long[] first = box(64, 0), second = box(64, 100);
        leases.add(first, loaded::contains);
        for (long key : first) ask(allowance, pending, loaded, key);
        leases.add(second, loaded::contains);
        for (long key : second) ask(allowance, pending, loaded, key);
        leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
        assertEquals(LeaseAllowance.PER_TICK, pending.size(), "one allowance for both, not one each");
        allowance.reset(pending.size());
        leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
        assertEquals(128, pending.size());
    }

    /**
     * N6: the workers stall while players want everything: pending never passes the cap, and the lease keeps its
     * reserved slots. Once requests complete again, the lease moves while players still fill the rest.
     */
    @Test void pendingStaysUnderTheCapAndTheLeaseStillMoves() {
        CubeLeases leases = new CubeLeases();
        LeaseAllowance allowance = new LeaseAllowance(MAX_PENDING);
        LongLinkedOpenHashSet pending = new LongLinkedOpenHashSet();
        LongOpenHashSet loaded = new LongOpenHashSet(), leased = new LongOpenHashSet();
        long[] keys = box(300, 0), next = {0};
        for (long key : keys) leased.add(key);
        CubeLease lease = leases.add(keys, loaded::contains);
        // Stalled: nothing completes for 50 ticks.
        for (int tick = 0; tick < 50; tick++) {
            allowance.reset(pending.size());
            leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
            players(pending, next);
            assertTrue(pending.size() <= MAX_PENDING, "tick " + tick + ": " + pending.size() + " pending");
        }
        int leasedOut = 0;
        for (LongIterator it = pending.iterator(); it.hasNext(); ) if (leased.contains(it.nextLong())) leasedOut++;
        assertTrue(leasedOut >= LeaseAllowance.RESERVED, "the lease holds at least its reserved slots, had " + leasedOut);
        // The workers come back at 32 requests a tick, oldest first; players keep their demand up the whole time.
        int ticks = 0;
        for (; !lease.isReady() && ticks < 200; ticks++) {
            for (int i = 0; i < 32 && !pending.isEmpty(); i++) {
                long done = pending.removeFirstLong();
                if (leased.contains(done)) loaded.add(done);
            }
            allowance.reset(pending.size());
            leases.tick(loaded::contains, key -> ask(allowance, pending, loaded, key));
            players(pending, next);
            assertTrue(pending.size() <= MAX_PENDING);
        }
        assertTrue(lease.isReady(), "the lease finished under full player demand");
    }
}
