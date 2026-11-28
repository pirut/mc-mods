package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

/** N1: lease requests come a budget a tick, and leave room in the pending requests for the players' pass. */
class LeaseBudgetTest {
    private static final int MAX_PENDING = ServerCubeWorld.PLAYER_RESERVE * 2;

    @Test void theBudget() {
        assertEquals(ServerCubeWorld.LEASE_REQUESTS_PER_TICK, ServerCubeWorld.leaseBudget(0));
        assertEquals(MAX_PENDING - ServerCubeWorld.PLAYER_RESERVE - 150, ServerCubeWorld.leaseBudget(150), "only up to the reserve");
        assertEquals(0, ServerCubeWorld.leaseBudget(MAX_PENDING - ServerCubeWorld.PLAYER_RESERVE));
        assertEquals(0, ServerCubeWorld.leaseBudget(MAX_PENDING + 10));
    }

    /** A big lease, as ServerCubeWorld's tick asks for it: a budget a tick, never into the players' reserve. */
    @Test void aBigLeaseComesOverSeveralTicks() {
        CubeLeases leases = new CubeLeases();
        long[] keys = new long[5000];
        for (int i = 0; i < keys.length; i++) keys[i] = CubeKey.pack(i % 100, i / 100, 0);
        LongOpenHashSet loaded = new LongOpenHashSet(), pending = new LongOpenHashSet();
        CubeLease lease = leases.add(keys, loaded::contains);
        for (int tick = 1; tick <= 3; tick++) {
            int[] budget = {ServerCubeWorld.leaseBudget(pending.size())};
            leases.tick(loaded::contains, key -> { if (budget[0] > 0 && pending.add(key)) budget[0]--; });
            assertEquals(tick * ServerCubeWorld.LEASE_REQUESTS_PER_TICK, pending.size(), "tick " + tick);
        }
        // The reserve: with these still out, the lease asks for no more, and the players' pass has the rest.
        int[] budget = {ServerCubeWorld.leaseBudget(pending.size())};
        leases.tick(loaded::contains, key -> { if (budget[0] > 0 && pending.add(key)) budget[0]--; });
        assertTrue(pending.size() <= MAX_PENDING - ServerCubeWorld.PLAYER_RESERVE);
        // As they come in, the lease asks for more.
        loaded.addAll(pending);
        pending.clear();
        budget[0] = ServerCubeWorld.leaseBudget(0);
        leases.tick(loaded::contains, key -> { if (budget[0] > 0 && pending.add(key)) budget[0]--; });
        assertEquals(ServerCubeWorld.LEASE_REQUESTS_PER_TICK, pending.size());
        lease.close();
    }
}
